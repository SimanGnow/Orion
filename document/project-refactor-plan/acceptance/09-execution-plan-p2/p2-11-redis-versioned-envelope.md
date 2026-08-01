# P2-11 Redis 在途版本化 envelope（消费路径 upgrade-on-read）

> 分支：`refactor/p2-8-event-json-codec`（P2-11 续作同链）· 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-p2.md`](../../09-execution-plan-p2.md) §P2-11
> 抽象规约：[`../03-abstractions.md`](../../03-abstractions.md) §5（EventTypeRegistry / EventUpgrader）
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
| `eventbus/redis/codec/IntegrationEventDeserializer.java` | 解析 envelope 后：根含 `eventType`+`schemaVersion`（versioned）→ `codec.decodeToLatest` 升级到最新类；无版本字段（legacy/旧在途/未注解）→ 原 `topic→TypeResolver→decode` 不升级；versioned 解码失败（registry 缺失/类型未注册/升级链缺失）→ payload 留 null + `ERROR`，不退化 legacy；listener 不 ACK 保留 PEL，后续 recovery → DLQ；legacy 仅服务无版本 envelope |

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
| `RedisVersionedUpgradeIT` | Testcontainers Redis（publish→stream→deserialize；含 followup [P1] 用例） | 4 | ✅ |
| `GsonEventJsonCodecTest`（含 P2-11 +3 decodeToLatest） | 纯逻辑单测 | 9 | ✅ |
| `IntegrationEventDeserializerCodecTest` / `RedisStreamFidelityIT` / `RedisReplayIdempotencyIT`（dual-path 回归 + production DTO 序列化回归） | 单测 + Testcontainers | 7 | ✅ |
| 容器 IT 连跑 ×5（含 followup） | flaky 门禁 | 17×5 | ✅ 零 flaky |
| `mvn -pl orion-integration-test -am test`（全量回归） | ArchUnit + Testcontainers IT | 142 | ✅ |
| `mvn -T1C install`（全量 reactor 编译 + 测试 + enforcer） | reactor 30 模块 | 全绿 | ✅ |

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| 消费侧路由「改/并入 (eventType,version)→resolveForRead」 | versioned 分支用 `eventType`+`schemaVersion`→`decodeToLatest`；legacy 分支**保留** `topic→TypeResolver` 不动 | dual-path 比「全量切到 registry 路由」更稳：未注解事件 + 旧在途 envelope 无版本字段，仍按既有 topic 路径消费，零破坏 |
| 发布注入「envelope 增字段」 | 仅 `@RegisteredEvent` 事件注入；未注解事件原样 | opt-in：未注解事件无逻辑版本，注入 v1/topic 反而误导 registry 路由；保持 legacy 更安全 |

## 已知遗留

1. **versioned 消费仍经 listener.onMessage 间接覆盖** — `RedisVersionedUpgradeIT` 验证 publish→真 Redis→`deserializer.deserialize`（dual-path 核心）；listener/recovery 仅薄封装（deserialize + consume + ack），由 `RedisStreamFidelityIT`/`RedisReplayIdempotencyIT` 覆盖。未在 P2-11 重复搭真 listener 容器跑版本化端到端（时序范式同 P0-7）。
2. ✅ **`GenericIntegrationEventData.type` 序列化失败 + silent publish loss** — 已由 review followup [P1] 解决：`type` 字段标 `transient`（Gson 跳过）+ `EventPublisherListener` 改 `publish().join()`，发布失败抛入既有 catch 走 markFailed。详见下方 review followup 修复对照。

## Refs

- 主 commit：`27a81db` · IT commit：`e1d7c65` · 文档 commit：`2142493` · review followup commit：`9b17676` · followup docs commit：`09ce3f1`
- 计划：[`../09-execution-plan-p2.md`](../../09-execution-plan-p2.md) §P2-11 · 抽象：[`../03-abstractions.md`](../../03-abstractions.md) §5
- 收口：[P2-8](./p2-8-event-json-codec.md)（codec）/ [P2-10](./p2-10-upgrade-on-read.md)（resolveForRead）—— P2 升级链在持久化读 + Redis 在途消费两侧均生产生效

## P1 review followup 修复对照

> followup commit：`9b17676`（[P1] × 2 代码 + IT）；followup docs commit：`09ce3f1`。

### P1 真实生产发布链路 silent publish 失败（`type` 字段序列化 + future 被吞）
**反馈**：生产 `DomainEventBatchProcessor` 用 `GenericIntegrationEventData.fromEvent(...)`（其 `type` 是 `Class<T>` 字段，Gson 默认无 Type adapter），`RedisEventBus.publish` 会序列化抛 `UnsupportedOperationException` 只返 failed `CompletableFuture`；但 `EventPublisherListener` 不 `join()`/不检查 future，反而 `markSucceed`——事件发布失败但 outbox 标记成功，silent loss。本任务 IT 用自定义 `TestEventData` 绕过了此坑，未真正覆盖生产 DTO。
**根因**：(a) `GenericIntegrationEventData.type` 不应进 wire envelope；(b) 异步 publish 的失败必须传播给 publisher listener 的 markFailed 分支。
**修复**：
- `GenericIntegrationEventData.type` 标 `transient`（Gson 默认跳过；`@Getter` 局部访问不变；不影响线上 wire 字节，因为该字段本来 Gson 就序列化失败、生产从未真正进入 envelope）。
- `EventPublisherListener.handle(IntegrationEventTransactionCommittedEvent)` lambda 改 `eventBus.integration().publish(eventData).join()`，failed future 抛入下方既有 `try/catch` 走 `markFailed`（与 domain 路径同步语义对齐）。
- `RedisVersionedUpgradeIT` 三个用例改用真实生产 DTO `GenericIntegrationEventData.fromEvent(...)`（替换 `TestEventData`）；`versionedEnvelopeUpgradedToLatestOnConsume` 增断言「envelope 不含 `\"type\":` 字段」（验证 `transient` 生效）。

### P1 versioned 解码失败 silent fallback 到 legacy
**反馈**：versioned envelope（含 eventType+schemaVersion）`decodeToLatest` 因 registry 缺失 / 类型未注册 / 升级链缺环失败时，原代码 `catch` 后继续走 legacy `topic→TypeResolver→decode`，违反 dual-path 语义——legacy 应仅服务无版本旧消息。后果：新版本 envelope 配错 registry/upgrader 时，被 legacy 按旧 topic class 反序列化，丢失升级器应补字段（silent data downgrade）。
**根因**：fallback 是「保证旧 envelope 始终可消费」过度设计；versioned 失败不应被 legacy 救起，应让运维感知。
**修复**：versioned 解码失败<b>不</b>退化 legacy——payload 留 null + `log.error`，与「topic 未注册」一致语义（listener 不 ACK 保留 PEL → recovery → DLQ；运维可见）。legacy 分支仅作用于 envelope 根<b>无</b> `eventType`/`schemaVersion` 的旧消息。
**测试**：补 `RedisVersionedUpgradeIT#versionedDecodeFailureLeavesPayloadNullAndDoesNotFallBackToLegacy`——构造 versioned envelope（含 eventType/schemaVersion）但 deserializer 配 registry 缺失的 codec，且 envelope `payload.topic` 故意指向已注册的 `PlainEvent`（若错误退化 legacy 会 silent downgrade 解到 `PlainEvent`）；断言 payload 为 null。
