# P2-8 `EventJsonCodec` 抽象（event-bus-redis 自持序列化）+ 生产反序列化接入 upgrader

> 分支：`refactor/p2-8-event-json-codec` · 状态：⚠️ 部分验收（review 已 followup；验收 ② 升级链<b>装配验证</b>由 [P2-9 ①](./p2-9-p2-it-hardening.md) 完成、<b>持久化读路径 upgrade-on-read</b> 由 [P2-10](./p2-10-upgrade-on-read.md) 落地；<b>Redis 在途版本化 envelope</b> 另列 [P2-11](../09-execution-plan-p2.md)）
> 计划章节：[`../09-execution-plan-p2.md`](../09-execution-plan-p2.md) §P2-8
> 抽象规约：[`../03-abstractions.md`](../03-abstractions.md) §5（EventTypeRegistry / EventUpgrader）
> 问题来源：[`./README.md`](./README.md) §跨任务通用遗留 #7（P1-6/P1-8 临时依赖 orion-core 的 Gson carve-out）

## 任务摘要

消化 P1-9 carve-out #7 的最后一项：把事件 JSON 序列化耦合从 `orion-core` 的 `GsonKit` 抽象为端口 `EventJsonCodec`（`orion-event-core`，**纯接口零 Gson**），Gson 实现 `GsonEventJsonCodec` 由 `orion-event-bus-redis` **自持**。`orion-core` 自此移除 Gson 依赖；`Deserializer` / `ReceivedIntegrationEventData` 随消费者迁入 event-bus-redis，`GsonKit` 迁入 `orion-outbox-jpa`（持久化侧沿用）。codec 的 `decodeWithUpgrade` 接入 P2-5 升级链 + P2-4 类型注册表（先升级 JSON 中间态、再 resolve 反序列化），完成 P2-5 留下的「fake codec → 真实 codec」替换接入点。

## 实现摘要

主 commit：`cb5d8e8 feat(event): P2-8 EventJsonCodec 抽象 + event-bus-redis 自持序列化（消化 carve-out #7）`

### 1. 编解码端口抽象（event-core，纯接口零 Gson）

| 文件 | 变更 |
| --- | --- |
| `orion-event-core/.../codec/EventJsonCodec.java` | 新增端口：`encode(Object)` / `decode(json, type)` / `decodeWithUpgrade(json, eventType, fromVersion, toVersion)`。零 Gson 依赖（验收 ③ event-core 不引 Spring/Gson 库） |

### 2. Gson 实现自持（event-bus-redis）

| 文件 | 变更 |
| --- | --- |
| `orion-event-bus-redis/.../codec/GsonEventJsonCodec.java` | 新增 Gson 实现。Gson 配置与原 `GsonKit` 完全一致（`disableHtmlEscaping` + Instant ISO 适配 + `yyyy-MM-dd HH:mm:ss`）保证字节格式不变（验收 ④）；`decodeWithUpgrade` 先经 `EventUpgraderFactory.findUpgrader`（P2-5）升级 JSON、再 `EventTypeRegistry.resolve`（P2-4）定位类反序列化；upgraderFactory/registry 可空（纯 redis 上下文无 starter-core 时按无升级；registry 缺失则 fail-fast） |
| `orion-event-bus-redis/.../codec/IntegrationEventDeserializer.java` | 由 `orion-core.event.integration` 迁入（其唯一消费者）；typed payload 反序列化改经 `EventJsonCodec`，envelope 树解析仍用 `JsonParser` |
| `orion-event-bus-redis/.../codec/ReceivedIntegrationEventData.java` | 由 `orion-core.event.integration` 迁入；**改实现 `com.orion.api.event.data.IntegrationEventData`**（消费方 listener/recovery 本就以 api 类型持有），摘除已废弃 `com.orion.core.event.data` 兼容壳耦合 |
| `orion-event-bus-redis/.../RedisEventBus.java` | 注入 `EventJsonCodec`，`publish` 改 `codec.encode(event)`，不再用 `GsonKit` |
| `orion-event-bus-redis/.../RedisStreamListener.java` · `RedisStreamPendingRecoveryScheduler.java` | import 改指迁入后的 codec 包 |
| `orion-event-bus-redis/.../config/OrionEventBusRedisAutoConfig.java` | 新增 `eventJsonCodec` `@Bean`（`@ConditionalOnMissingBean`），`ObjectProvider` 注入可选 `EventUpgraderFactory`/`EventTypeRegistry`；`RedisEventBus` bean 装配 codec |
| `orion-event-bus-redis/pom.xml` | 显式 `gson` 依赖（orion-core 不再传递）+ enforcer/shade include |

