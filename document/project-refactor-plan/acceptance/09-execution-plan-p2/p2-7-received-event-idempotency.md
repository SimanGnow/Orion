# P2-7 received_event 消费幂等升级（consumer_id + 复合唯一索引，每 consumer 一次）

> 分支：`refactor/p2-7-received-event-idempotency` · 状态：✅ 已验收（review 已 followup ×2；验收 ④ Redis 重投端到端已由 [P2-9 ②](./p2-9-p2-it-hardening.md) 收口）
> 计划章节：[`../09-execution-plan-p2.md`](../../09-execution-plan-p2.md) §P2-7（v6 裁决 #12）
> 数据层：[`../04-data-layer.md`](../../04-data-layer.md) §1 / §4 · 参考 tram `SqlTableBasedDuplicateMessageDetector.java`
> 依赖：无（独立表，与 P2-4 并行）

## 任务摘要

把集成事件消费幂等粒度从「全局 `event_id` 一次」升级为「每 consumer 一次」：`received_event` 新增 `consumer_id` 列，单列唯一索引 `idx_event_id` 换为复合唯一索引 `uk_received_consumer_event(consumer_id, event_id)`，使不同 consumer 可各消费同一 event 一次（insert-or-fail，对标 tram `received_messages`）。**不改主键**（v6 #12：保留代理主键 `id`，规避 MySQL DROP PK 受 auto_increment 约束 + JPA `@IdClass` 扩散）。与 P2-2 `CommandIdempotencyFilter`（命令请求去重）正交。

## 实现摘要

主 commit：`eb9d86c feat(event): P2-7 received_event 消费幂等升级（consumer_id + 复合唯一索引，每 consumer 一次）`

### 1. 实体 + 端口 + 仓储

| 文件 | 变更 |
| --- | --- |
| `orion-jpa/entity/ReceivedEvent.java` | 加 `consumerId`（列 `consumer_id`，NOT NULL，`@ColumnDefault '__default__'`）；索引 `idx_event_id` → `uk_received_consumer_event(consumer_id, event_id)`；ctor `(eventData, consumerId)` + 旧 `(eventData)` `@Deprecated` 委托 `__default__` |
| `orion-core/event/integration/ReceivedEventRepository.java` | `save(eventData, consumerId)` / `exists(consumerId, eventId)` 主签名；旧单参签名留 `@Deprecated` default 委托 `__default__` |
| `orion-jpa/repository/JpaReceivedEventRepository.java` + `ReceivedEventJpaRepository.java` | 实现新签名；Spring Data `existsByEventId` → `existsByConsumerIdAndEventId` |

### 2. 消费端注入 consumerId

| 文件 | 变更 |
| --- | --- |
| `orion-spring/.../IntegrationEventHandlerInvoker.java` | 注入 `consumerId`（构造）；`consume()` 调 `save(eventData, consumerId)`；捕获由 `DuplicateKeyException` 放宽为 `DataIntegrityViolationException`（前者为其子类）；旧 `(repo)` 构造 `@Deprecated` 委托 `__default__` |
| `orion-spring-boot-starter-jpa/.../OrionJpaStarterAutoConfig.java` | 经 `@Value("${orion.event.consumer-id:${spring.application.name:__default__}}")` 注入 consumerId |

### 3. 迁移 + 示例

| 文件 | 变更 |
| --- | --- |
| `…/V2_0_0_053__received_event_consumer_idempotency.sql`（orion-jpa） | 加 `consumer_id`（回填 `__default__`）→ 按 `(consumer_id, event_id)` 去重保留最小 id → 条件 DROP `idx_event_id`（information_schema 探测，仿 `V2_0_0_040`）→ 建复合唯一索引 + rollback |
| `orion-example/.../schema.sql` | received_event 加 `consumer_id` + 换复合唯一索引 |

## 验收清单（来自 09-execution-plan-p2.md §P2-7）

| 验收项 | 状态 | 验证测试 |
| --- | --- | --- |
| ① 同一 `(consumer_id, event_id)` 第二次消费被幂等跳过（真 MySQL） | ✅ | `ReceivedEventIdempotencyIT#sameConsumerSecondConsumeIsIdempotentlySkipped`（handler 仅执行 1 次） |
| ② 不同 `consumer_id` 消费同一 `event_id` 各自成功 | ✅ | `ReceivedEventIdempotencyIT#differentConsumersEachConsumeSameEventOnce` |
| ③ 老表重复 `event_id` 去重保留最小 id、脚本不报错 | ✅ | `ReceivedEventConsumerIdempotencyMigrationIT#dedupesByConsumerEventAndAddsCompositeUniqueWhenLegacyIndexAbsent` |
| ④ 与 P0-7 Redis 手动 ACK 协同（重投不重复处理） | ✅（已由 P2-9 ② 收口） | 机制由 ① 证明；端到端「真实 Redis listener + recovery XCLAIM 重投 + JPA received_event 幂等」由 P2-9 `RedisReplayIdempotencyIT` 覆盖（见已知遗留 1） |
| ⑤ 旧 `ReceivedEventRepository` 单参签名编译可用（deprecation warning） | ✅ | `@Deprecated` default 委托保留；全量 reactor 编译通过 |

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `ReceivedEventIdempotencyIT` | Testcontainers MySQL + JPA + invoker | 2 | ✅ |
| `ReceivedEventConsumerIdempotencyMigrationIT` | Testcontainers MySQL + ScriptUtils | 2 | ✅ |
| `mvn -pl orion-jpa test` | 单测 | 16 | ✅ |
| `mvn -pl orion-integration-test test`（全量回归 + 边界 + 新 IT） | ArchUnit + Testcontainers IT | 106 | ✅ |
| `mvn -DskipTests install` | 全量 reactor 编译 + enforcer | reactor | ✅ |

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| `consumer_id` 取值 = `RedisStreamProperties.consumerGroup` | 取 `orion.event.consumer-id`，默认 `spring.application.name`，再默认 `__default__` | `IntegrationEventHandlerInvoker` 在 redis-agnostic 的 starter-jpa 装配，硬依赖 `RedisStreamProperties` 会破坏分层；其默认本就是 `spring.application.name`，故用同口径属性注入，不耦合 redis。业务可显式 `orion.event.consumer-id` 覆盖 |

