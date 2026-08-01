# U2 DISTRIBUTED Fan-out Activation Design

> 状态：已获 owner 批准（2026-08-01；V062 身份合同选 A：拒绝 NULL/空白 `event_id`）
> 分支：`refactor/2x-u2-distributed-fanout-activation`  
> 基线：`22771da`（U4 已验收）  
> 权威裁决：[ADR-0008](../../../document/project-refactor-plan/adr/0008-unified-event-model-and-bus.md)  
> 上级计划：[09-execution-plan-2.x-unified-bus](../../../document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md)

## 1. 目的与不可逆边界

U1 已扩展 Outbox 快照列，U3/U4 已交付未接生产路由的中性发送、消费与 receipt 能力。U2 是第一次把
这些能力接入生产发布链，并执行 `V2_0_0_062`：

- `channel` 收紧为非空；
- `event_id` 收紧为非空且非空白；
- 唯一身份从 `event_id` 切为 `(event_id, channel)`；
- 聚合收集与显式 `EventBus.publish(event)` 都在调用方事务内生成、持久化不可变快照；
- AFTER_COMMIT happy path 与补偿只读取快照并按通道派发；
- 只开放 `@Published(DISTRIBUTED)`，`LOCAL_FIRST` 继续在启动期和写入前双重 fail-fast。

V062 成功后禁止 2.2 writer 回归，DDL 不承诺回滚旧唯一键，只允许 roll-forward。

## 2. 范围锁

U2 交付：

1. 可审计的 preflight/drain 操作脚本和拒绝带病升级的 V062 contract migration；
2. `(eventId, channel)` 持久化身份及 per-channel claim/mark 状态机；
3. 从持久化行恢复中性 `OutboxDelivery` 的 snapshot reader；
4. LOCAL/DISTRIBUTED channel publisher，target mismatch 映射为 `PARKED`；
5. 聚合收集与显式 publish 共用的事务 durable publisher；
6. 只携带 delivery key 的单一中性 committed event；
7. 按快照执行的 AFTER_COMMIT listener 与 compensation；
8. broker capability、LOCAL_FIRST gate、真实 Redis/Kafka 端到端与迁移门禁。

U2 不交付：

- 不删除 `IntegrationEvent`、双总线方法、legacy committed events/codec；U5 物理删除；
- 不产生 LOCAL_FIRST 双行，不写 `origin_consumer_id`；U6 才解除 gate；
- 不实现跨通道顺序、`LOCAL_THEN_DISTRIBUTED`、多 broker 或动态改投；
- 不根据当前注解、TopicResolver 或 broker 重算已持久化行；
- 不自动修改无法解析的历史 topic。框架提供 drain/preflight；需要 backfill 时必须由部署方在 U2 前用
  当时在场的业务类型与 TopicResolver 执行一次性迁移并保存审计结果。

## 3. 核心不变量

1. **先快照、后提交信号。** planner 的全部结果在调用方事务内整体写入，随后才发布 Spring
   transaction-bound committed event；业务事务回滚时二者均不产生外部效果。
2. **持久化快照是唯一发布真相。** committed event 只携带 `OutboxDeliveryKey(eventId, channel)`；
   listener 必须按 key 重新读取行，不能发布 committed event 中的 payload/headers。
3. **状态身份与唯一键一致。** U2 的最终 find/claim/succeed/fail/park 全部按 `(eventId, channel)`，不得
   保留 eventId-only 状态推进重载。实现顺序上，Task 2 可为尚未替换的旧 listener/compensator 保留严格
   compile-only 的单键桥；所有新 U2 路径和测试支持均不得调用它，Task 8 在旧调用者全部切到 key 后物理删除。
4. **补偿与 happy path 同构。** 两者共享 snapshot reader、channel publisher 和状态错误分类；差别仅在
   发现候选行与 lease-aware claim。
5. **路由只在计划期解析一次。** 持久化后不读取 `@Published`、`@RegisteredEvent`、TopicResolver 或当前
   broker；`transport_target` 不匹配时 park，绝不改投。
6. **U2 只开 DISTRIBUTED。** LOCAL 默认仍生成单条 LOCAL 行；DISTRIBUTED 生成单条 DISTRIBUTED 行；
   LOCAL_FIRST 在任何 repository I/O 前失败。
7. **显式 publish 不创建事务。** 没有调用方活动事务时立即失败；聚合收集的无事务兜底同步退役，避免
   业务写与 Outbox 被拆成两个事务。

## 4. 发布与恢复流程

### 4.1 事务内计划