### 3. orion-core 摘除 Gson

| 文件 | 变更 |
| --- | --- |
| `orion-core/pom.xml` | 删除 `com.google.code.gson:gson` 依赖 |
| `orion-core/.../kit/GsonKit.java` | 删除（迁 orion-outbox-jpa） |
| `orion-core/.../event/integration/IntegrationEventDeserializer.java` · `ReceivedIntegrationEventData.java` | 删除（迁 event-bus-redis） |

### 4. 持久化侧 GsonKit 重定位（outbox-jpa）

| 文件 | 变更 |
| --- | --- |
| `orion-outbox-jpa/.../kit/GsonKit.java` | 由 `com.orion.core.kit` 迁入（配置不变，字节格式不变）；orion-jpa→orion-outbox-jpa 既有依赖方向，两模块共用无环 |
| `orion-outbox-jpa/pom.xml` | 补 `gson` 依赖（GsonKit 新家；orion-core 移除后不再传递） |
| `orion-outbox-jpa/.../entity/OutboxEvent.java` · `service/JpaOutboxEventMapper.java` | GsonKit import 改指迁入后路径 |
| `orion-jpa/.../GenericDomainEventData.java` · `entity/DomainEventRecord.java` · `entity/ReceivedEvent.java` | 同上（v6 补列的三处实体调用点） |

### 5. 兼容壳 + 测试支撑 + 守卫

| 文件 | 变更 |
| --- | --- |
| `orion-redis/.../bus/RedisEventBus.java`（`@Deprecated` 壳） | 父类构造新增 codec 形参；壳保留旧 2 参签名，默认注入无升级链 `GsonEventJsonCodec`（仅 encode 转发，向后兼容） |
| `orion-test-support-core/.../event/FakeEventJsonCodec.java` + `pom.xml` | 自带 Gson（test-support 库允许），不再依赖 orion-core `GsonKit` |
| `orion-integration-test/.../arch/ArchitectureRules.java` | `EVENT_BUS_REDIS_ALLOWED_PACKAGES`：+`com.google.gson..`、−`com.orion.core.kit..`（收窄）；`CORE_BASELINE_BANNED_PACKAGES`：+`com.google.gson..`（验收 ① 守卫 orion-core 零 Gson） |
| `orion-integration-test/.../arch-violations-store/512495d3-…` | `PackageCycleTest` core↔outbox 冻结基线 refreeze（GsonKit 迁出，cycle omitted 依赖 59→56，**耦合减少**） |
| `orion-integration-test/.../event/GsonEventJsonCodecTest.java` | 新增 codec 单测 |

## 验收清单（来自 09-execution-plan-p2.md §P2-8）