## 已知遗留

1. ✅ **端到端 Redis 重投 + 幂等联测** — 已由 P2-9 ② 收口：P2-7 以 invoker + 真 MySQL 验证幂等跳过机制；P2-9 `RedisReplayIdempotencyIT`（真 Redis listener + recovery XCLAIM 重投 + JPA received_event）端到端验证「重投同 event 不重复处理」。
2. **`ReceivedEventRepository.exists` 生产无调用方** — 消费幂等走 insert-catch，不走 exists；签名仍随 consumerId 扩展以保持一致，旧签名留 `@Deprecated` default。

## Refs

- 主 commit：`eb9d86c feat(event): P2-7 received_event 消费幂等升级（consumer_id + 复合唯一索引，每 consumer 一次）`
- 计划：[`../09-execution-plan-p2.md`](../../09-execution-plan-p2.md) §P2-7 · 数据层：[`../04-data-layer.md`](../../04-data-layer.md) §1/§4 · tram `received_messages`
- 下游：P2-9（Redis 重投 + 幂等端到端联测）

## P1 / P2 / P3 review followup 修复对照

> followup commit：`019dc40 fix(event): P2-7 review followup — consumer_id 桥接 redis consumer-group`（[P1] 代码）；[P2]/[P3] 见本文档更新。

### P1 consumer_id 默认未跟随 Redis consumer group，多 group 场景误判重复
**反馈**：consumer_id fallback 用 `spring.application.name`，但消费组来自 `RedisStreamProperties.getFullConsumerGroup()`。用户只配 `orion.redis.stream.consumer-group=consumer-B` 时 consumer_id 仍是 app name，两个 Redis group 共用同一幂等键，第二个 group 被 `uk_received_consumer_event` 误跳过。
**根因**：上一轮 P2-7 设计偏差为避免耦合 RedisStreamProperties，fallback 只到 `spring.application.name`，漏了 redis 消费组属性这一层——破坏了「每 consumer 一次」的核心语义。
**修复**：`@Value` 解析链改为 `${orion.event.consumer-id:${orion.redis.stream.consumer-group:${spring.application.name:__default__}}}`——纯 SpEL **桥接 redis 消费组属性**（不耦合 `RedisStreamProperties` 类，保持 starter-jpa redis-agnostic）。不同 consumer-group → 不同 consumer_id，各自幂等。`IntegrationEventHandlerInvoker` 增 `getConsumerId()`；`StarterJpaAutoConfigurationTest` 补 3 例桥接测试（redis-group 桥接 / explicit 覆盖 / 缺省 `__default__`）。

### P2 验收 ④ 标 ✅ 但未覆盖 Redis 重投协同
**反馈**：④「与 P0-7 Redis 手动 ACK 协同」是 P2-7 验收项，但本轮只证明了幂等机制（①），未做带真实 Redis listener + JPA received_event 的重投端到端，不应写 ✅。
**修复**：按 review 把 ④ 降级为 **⚠️ 部分**——幂等跳过机制由 ① 证明，但 Redis 重投 + 幂等端到端推迟 P2-9（见已知遗留 1），不再标 ✅。

### P3 ArchUnit freeze store 刷新未在验收记录
**反馈**：主 commit 的 freeze store 新增 `IntegrationEventHandlerInvoker(ReceivedEventRepository, String)` 的 spring→core 依赖边、omitted 计数 32→33，按约定应在验收文档写明 refreeze 理由。
**修复**：补记——P2-7 给 invoker 新增带 `consumerId` 的构造器，其参数类型 `ReceivedEventRepository` 落入既有 frozen `core → outbox → spring → core` 兼容壳循环的 spring→core 依赖边集（**非新增 slice 循环**）；按 sanctioned 流程（`archunit.properties` 临时 `refreeze=true` 跑 `PackageCycleTest` 复位）刷新基线，diff 仅 omitted 计数 +1（32→33）。`PackageCycleTest` enforcing 模式绿。

## review followup #2 修复对照

### P2 总状态与验收项状态冲突
**反馈**：上一轮已把验收 ④ 降为 ⚠️ 部分，但文件头与 README 索引仍标 ✅ 已验收；按门禁「全部验收项 ✅ 才可整体标 ✅」，存在内部不一致。
**修复**：把 P2-7 **整体状态降为 ⚠️ 部分验收**（文件头 + README 索引同步），明确验收 ④（Redis 重投 + 幂等端到端）**收口于 P2-9**——09 §P2-9 已补写「收口 P2-7 ④」。核心交付（consumer_id + 复合唯一索引 + 迁移 + 每 consumer 一次幂等机制，①②③⑤）已 ✅；仅 ④ 的真实 Redis listener 重投端到端推迟 P2-9（避免本轮赶制 Redis+MySQL 双容器异步重投 IT 引入 flaky，违反「连跑 5 次零 flaky」门禁）。