```text
aggregate collector ─┐
                     ├─> DurableEventPublisher.publishAll(EventData)
EventBus.publish(E) ─┘       │
                             ├─ require caller transaction
                             ├─ DeliveryPlanner.plan
                             ├─ U2DeliveryGate rejects LOCAL_FIRST
                             ├─ OutboxDeliveryWriter.appendAll
                             └─ publish OutboxDeliveryTransactionCommittedEvent(keys)
                                      (fires only AFTER_COMMIT)
```

公共 `EventBus` 在 U2 窗口新增：

```java
void publish(DomainEvent event);
```

返回只表示快照已加入当前事务，不表示事务已经提交或 broker 已确认。U5 再删除 `domain()` / `integration()`，
使该方法成为唯一入口。`SimpleEventBusManager` 在 U2 暂时保留旧两路访问器，并把新方法委托给
`DurableEventPublisher`；没有 JPA durable capability 时调用新方法必须 fail-loud。

`DomainEventBatchProcessor` 不再直接创建 `OutboxEvent` 或发布 domain committed event，而是把收集到的
事件封装为中性 `DomainEventData` 后调用同一个 durable publisher。`DefaultDomainEventCollector` 在无活动事务
时直接失败，不再借 processor 的 `@Transactional` 隐式另开事务。

### 4.2 AFTER_COMMIT 与补偿

```text
delivery key
   -> claim(eventId, channel, workerId)
   -> OutboxDeliveryReader.require(key)
   -> OutboxChannelPublisher.publish(snapshot)
        LOCAL       -> DomainEventBus SYNC
        DISTRIBUTED -> exactly-one EventBusImplementation
   -> markSucceed(key, workerId)

ordinary failure                    -> markFailed(key, workerId), retryable
TransportTargetMismatchException    -> markParked(key, workerId), non-retryable
```

`PARKED` 是明确的运维终态：retry finder 不返回该行。解除必须由显式 reconcile 修复/确认快照后把行重新
置为可重试状态；运行时不自动替换 target。

### 4.3 为什么 committed event 只带 key

否选方案是直接把 `OutboxDelivery` 放进 AFTER_COMMIT event。它虽然减少一次数据库读取，却同时形成内存与
数据库两个快照来源，并允许 listener 成功发送一个实际未按该值落库的对象。只带 key 可保证 happy path、
补偿、重放都消费同一持久化事实，也让 crash-after-commit 的恢复路径完全同构。

## 5. 持久化身份与 V062

新增不可变值对象：

```java
public record OutboxDeliveryKey(String eventId, Channel channel) { ... }
```

`OutboxEventService` 的单行操作全部改为接收该 key；`recoverStaleProcessing(workerId)` 仍是按 worker 的批量
恢复操作。JPA repository 的条件 UPDATE 同时匹配 `eventId` 与 `channel`，并继续使用 workerId 作为持有者
仲裁。`OutboxEventRepository.findByEventId(...)` 改为 `findByEventIdAndChannel(...)`。

V062 的执行顺序：

1. 运维 preflight 脚本在旧实例停止后再次按 `event_kind` 回填 null channel，输出并断言 null channel 与
   NULL/空白 `event_id` 计数均为 0；
2. 输出非终态 DISTRIBUTED 且 topic/target 空白的行；必须先 drain，或由部署方一次性 backfill 到 0；
3. migration 先增加一个**临时、随后删除**的 preflight CHECK，重复拒绝 NULL/空白 identity、NULL/空白
   channel 与缺失分布式快照；
4. 原子 ALTER：`event_id NOT NULL`、永久 nonblank CHECK、`channel NOT NULL`、删除 `idx_event_id`、新增
   `uk_outbox_event_channel(event_id, channel)`；
5. 删除临时 CHECK。topic/target 不增加永久条件约束，LOCAL 行仍合法为空。

临时 CHECK 只用于防止绕过运维步骤；永久 `event_id` nonblank CHECK 与复合唯一键共同形成数据库级 delivery
identity。它们不改变 ADR-0008 的“写入端 + preflight 保证分布式快照完整”口径。
真 MySQL 测试必须证明坏数据在唯一键置换前被拒绝，修复后升级成功，并能插入同 eventId 的 LOCAL 与
DISTRIBUTED 两行。

## 6. Snapshot reader

`OutboxDeliveryReader` 按复合 key 读取并恢复：