| 验收项 | 状态 | 验证测试 |
| --- | --- | --- |
| ① `orion-core` 不再依赖 Gson（ArchUnit/enforcer 验证） | ✅ | pom 删除 gson；`ModuleBoundaryTest#orionCoreNoNewExternalInfraDeps`（`CORE_BASELINE_BANNED_PACKAGES` 加入 `com.google.gson..`，enforcing 绿）；全量 reactor 编译通过 |
| ② `RedisStreamFidelityIT` typed payload 端到端仍绿（含 upgrader 联测） | ⚠️ 部分验收（review followup 降级）：typed payload fidelity + codec 升级方法单测 ✅；升级链<b>装配验证</b>已由 P2-9 ① 补；**真实消息流 upgrade-on-read 需版本化 envelope，另列 P2-10** | `RedisStreamFidelityIT`（真 Redis，经 autoconfig 注入的 codec）；`GsonEventJsonCodecTest#decodeWithUpgradeAppliesChainThenResolvesType`；装配链见 P2-9 `EventUpgradeIT`；见 review followup [P1]/[P2] |
| ③ ArchUnit 验证 `orion-event-core` 不依赖 Spring | ✅ | `CoreModulesBoundaryTest#eventCoreOnlyAllowedDeps`（`EVENT_CORE_ALLOWED_PACKAGES`）；`EventJsonCodec` 为纯接口 |
| ④ `orion-jpa` 实体侧序列化字节与既有数据格式兼容（IT 回归） | ✅（设计偏差：沿用静态 GsonKit 重定位，非 codec 注入，见下） | `GsonEventJsonCodecTest#encodeBytesIdenticalToRelocatedGsonKit` + `#encodeProducesStableWireFormat`；`OutboxMigrationIT` / `OutboxStreamMetaMigrationIT` / `ReceivedEventIdempotencyIT`（真 MySQL 写读回归） |

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `GsonEventJsonCodecTest` | H2/纯逻辑单测（字节 parity + decodeWithUpgrade） | 6 | ✅ |
| `EventUpgradeChainTest`（P2-5 回归） | 纯逻辑单测 | 6 | ✅ |
| `InfrastructureSplitBoundaryTest`（含 event-bus-redis allow-list） | ArchUnit | 8 | ✅ |
| `ModuleBoundaryTest` / `PackageCycleTest`（refreeze 后 enforcing） | ArchUnit freeze | 2 | ✅ |
| `RedisStreamFidelityIT` | Testcontainers Redis（typed payload 端到端） | 2 | ✅ |
| `mvn -pl orion-integration-test test`（全量回归 + 边界 + IT） | ArchUnit + Testcontainers IT | 112 | ✅ |
| `mvn -T1C install`（全量 reactor 编译 + 测试 + enforcer + 30 模块） | reactor | 全绿 | ✅ |

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| 「必要的 Spring 装配放 `orion-spring-boot-starter-core`」（R2-③ 定死） | codec `@Bean` 放 `OrionEventBusRedisAutoConfig`（event-bus-redis） | `orion-spring-boot-starter-core` **不依赖** `orion-event-bus-redis`（已核），物理上无法引用/实例化 `GsonEventJsonCodec`。`@Bean` 必须落在 impl 可见处；starter-core 仍是其消费的 registry/upgrader bean（P2-4/P2-5 `EventTypeRegistryConfig`）之家，codec 经 `ObjectProvider` 反向取用，纯 redis 上下文优雅降级为无升级 |
| 「`orion-jpa` 实体构造器改走 codec 注入路径」（影响文件 v6 补列） | 实体沿用**静态 `GsonKit`**（由 orion-core 重定位到 outbox-jpa） | JPA `@Entity`（`DomainEventRecord`/`ReceivedEvent`）与 `GenericDomainEventData` 在构造器/取值时序列化，**非 Spring bean**，注入 codec bean 需侵入式管线。持久化侧保持静态 GsonKit（配置不变→字节不变），达成里程碑目标（orion-core 摘 Gson + 字节兼容）；codec 抽象用于真正受益于 upgrader 注入的事件总线侧 |
| ReceivedIntegrationEventData 实现 core `IntegrationEventData` | 改实现 api `IntegrationEventData` | 迁移顺手收窄：消费方本就以 api 类型持有，core `event.data` 接口为 `@Deprecated` 兼容壳；切 api 避免给 event-bus-redis allow-list 再加 `com.orion.core.event.data..` 一项 |

## 已知遗留

1. **升级链：装配验证（P2-9 ①）已补；真实消息流 upgrade-on-read 另列 P2-10** — review followup [P1] 后，listener/recovery 已改用<b>注入的</b> codec（含 registry/upgrader），与发布侧一致（`IntegrationEventDeserializerCodecTest` 证明）；P2-9 ① 进一步以真实 Spring 装配（`@RegisteredEvent` 扫描 + `EventUpgraderFactory` + 真实 `GsonEventJsonCodec`）端到端验证 `decodeWithUpgrade` 升级链（`EventUpgradeIT`）。但集成事件 wire envelope 仍不携带 `eventType`/`schemaVersion`（`IntegrationEvent` 仅 id/topic/raisedAt），消费侧只能 topic→class 走 `decode`，**真实消息流无法调用 `decodeWithUpgrade`**；真正「造 v1 历史 → 升级 → 消费 v2」需版本化 envelope + 统一 outbox 读路径 codec（`JpaOutboxEventMapper` 有 event_type/schema_version 但取不到 event-bus-redis 的 codec）。**触发清理**：持久化读路径（outbox/event_record）upgrade-on-read 已由 [P2-10](./p2-10-upgrade-on-read.md) 落地；Redis 在途版本化 envelope 另列 [P2-11](../09-execution-plan-p2.md)。
2. **持久化侧未走 codec 抽象** — 见设计偏差 2，实体侧仍用静态 GsonKit。**触发清理**：若 2.1+ 引入多序列化格式（如 Jackson/Avro）需要持久化侧也可插拔，再把实体序列化收敛到 codec（届时需解决 @Entity 取 bean 的管线问题）。
3. **`@Deprecated` 兼容壳** — `orion-redis` 转发壳、`orion-core.event.data.IntegrationEventData` 等下一大版本删除（与 #7 既有口径一致）。

