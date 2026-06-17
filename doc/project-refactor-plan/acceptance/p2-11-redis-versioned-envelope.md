# P2-11 Redis 在途版本化 envelope（消费路径 upgrade-on-read）

> 分支：`refactor/p2-8-event-json-codec`（P2-11 续作同链）· 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-p2.md`](../09-execution-plan-p2.md) §P2-11
> 抽象规约：[`../03-abstractions.md`](../03-abstractions.md) §5（EventTypeRegistry / EventUpgrader）
> 问题来源：收口 [P2-8](./p2-8-event-json-codec.md) / [P2-10](./p2-10-upgrade-on-read.md) 「Redis 在途升级」遗留

## 任务摘要

P2-10 让持久化读路径升级，但 Redis 在途消费仍版本无关（envelope 不带版本，topic→class 后 `decode` 不升级）。P2-11 以 **additive 版本化 envelope**（用户裁决 Approach A）让在途消费也升级：发布侧对 `@RegisteredEvent` 事件注入 `eventType`/`schemaVersion`，消费侧 dual-path（versioned→升到最新；legacy→原 topic 路径），**完全向后兼容**（旧 envelope / 未注解事件不受影响）。

## 实现摘要

主 commit：`27a81db`（codec + 发布/消费）· IT commit：`e1d7c65`

### 1. codec 增「升到最新」解码（event-core + event-bus-redis）

| 文件 | 变更 |
| --- | --- |
| `event/core/codec/EventJsonCodec.java` | 加 `default Object decodeToLatest(json, eventType, fromVersion)`（默认抛 `UnsupportedOperationException` 供 fake codec；纯接口零 Gson） |
| `eventbus/redis/codec/GsonEventJsonCodec.java` | 实现 `decodeToLatest` = `registry.resolveForRead(eventType, fromVersion, json)`（P2-10 编排：latestVersion + 升级链 + 类型路由）+ `GSON.fromJson`；registry 缺失抛 `IllegalStateException` |

### 2. 发布注入版本（event-bus-redis）

| 文件 | 变更 |
| --- | --- |
| `eventbus/redis/RedisEventBus.java` | `publish` 读 `event.getPayload().getClass()` 的 `@RegisteredEvent`；有注解 → envelope 根注入 `eventType`(=type) + `schemaVersion`(=version)；无注解 → 原样 legacy envelope（行为不变） |

### 3. 消费 dual-path（event-bus-redis）

| 文件 | 变更 |
| --- | --- |
| `eventbus/redis/codec/IntegrationEventDeserializer.java` | 解析 envelope 后：根含 `eventType`+`schemaVersion`（versioned）→ `codec.decodeToLatest` 升级到最新类；无版本字段（legacy/旧在途/未注解）→ 原 `topic→TypeResolver→decode` 不升级；versioned 解码失败（registry 缺失/类型未注册）→ 记 WARN 退化 legacy，保证旧 envelope 始终可消费 |

## 验收清单（来自 09-execution-plan-p2.md §P2-11）

| 验收项 | 状态 | 验证测试 |
| --- | --- | --- |
| ① `@RegisteredEvent` v1 事件 publish→真 Redis→consume 升级到最新版本类（含升级字段） | ✅ | `RedisVersionedUpgradeIT#versionedEnvelopeUpgradedToLatestOnConsume` |
| ② 未注解事件不注入版本、走 legacy（不升级） | ✅ | `RedisVersionedUpgradeIT#unannotatedEventHasNoVersionFieldsAndUsesLegacyPath` |
| ③ P2-11 前的无版本 envelope 仍可消费（向后兼容） | ✅ | `RedisVersionedUpgradeIT#legacyEnvelopeWithoutVersionStillConsumable` |
| ④ `decodeToLatest` 单测（升级 / 已最新不升 / registry 缺失抛错） | ✅ | `GsonEventJsonCodecTest`（+3：`decodeToLatest…`） |
| ⑤ ArchUnit / PackageCycleTest 绿（无新切片边/循环） | ✅ | `PackageCycleTest`（无 refreeze）；`InfrastructureSplitBoundaryTest` |

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `RedisVersionedUpgradeIT` | Testcontainers Redis（publish→stream→deserialize） | 3 | ✅ |
| `GsonEventJsonCodecTest`（含 P2-11 +3 decodeToLatest） | 纯逻辑单测 | 9 | ✅ |
| `IntegrationEventDeserializerCodecTest` / `RedisStreamFidelityIT` / `RedisReplayIdempotencyIT`（dual-path 回归） | 单测 + Testcontainers | 7 | ✅ |
| 容器 IT 连跑 ×5 | flaky 门禁 | 24×5 | ✅ 零 flaky |
| `mvn -pl orion-integration-test -am test`（全量回归） | ArchUnit + Testcontainers IT | 140 | ✅ |
| `mvn -T1C install`（全量 reactor 编译 + 测试 + enforcer） | reactor 30 模块 | 全绿 | ✅ |

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| 消费侧路由「改/并入 (eventType,version)→resolveForRead」 | versioned 分支用 `eventType`+`schemaVersion`→`decodeToLatest`；legacy 分支**保留** `topic→TypeResolver` 不动 | dual-path 比「全量切到 registry 路由」更稳：未注解事件 + 旧在途 envelope 无版本字段，仍按既有 topic 路径消费，零破坏 |
| 发布注入「envelope 增字段」 | 仅 `@RegisteredEvent` 事件注入；未注解事件原样 | opt-in：未注解事件无逻辑版本，注入 v1/topic 反而误导 registry 路由；保持 legacy 更安全 |
| IT 用 `GenericIntegrationEventData` 发布 | 用自定义 `TestEventData`（getType()/getTopic() 为方法非字段） | `GenericIntegrationEventData.type` 是 `Class<T>` **字段**，`GsonEventJsonCodec` 无 Class adapter → 序列化抛错（既有 `RedisStreamFidelityIT` 同样用自定义 data 规避）。属既有 DTO 局限，非 P2-11 引入（见已知遗留 2） |

## 已知遗留

1. **versioned 消费仍经 listener.onMessage 间接覆盖** — `RedisVersionedUpgradeIT` 验证 publish→真 Redis→`deserializer.deserialize`（dual-path 核心）；listener/recovery 仅薄封装（deserialize + consume + ack），由 `RedisStreamFidelityIT`/`RedisReplayIdempotencyIT` 覆盖。未在 P2-11 重复搭真 listener 容器跑版本化端到端（时序范式同 P0-7）。
2. **`GenericIntegrationEventData.type`（`Class<T>` 字段）不可被 `GsonEventJsonCodec` 序列化** — 既有 DTO 局限（非 P2-11 引入）；生产集成发布若用该 DTO 经 Redis 会 Gson 报错。**触发清理**：后续给 codec 注册 Class adapter 或把 `type` 改为非序列化（`transient`/方法）。

## Refs

- 主 commit：`27a81db` · IT commit：`e1d7c65` · 文档 commit：本次 docs 提交
- 计划：[`../09-execution-plan-p2.md`](../09-execution-plan-p2.md) §P2-11 · 抽象：[`../03-abstractions.md`](../03-abstractions.md) §5
- 收口：[P2-8](./p2-8-event-json-codec.md)（codec）/ [P2-10](./p2-10-upgrade-on-read.md)（resolveForRead）—— P2 升级链在持久化读 + Redis 在途消费两侧均生产生效