- eventId/timestamp/payload 来自行；
- channel/transportTarget/topic/partitionKey/eventType/schemaVersion/originConsumerId 全部原样复制；
- payload 解析继续经过 `EventTypeRegistry.resolveForRead`；
- `event_kind` 在 U2～U4 历史行上只帮助选择 legacy payload 类型，不参与 channel 路由；
- 历史 Integration payload 在 U5 前可作为 `DomainEvent` 进入中性 snapshot；U5 删除该解析分支。

reader 不接受 runtime target、TopicResolver 或 `DeliveryPlanner`，以结构性依赖守卫保证不能重推快照。

## 7. 装配与启动 gate

starter-JPA 注册：

- `OutboxDeliveryWriter` / `OutboxDeliveryReader`；
- `DeliveryPlanner`，transport target 来自唯一在场的 `EventBusImplementation.type()`，无 broker 时为 null；
- `DurableEventPublisher`；
- 新中性 committed publisher/listener 链。

`PublishedEventContractValidator` 在既有 topic/schema/wire 字段规则上增加：

1. 扫到 DISTRIBUTED 但没有恰好一个中性 broker publisher：启动失败；
2. 扫到 LOCAL_FIRST：U2 固定启动失败，即使 broker 与 receipt 都在场；
3. LOCAL-only 应用无 broker 时正常启动；
4. 未被扫描到的动态事件仍由 planner + U2DeliveryGate 在写入前兜底拒绝。

测试若要替代 broker，必须显式注册 fake `EventBusImplementation`；既有
`NoOpIntegrationEventBus` 不被视为中性 broker capability。

## 8. 兼容窗口

U2 生产路径只发新的 `OutboxDeliveryTransactionCommittedEvent`。旧 domain/integration committed event、
listener overload、双总线和 legacy adapter 方法暂留以保持 U5 前 reactor 可编译，但新聚合/显式 publish
不得再调用它们。U5 用源码/字节码 retirement guard 整族删除。

这不是运行时 fallback：新路径失败时不能退回旧 event-kind 路由，也不能把 DISTRIBUTED 当 LOCAL 发布。

## 9. 失败分类

| 失败 | 时机 | 状态/效果 |
| --- | --- | --- |
| 无活动事务显式 publish/聚合收集 | 计划前 | 抛异常，零 Outbox 行 |
| LOCAL_FIRST | 启动或 planner 后、writer 前 | 启动失败或调用失败，零 Outbox 行 |
| DISTRIBUTED 无 broker | 启动；动态漏扫时计划期 | 启动/调用失败，零 Outbox 行 |
| writer/业务事务失败 | 提交前 | 事务整体回滚，无 committed dispatch |
| handler/broker 普通失败 | 派发期 | FAILED，按既有退避补偿 |
| target mismatch | 派发期、broker I/O 前 | PARKED，不自动重试、不改投 |
| markSucceed 竞争失败 | 已发布后 | 告警；保留 at-least-once 重复风险 |
| crash after claim | PROCESSING | lease 到期后由补偿抢回 |

## 10. 验收门

1. 真 MySQL：两项 preflight、坏数据拒绝、V062、双通道唯一键、per-channel 并发 claim/mark 全绿。
2. 事务：显式 publish/聚合事件 commit 有行且 AFTER_COMMIT 派发；rollback 无行、无 broker I/O；无事务失败。
3. 快照权威：持久化后修改注解解析器/broker 配置不影响 topic/target；target mismatch park 且零改投。
4. LOCAL：未标注事件保持单 LOCAL 行与原本地 handler 行为；无 broker 应用可启动。
5. DISTRIBUTED：纯 DomainEvent 从事务写行，经 Redis/Kafka canonical wire，到兄弟 consumer handler + receipt
   端到端通过，Outbox 行最终 SUCCEED。
6. LOCAL_FIRST：启动扫描和动态 publish 两条路径均在写行前失败，表中零双行。
7. happy path 与 compensation 均不依赖 MetadataResolver/TopicResolver；旧生产链不再由 batch processor 触发。
8. 全 reactor、现有 receipt/projection/fidelity/lease/concurrency 测试通过；生产源码无新增 `@Deprecated`。

## 11. U5 移交

U5 可在 U2 验收后安全删除：

- `IntegrationEvent`/`IntegrationEventData` 与 legacy mapper 分支；
- `EventBus.domain()/integration()`、Integration bus 和 NoOpIntegrationEventBus；
- 两个旧 committed event、旧 publisher 方法、旧 listener overload；
- adapter 的 legacy publish/codec/fallback。

U5 不得改变 U2 已冻结的 durable publisher、delivery key、snapshot reader、channel publisher 或
per-channel 状态语义。