## Refs

- 主 commit：`cb5d8e8 feat(event): P2-8 EventJsonCodec 抽象 + event-bus-redis 自持序列化（消化 carve-out #7）`
- 计划：[`../09-execution-plan-p2.md`](../09-execution-plan-p2.md) §P2-8 · 抽象：[`../03-abstractions.md`](../03-abstractions.md) §5
- 消化遗留：[`./README.md`](./README.md) §跨任务通用遗留 #7 · 上游：P2-4（registry）/ P2-5（upgrader 链）
- 下游：P2-9（升级链装配集成验证 `EventUpgradeIT` + Redis 重投幂等端到端 `RedisReplayIdempotencyIT`）；P2-10（真实消息流 upgrade-on-read，生产链路另立）

## P1 / P2 / P3 review followup 修复对照

> followup commit：`105b377 fix(event): P2-8 review followup — 消费侧注入 EventJsonCodec + EOF 空行`（[P1]/[P3] 代码 + 测试）；[P2] 见本文档同步降级。

### P1 生产 Redis 消费路径没有使用注入的 EventJsonCodec，升级链实际未接入
**反馈**：autoconfig 建了带 `EventUpgraderFactory`/`EventTypeRegistry` 的 codec bean，发布侧 `RedisEventBus` 也用了它；但消费侧 `RedisStreamListener` / `RedisStreamPendingRecoveryScheduler` 调静态 `IntegrationEventDeserializer.deserialize`，该工具内部固定 `new GsonEventJsonCodec()`——自定义 codec / registry / upgrader 都进不了生产反序列化路径，`decodeWithUpgrade` 只在单测被直接调用。
**根因**：P2-8 把 codec 注入了发布侧，但消费侧沿用 P0-7 的 static 反序列化工具未一并改造，codec 在消费链路被旁路。
**修复**：
- `IntegrationEventDeserializer` 由 static 工具改为<b>实例持注入的 `EventJsonCodec`</b>（移除内部硬编码 `new GsonEventJsonCodec()`）。
- `RedisStreamListener` / `RedisStreamPendingRecoveryScheduler` 新增注入 deserializer 字段经其解析；保留旧构造签名（`@Deprecated` 委托默认 codec）兼容 `orion-redis` 转发壳与既有 IT。
- `OrionEventBusRedisAutoConfig` 新增 `integrationEventDeserializer(EventJsonCodec)` bean 注入 listener/recovery——消费链路自此用装配的 codec（含 registry/upgrader），与发布侧一致。
- 新增 `IntegrationEventDeserializerCodecTest`（2）：探针 codec 证明 typed payload 反序列化确经注入实例；未注册 topic 时不调 codec、payload 留 null。`RedisStreamFidelityIT` 经 autoconfig 注入 codec 端到端仍绿。
**残留**：集成事件 **wire envelope 不携带 `eventType`/`schemaVersion`**（`IntegrationEvent` 仅 id/topic/raisedAt），消费侧仍 topic→class 走 `decode`，**真实消息流无法调用 `decodeWithUpgrade`**；真正「造 v1 历史→升级→消费 v2」需版本化 envelope，且 outbox/event_record 读路径（`JpaOutboxEventMapper` 有 event_type/schema_version 但取不到 event-bus-redis 的 codec 实现）也需统一。升级链<b>装配验证</b>由 P2-9 ① `EventUpgradeIT` 补；<b>真实消息流 upgrade-on-read</b> 另列 **P2-10**（见已知遗留 1）。

### P2 验收 ② 「含 upgrader 联测」过度乐观，降级为部分验收
**反馈**：② 把 `RedisStreamFidelityIT`（仅验 typed payload）与 `GsonEventJsonCodecTest#decodeWithUpgrade...`（仅验 codec 单体）合并算 ✅，不证明 Redis 生产消费链会用 upgrader。
**修复**：② 降级为 **⚠️ 部分验收**——typed payload fidelity + codec 升级方法单测已 ✅；升级链<b>装配验证</b>由 P2-9 ① 补（`EventUpgradeIT`），<b>真实消息流 upgrade-on-read</b>（需版本化 envelope）按 [P1] 残留另列 **P2-10**。文件头状态 + README 索引同步降为 ⚠️ 部分验收（review 已 followup）。

### P3 `git diff --check` 不通过（EOF 多余空行）
**反馈**：`orion-redis/.../bus/RedisEventBus.java:19` 文件末尾有多余空行。
**修复**：删除 EOF 空行；`git show --check` / `git diff --check` 干净。
