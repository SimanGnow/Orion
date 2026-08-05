# 事件模型统一与双总线合并 · 立项设计（U 线 kickoff）

> 状态：**已批准（Approved）** · 起草：2026-07-30 · owner 裁决：2026-07-31 · 权威 ADR：[ADR-0008](../../../document/project-refactor-plan/adr/0008-unified-event-model-and-bus.md)
> 前身：[ADR-0002 统一事件总线设计](../../../document/project-refactor-plan/adr/0002-unified-event-bus-design.md)（Superseded，§4 阶段三/四由 ADR-0008 接管）
> 基线：`main` = SR-4d 收口 tip（`60ca1a0`，2.2.0-SNAPSHOT，生产源码零 `@Deprecated`，全 Reactor 544/0/0/0）
> 本文是 U0 的批准设计基线；执行计划见 [`09-execution-plan-2.x-unified-bus.md`](../../../document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md)。U0 仅落文档，U1 才开始编码。
> **r2（2026-07-30 评审修订，5 项 P1 全部采纳）**：① 投递计划持久化为不可变快照 `OutboxDelivery`（channel/transportTarget/topic），补偿不再重推元数据；② `DeliveryPlanner` 深模块统一两个发布入口，`EventBus` 降为门面；③ 任务序改「能力先行、激活断后」`U1→U3/U4→U2`；④ LOCAL_FIRST 去重改 origin 身份判定、顺序语义列 §9-j；⑤ 迁移改 expand-contract 两段式、扇出激活后 roll-forward only；新增 §9-i（@Published 事件类即对外 wire 契约）。
> **r3（2026-07-31 复审闭环）**：① 快照字段与迁移对齐——V061 一并预留 `origin_consumer_id`（write-only，U6 启用）；存量非终态 DISTRIBUTED 行在 U2 preflight **drain-or-backfill**，否则违反「补偿只消费快照」不变量；② LOCAL_FIRST 去重升级为「双腿共享 receipts check-and-record（精确 `consumerId`）」，header 降为可选 fast-path，并前置「LOCAL_FIRST 消费注册面统一」约束；③ U4 写死类型边界方案候选（`IntegrationEventData` 泛型界限 vs 适配包装，§9-k），不允许实现期才发现；④ §9-i 补契约分发形态约束（只依赖独立版本化事件契约产物，禁依赖兄弟服务应用 API/Command）。
> **r4（2026-07-31 终审收口）**：修复 r3 引入的激活序倒挂（P1）——LOCAL_FIRST 的安全前置（双腿 receipts/注册面统一/无仓储 fail-fast）在 U6，而 U2 却声明其生效。采纳方案 1：**U2 只开通 DISTRIBUTED，`@Published(LOCAL_FIRST)` 由启动校验 gate（fail-fast）至 U6 一并解除**。连带：origin header 从「可选 fast-path」再降为**纯观测/诊断元数据**（任何 ACK-skip 必须以已确认 receipt 为依据，identity 匹配 ≠ 重复）；模块表补 `IntegrationEventData` 界限调整与 `origin_consumer_id` 列。
> **r5（2026-07-31 owner 裁决落档）**：§9 a～k 全部闭合——2.3 破坏性窗口；`IntegrationEvent` 与 Integration 消费/数据契约整族退役；对外发布一律 `@Published`；`EventBus.publish(E)` 只提供事务内 durable Outbox 语义；无 broker fail-fast；`@Published` 类即 wire contract；LOCAL_FIRST 无跨通道顺序屏障；`ReceivedEventRepository` 改中性 `EventData<? extends DomainEvent>` 边界。r4 中“保留 IntegrationEventData / repository 文本不动”的推荐方案由本轮明确作废。
> **r6（2026-07-31 U1 实施闭环）**：`partitionKey` 的持久化来源裁定为复用既有 `stream_id`，不新增第二真相列；补齐混版旧 writer 风险——V061 之后旧实例仍可写 `channel=NULL`，故 U2 在旧实例清场后必须再次按 `event_kind` 回填并先断言 `channel IS NULL = 0`，再执行 DISTRIBUTED 非终态快照 preflight。
> **r7（2026-07-31 U3 设计补充）**：解决 U3“接生产链”与“路由关闭”的职责冲突。U3 严格交付 capability-only：planner、事务 writer、中性 wire 与 Redis/Kafka 同步发送 SPI；聚合/显式 publish/listener/补偿接线全部留 U2。`EventJsonCodec(JsonElement)` 因 event-core 零 Gson 边界移出 U3；target mismatch 在 U3 抛专用异常，U2 状态机映射为 PARKED。详见 [U3 设计补充](./2026-07-31-u3-neutral-sending-capability-design.md)。

---

## 1. 一句话立项

把 `EventBus.domain()/integration()` 双通道拓扑收敛为「**单入口 + `@Published` 元数据路由 + per-channel Outbox**」：业务只定义一个事件对象，投递范围（LOCAL / DISTRIBUTED / LOCAL_FIRST）由声明期元数据决定；Outbox 按通道成行、逐通道走完整状态机；旧双总线接口**直接删除**（SR 式退役守卫 + 迁移指南），不留任何 `@Deprecated` shim。

这是 ADR-0002 §4 阶段三（P3-3 单总线 + per-channel Outbox）/ 阶段四（P3-4 LocalFirst + 双层去重）的正式立项，但**不是照抄**——SR-4d、2.1 Kafka 线、2.1 CQRS 线已推翻旧 P3-3 预案的四个核心前提（§4）。

## 2. 现状事实基线（2026-07-30 逐文件复核）

### 2.1 运行时仍是双总线

| 事实 | 证据 |
| --- | --- |
| 顶层硬分流 `domain()/integration()` | `orion-event-core/.../bus/EventBus.java:8` |
| 域侧签名 `publish(EventProcessingMode, DomainEventData<?>)`（进程内） | `bus/DomainEventBus.java:14`（SR-3a 后唯一签名） |
| 集成侧签名 `publish(IntegrationEventData<?>) : CompletableFuture<String>` | `bus/IntegrationEventBus.java:15` |
| AFTER_COMMIT 按事件类型双分流，两个 `@TransactionalEventListener` | `orion-spring/.../EventPublisherListener.java:37-47` |
| 补偿路径 `instanceof` 双分流 | `orion-outbox-core/.../CompensationExecutor.java:117-125` |
| 状态机键 = 裸 `eventId`（claim/markSucceed/markFailed 全链） | `EventPublisherListener.processEvents` + `OutboxEventService` |
| 适配器格局：Redis/Kafka **都只实现 `IntegrationEventBus`**，域侧永远 InMemory | `RedisEventBus.java:36` · `KafkaEventBus.java:45` · `InMemoryEventBus.java:23` |
| 缺省装配：InMemory(domain) + NoOp(integration) + `SimpleEventBusManager` 组合 | `starter-core/.../EventBusConfig.java:34-72` |
| 双 broker 互斥：classpath 即选择器，双 starter fail-fast | `KafkaBrokerExclusivityGuard`（ADR-0005 §2.5） |

**关键量化**：`domain()/integration()` 的生产调用点**只有 4 处**（listener 2 + compensation 2），其余引用全部集中在装配（EventBusConfig、两个 adapter auto-config、SimpleEventBusManager）与测试/夹具（Fake 双总线、starter 组合测试、守卫）。破坏面高度收敛。

### 2.2 SR-4d 之后的事件模型

- 类型层已父子：`api.IntegrationEvent extends DomainEvent`（default null 兜底，`orion-api/.../IntegrationEvent.java:23`）；**core 抽象基类仍 sibling**（ADR-0004「只合 api 不合 core」）。
- **自动 DomainEvent → IntegrationEvent 转换已删除**：`DomainEventBatchProcessor` 只产 DOMAIN Outbox 行 + 发域事务事件（`DomainEventBatchProcessor.java:75, 125-133`）；converter/manager/starter 装配全部不存在（ADR-0007 §8，不得复活）。
- **直发集成事件路径只剩机器、没有生产写入端**：`TransactionCommittedEventPublisher.publishIntegrationEvents` 全仓零生产调用方（仅测试驱动）；listener/补偿的 INTEGRATION 分支为其保留。
- 生产源码 `@Deprecated` = **0**（`DeprecatedManifestRetirementGuardTest` AST 守卫钉死）。

### 2.3 P3-2 元数据层已就位但「接线悬空」

- `@Published(delivery, topic, mode)` + `Delivery{LOCAL, DISTRIBUTED, LOCAL_FIRST}` + `MessageHeaders`（delivery/topic/mode/schemaVersion/partitionKey）+ `MetadataResolver`（纯 Java，`orion-event-core`）全部落地。
- `TopicResolver` 已被 Redis **和** Kafka 发布路径消费（`ObjectProvider` 惰性，`@Published.topic` 最高优先级）。
- `PublishedEventContractValidator`（启动 fail-fast）+ `PublishedEventContractRules`（test-support 可复用 ArchUnit）守住契约。
- **`DeliveryRouter` 在代码中不存在**；`MetadataResolver` 的解析结果没有任何发布扇出消费者。标注 `@Published(DISTRIBUTED)` 不会发往 broker。
- **`@Published` 业务使用 = 0**（仅测试夹具）；`IntegrationEvent` 业务子类 = 0。ADR-0002 §1.2 的「窗口期」论据在今天依然成立，且是最后窗口——扇出一旦接线、业务开始采用，迁移成本随用例数线性上涨。

### 2.4 Outbox 存储面

- `outbox_event`：`event_kind`(DOMAIN/INTEGRATION) + `event_type`/`schema_version`(P2-4) + `stream_id`/`sequence_no`(P2-6) + 状态机列；`idx_event_id` **UNIQUE**（`OutboxEvent.java:25`）——会拦住 LOCAL_FIRST 同 event_id 双行，必须降级。
- Flyway 现最大版本 = **`V2_0_0_060`**（projection-jpa）；ADR-0002 给 P3-3 预留的 `V2_0_0_054` **已作废**（被投影线越过，新脚本须 ≥ 061）。

## 3. 与既有裁决的关系（继承 / 覆盖 / 回写）

| ADR | 关系 |
| --- | --- |
| ADR-0001（双总线冻结） | 冻结条款自述「P3-3 前不推翻」——本立项即其预留的解冻动作；Filter 链边界**继承**：LOCAL 通道派发仍走 EventExchange 链，broker 发布仍不进链（可靠性由 Outbox 状态机承载）。 |
| ADR-0002（Superseded） | 本体承接。§2.3/§2.4/§2.5 主体设计沿用；§4 P3-3 行内四处过时假设由本设计修订（§4）。owner 裁决由 ADR-0008 Accepted 承载，ADR-0002 保留历史探索并标 Superseded。 |
| ADR-0003 | 默认值红线全量继承：`delivery=LOCAL` 零配置行为等价、`DISTRIBUTED` 必显式 topic 且 fail-fast、`mode=AUTO`、`partitionKey=arId→event_id`、`@Published(≠LOCAL)` 必带 `@RegisteredEvent`。 |
| ADR-0004 | 类型合并成果是本立项前置（已满足）；U5 进一步删除 api/core `IntegrationEvent`，非聚合 null 语义迁入统一 DomainEvent 模型。 |
| ADR-0005 | ① §2.2 三阶段解耦：触发信号复裁 = 本立项 U0 的显式用户裁决（§9-a）；② §2.5 单 broker classpath 互斥**继承**——DISTRIBUTED 通道运行期唯一映射到在场 broker，不引入多 broker 并存；③ §2.7 orion-core 泄漏（`IntegrationHandler` 绑 `core.IntegrationEvent`）明文归 P3-3 → 本立项 U4 领养。 |
| ADR-0006 | §2.8 前向兼容红线兑现：合并只换**绑定层**，`Projection` SPI 与两个参考实现不动；`Delivery` 轴保留（单总线消除的是类型/接口分裂，不是投递轴）；落地后按约回写 ADR-0006。 |
| ADR-0007 / SR-4d | **零 Deprecated 终态是硬约束**：旧接口退役不得走 `@Deprecated shim 一个大版本`，改 SR 式直接删除（守卫 RED→GREEN + 迁移指南 + 终态 manifest）；不复活 converter；`ExternalContractFilter` 仍只在真实外部 schema 需求出现时单独设计。owner 已确认无外部 `ReceivedEventRepository` 实现，ADR-0008 明确只覆盖其类型边界旧红线，receipt 持久化语义不变。 |

## 4. 旧 P3-3 预案的四个失效前提（本设计的修订点）

| # | 旧预案（ADR-0002 §4 / 09-P3 §7.2） | 现实 | 本设计修订 |
| --- | --- | --- | --- |
| 1 | 旧 `domain()/integration()` 留 `@Deprecated` shim 一个大版本 | ADR-0007/SR-4d 零 Deprecated 终态，shim 违宪 | **硬删除**：SR 式 retirement guard + 迁移指南章节 + 终态 manifest 更新（U5） |
| 2 | `channel` 回填 `CASE WHEN INTEGRATION THEN 'REDIS'` | 已有第二 broker（Kafka），值域写死 REDIS 会在 Kafka 部署下回填错误、换 broker 搁浅存量行 | channel 取**逻辑值 {LOCAL, DISTRIBUTED}**；DISTRIBUTED 运行期由 classpath 唯一映射到在场 broker（ADR-0005 §2.5）（§9-d） |
| 3 | 「`DomainEventBatchProcessor` 不再按类型拆两条产物」+ converter 降级为可选 | SR-4d 已删自动转换，批处理器本来就只产单产物；converter 已不存在 | 任务改写为「批处理器按 headers **扇出 per-channel 行**」；converter 相关表述全部作废 |
| 4 | `V2_0_0_054` 预留给 channel 列 | 投影线已用到 060 | 新迁移脚本编号 **`V2_0_0_061`** 起 |

另有两处旧文假设需同步作废：`@Published` 曾被描述为「本期不接扇出」（P3-2a 红线）——本立项正是接线动作；P3-2b 的「legacy `IntegrationEvent` 分布式兼容路径仅保留一个大版本」中所指 `generateTopic()` 已被 SR-3b 删除，剩余 legacy 支的终局见 §9-e。

## 5. 目标架构（推荐方案）

### 5.1 发布链路（DeliveryPlanner 深模块 + 不可变投递快照）

```text
业务事件（两个入口）
  ① aggregate.raise → DefaultDomainEventCollector.beforeCommit → DomainEventBatchProcessor（业务事务内）
  ② 显式直发 EventBus.publish(E)（门面，持久化语义见 §9-h）
  → DeliveryPlanner.plan(event)                                  # 共享深模块（orion-event-core）
       MetadataResolver.resolve(eventClass, arId, eventId) → MessageHeaders   # 已存在（P3-2a）
       route(headers)（planner 内纯函数）→ 通道集合：
            LOCAL        → [LOCAL]
            DISTRIBUTED  → [DISTRIBUTED]
            LOCAL_FIRST  → [LOCAL, DISTRIBUTED]
       → 每通道一份不可变 OutboxDelivery 投递快照：
            channel（逻辑值）· transportTarget（在场 broker，DISTRIBUTED 腿）· topic ·
            partitionKey（P2-6 stream_id 同口径）· schemaVersion（既有列）· originConsumerId（LOCAL_FIRST 去重身份，V061 预留列、U6 启用，§5.5）
  → 业务事务内逐快照写 outbox_event 行 + 发布统一 EventsTransactionCommittedEvent（载荷 = 快照集）
  → AFTER_COMMIT：EventPublisherListener 单一 listener
       逐快照 claim(eventId, channel) → ChannelPublisher[channel].publish(OutboxDelivery) → markSucceed/markFailed
            LOCAL       → LocalChannelPublisher：EventExchange Filter 链 → EventHandlerInvoker（今日域侧原链，SYNC）
            DISTRIBUTED → BrokerChannelPublisher：委托在场 broker adapter（Redis/Kafka）
  → 补偿：CompensationExecutor 经 mapper 从行重建同一 OutboxDelivery，与 AFTER_COMMIT 同构消费快照
```

要点：

- **扇出决策在持久化期一次完成并整体落行（r2/r3）**：channel、transportTarget、topic、partitionKey 全部随行固化为不可变快照；对 `LOCAL_FIRST`，`originConsumerId` 也随行固化（其他通道为 `NULL`）。AFTER_COMMIT 与补偿只消费快照、不重推注解/解析——彻底消除「解析结果随时间漂移」（r1 只固化 channel，补偿仍需重推 headers，是缺口）。代价明示：修正 `@Published.topic` 注解**不追溯**已计划行，存量非终态行的订正走 reconcile 运维口径（U0 落入迁移指南）。`LOCAL_FIRST` 的「本地成功、broker 失败」仍天然表达为两行各自状态（ADR-0002 §2.4 选②理由保持）。
- **快照用显式列、不用 headers JSON blob**：可从 payload/注解重推且无漂移风险的字段不入快照（避免第二真相源）；U1 已裁定 partitionKey 直接复用既有 `stream_id` 的持久值，不新增 `partition_key` 列或第二真相源；`OutboxDelivery.partitionKey` 只是消费该值的中性业务名称。
- **`EventBus` 收敛为门面，`DeliveryPlanner` 是唯一扇出决策点**：聚合路径与显式直发共享同一 planner，消除「自称单入口、聚合路径却绕过 EventBus」的矛盾（r1 缺陷）。示意：

  ```java
  public interface DeliveryPlanner {                 // 深模块：resolve + route + 生成不可变快照
      List<OutboxDelivery> plan(DomainEventEnvelope<? extends DomainEvent> event);
  }
  public interface ChannelPublisher {                // listener / compensation 按快照 channel 查表调用
      Channel channel();                             // LOCAL / DISTRIBUTED
      void publish(OutboxDelivery delivery);
  }
  public interface EventBus {                        // 门面：活动事务内 plan → persist → 提交事件
      void publish(DomainEventEnvelope<? extends DomainEvent> event);
  }
  ```

- **可靠性等级已裁决**：显式 publish 必须存在活动事务；所有快照在调用方事务内整体落行，回滚则全部回滚；
  返回只表示已加入当前事务，提交后 AFTER_COMMIT + 补偿提供 at-least-once。无事务立即失败，不即时直发，
  不隐式 `REQUIRES_NEW`。

- **transportTarget 是快照字段、不是路由键**：路由按逻辑 channel；行 target ≠ 在场 broker 时 **fail-loud/park，不静默重投**；切 broker 前必须 drain/reconcile 全部非终态 DISTRIBUTED 行（迁移指南强制项，§9-d）。
- **Outbox 驱动的 LOCAL 投递强制 SYNC**（与今日 `domain().publish(SYNC, …)` 等价）：`markSucceed` 的语义 = handler 已完成，不因 `mode` header 弱化；`mode≠SYNC` 的直发语义扩展明确 out-of-scope。
- 两个 Spring 提交事件（Domain/Integration 两个 `*TransactionCommittedEvent`）与端口双方法收敛为**单一事件 + 单一端口方法**（GA-0b 端口保留、方法合一）。
- Filter 链边界不变（ADR-0001 精神）：LOCAL 派发进链，broker 发布不进链。

### 5.2 事件模型统一口径

- 业务默认只写一个事件类：`implements DomainEvent`，零元数据 = 今日纯域事件行为（进程内、LOCAL）。跨进程 = 显式 `@Published(delivery=DISTRIBUTED|LOCAL_FIRST, topic="…")`（ADR-0003 红线原样继承）。
- **分段开闸**：U2 只开通 `DISTRIBUTED`；在 U6 的共享 receipts、统一注册面与幂等仓储 fail-fast 均验收前，`LOCAL_FIRST` 必须由启动校验在任何 Outbox 行写入前拒绝，不能半开闸或退化为其他 delivery。U6 才解除该 gate 并正式启用双投递。
- `api.IntegrationEvent` 与 `core.event.integration.IntegrationEvent` **均在 U5 删除**；没有“类型即
  DISTRIBUTED”的隐式兼容路径，对外发布一律显式 `@Published`。
- `event_kind` 只在 expand/backfill 期间作为历史 DOMAIN/INTEGRATION 行的迁移判别，不再代表活跃 payload
  契约族，也不得参与 U2 后的运行时路由推断。
- 统一模型必须承接非聚合事件：原 `IntegrationEvent` 的 `getArId()/getVersion()` null default 语义迁入
  DomainEvent 目标契约，不能以保留旧 core 基类兜底。
- 标注 `@Published(≠LOCAL)` 的事件类本身就是 wire contract：显式 topic/type/schema version；兄弟服务
  只能依赖独立版本化事件契约薄 jar，或按 type/version 对齐镜像 DTO，禁止依赖兄弟 application API/Command。

### 5.3 Broker 通道 SPI（03 §4 目标的调整版兑现）

现状 `IntegrationEventBus.publish(IntegrationEventData<?>)` 无法承载「域事件上 broker」。本立项兑现 03-abstractions §4 一直未实现的目标 SPI（同步签名红线）：

```java
// orion-event-core（替代 IntegrationEventBus 成为 broker adapter 的唯一发布端口）
public interface EventBusImplementation {
    String type();                              // "redis" / "kafka"
    void publish(OutboxDelivery delivery);      // r2：消费不可变快照（topic/partitionKey/target 随行），同步：成功返回，失败抛出
}
```

- Redis/Kafka 适配器改实现此端口；**topic/partitionKey 从快照读取，不再在发布时解析**——`TopicResolver` 的消费点上移到 `DeliveryPlanner`（计划期一次解析），适配器内的 `ObjectProvider<TopicResolver>` 惰性链随 U5 一并收编；Kafka 内部 send+join。订阅侧 SPI（`subscribe/Subscription`）**不在本立项**（消费容器已各自成熟，归一属未来议题）。
- README 跨任务遗留 **#10** 不在 U3 领养：`EventJsonCodec` 位于零 Gson 的 event-core，不能暴露 `JsonElement`。消费端双解析优化移到 U4 或独立的 serializer-neutral codec 任务；#12（codec 测试 fake 收敛）亦不在 U3 顺带处理。

### 5.4 消费端契约边界收口（LOCAL_FIRST 的前置）

`IntegrationEventHandlerInvoker` 的 `IntegrationHandler<E extends core.IntegrationEvent>` 类型绑定是 ADR-0005 §2.7 点名「归 P3-3」的 D2 泄漏，也是「纯 DomainEvent 上 broker 后无法 typed dispatch」的直接阻塞。U4 把远端消费 handler 边界收口到 **api 事件契约**（镜像 P2-3 已完成的本地侧收口），同时销账 Redis/Kafka adapter 对 `orion-core` 的依赖。幂等语义零变化：`(consumer_id, event_id)` 预检 + 唯一约束仲裁（K6 修复形态）原样保留。

**类型边界硬约束（r5 owner 裁决）**：不放宽或包装旧 `IntegrationEventData`，而是在 2.3 彻底删除
Integration 数据/消费契约。U4 新建中性
`ReceivedEventEnvelope<T extends DomainEvent> extends DomainEventEnvelope<T>` 承载
topic/eventType/schemaVersion/broker position，并可直接进入 receipt repository；仓储权威 FQN 为
`com.orion.event.core.receive.ReceivedEventRepository`，其 `save(...)` 改为
`save(DomainEventEnvelope<? extends DomainEvent>, String consumerId)`。owner 已确认无外部 repository 实现，故不提供
旧签名 bridge。`received_event` 表、`(consumer_id,event_id)` 唯一约束和事务/并发仲裁语义保持不变。

### 5.5 LocalFirst + 双层去重（阶段四）

- **「同一逻辑 consumer」的身份 = 持久化的精确 `consumerId`（r3 修订）**，不是模糊的 group 猜测：复用 P2-7 既有 consumerId 多级解析链（`OrionJpaStarterAutoConfig` 的配置链，支持显式覆盖），随快照落 `origin_consumer_id` 列。r2 的「group 字符串比对」不够精确，作废。
- **去重权威 = 双腿共享 receipts check-and-record**：LOCAL_FIRST 事件的**两条腿都**对
  `(consumerId, eventId)` 做「exists 预检 → save 记录 → 派发」（复用 P2-7 仓储与唯一约束仲裁）——
  先到者胜、后到者跳过，正确性与投递顺序无关。附带收益：本地腿终态 FAILED 时远端腿照常处理。
  `origin_consumer_id` header 仅保留为观测/诊断元数据；任何 ACK-skip 必须以 receipt 为依据。
- **前置约束：LOCAL_FIRST 的消费注册面必须统一**——今日本地腿走 `EventHandlerInvoker`（`orion-event-core`，本地 handler 集）、broker 腿走 `IntegrationEventHandlerInvoker`（`orion-spring`，另一 handler 集），两腿 handler 集不同则「重复」概念不成立、skip 必错。U4 统一 api 级 handler 契约后，U6 要求 LOCAL_FIRST 事件的本地/远端派发命中**同一注册面**；本地腿的 receipt 写入进本地派发同一事务（装配在 starter-jpa 侧，镜像 `IntegrationEventHandlerInvoker`）。
- **LOCAL_FIRST 需要幂等仓储在场**：`ReceivedEventRepository` 缺席（无 starter-jpa）时声明 LOCAL_FIRST → 启动 fail-fast（配置错误），不静默降级。
- **broker-only handler 禁止项（U4 owner 覆盖裁决）**：`ReceivedEventHandler` 不属于两腿共享的业务
  handler 注册面，现行整组 receipt 无法安全去重该绑定。因此固定规则是
  **LOCAL_FIRST + broker-only ReceivedEventHandler => U6 startup fail-fast**；异步投影属于此类。
  支持该组合须另立 per-binding receipt ADR，`DISTRIBUTED` 异步投影不受影响。本项覆盖 ADR-0006 §2.6
  “Redis 腿可驱动 C3a 异步投影”的旧描述。
- **交付门（r4，修复激活序倒挂）**：本节三项安全前置（双腿 receipts、注册面统一、无仓储 fail-fast）全部由 U6 交付，因此 **U2 只开通 DISTRIBUTED**——`@Published(LOCAL_FIRST)` 在 U6 前由启动校验（`PublishedEventContractValidator` 扩展 gate 规则）fail-fast 拒绝，U6 交付安全前置后一并解除。避免 U2~U6 窗口重新暴露 r2 已识别的注册面不一致/误重复问题。
- **顺序语义已裁决**：双投递、无跨通道顺序屏障；「先本地」仅为 happy path 发布次序。未来严格
  “本地成功后再远端”必须新建 `LOCAL_THEN_DISTRIBUTED` 模式并另立 ADR。
- **不引入 LOCAL 非持久旁路**：本窗口不增加 `orion.event.local.durable=false` 一类开关。所有由
  `EventBus.publish` 或聚合收集进入 planner 的通道都先落快照；否则会重新产生第二种可靠性等级并破坏
  “返回只表示加入当前事务”的统一语义。

### 5.6 数据迁移（expand-contract 两段式，r2 修订）

r1 的「四步一次做完 + 手工回滚」作废：双行出现后 `UNIQUE(event_id)` 无法重建；且 Outbox 状态机明确支持多实例，滚动升级期旧二进制按 `event_id` 键更新会命中双行（服务层预期影响行数 = 1）。改为：

**Expand（U1 · `V2_0_0_061`）——只加列，不收紧、不动索引，可回滚：**

```sql
ALTER TABLE outbox_event
  ADD COLUMN channel            VARCHAR(16)  NULL,
  ADD COLUMN transport_target   VARCHAR(16)  NULL,   -- DISTRIBUTED 腿的在场 broker；快照字段，非路由键
  ADD COLUMN topic              VARCHAR(255) NULL,   -- partitionKey 复用 stream_id，不新增独立列
  ADD COLUMN origin_consumer_id VARCHAR(255) NULL;   -- LOCAL_FIRST 去重身份（§5.5）；write-only 预留（P2-6 惯例），U6 启用
-- 历史行按 event_kind 回填逻辑通道（broker 中立）
UPDATE outbox_event SET channel =
  CASE WHEN event_kind = 'INTEGRATION' THEN 'DISTRIBUTED' ELSE 'LOCAL' END
WHERE channel IS NULL;
-- Rollback（本段有效）：DROP COLUMN channel, transport_target, topic, origin_consumer_id;
```

新代码兼容读（`channel` NULL 视同回填值）+ 兼容写；`idx_event_id` UNIQUE 仍在、全库仍一事件一行，旧二进制不受影响。注意 V061 的 UPDATE 只覆盖执行迁移时已经存在的行：U1～U4 混跑期，旧二进制仍会合法插入 `channel=NULL`，这是 expand 兼容性的预期结果，不得在 U1 把列提前收紧。

**存量非终态行的快照补齐（r3/r6，U2 preflight 强制项）**：所有旧 writer 下线后，先再次执行与 V061 相同的 `event_kind → channel` 回填，并断言 `channel IS NULL` 计数为 0；否则混跑期新增行会绕过后续 DISTRIBUTED 查询，并让 V062 `NOT NULL` 直接失败。随后处理历史 DISTRIBUTED（原 INTEGRATION）行：这些行只有 `channel`，`topic`/`transport_target` 仍为 NULL——若带病进入 U2，会违反「补偿只消费快照、不再解析」不变量。U2 开闸前二选一：**drain**（在旧路径仍活跃的 U1~U4 窗口内把非终态 DISTRIBUTED 行补偿至终态、清零残留）或 **backfill**（对残留行执行一次性工具回填 `topic`/`transport_target`，按当时在场 broker 与 TopicResolver 解析，作为迁移期一次性动作、不是运行时回退路径）。第二项断言为：`channel='DISTRIBUTED' AND state NOT IN ('SUCCEED') AND (topic IS NULL OR transport_target IS NULL)` 计数为 0。此后 DISTRIBUTED 行 `topic`/`transport_target` 非空由写入端（planner 必填）+ preflight 保证，DDL 不做条件约束。

**Contract（U2 前置迁移步 · `V2_0_0_062`）——仅在旧实例全部下线后执行：**

```sql
ALTER TABLE outbox_event MODIFY channel VARCHAR(16) NOT NULL;
ALTER TABLE outbox_event
  DROP INDEX idx_event_id,
  ADD UNIQUE KEY uk_outbox_event_channel (event_id, channel);   -- event_id 仍前导列，点查/抢占无回退
```

唯一索引置换是扇出（LOCAL_FIRST 双行）的开闸前提，也是**不可逆点**：激活后 **roll-forward only**——回退只允许「新代码兼容退化」（路由退化单通道），不承诺 DDL 回滚。

**状态机键连带改造**（per-channel 行的必然涟漪）：`OutboxEventService.claim/markSucceed/markFailed` 键从 `eventId` 扩展为 `(eventId, channel)`；波及 `JpaOutboxEventService`、`OutboxEventRepository` 查询、`EventPublisherListener`、`CompensationExecutor`、`OutboxEventMapper`（重建 `OutboxDelivery` 快照）、`OutboxEvent` 实体 `@Index` 与构造器、test-support 的 `OutboxRowFixtures`/`OutboxAssertions` DSL（`assertEventually(eventId, channel)` 重载）。调用点收敛在发布器/补偿/夹具内，不外溢业务 API。

### 5.7 模块边界

| 落点 | 内容 | 约束 |
| --- | --- | --- |
| `orion-api` | 统一 `DomainEvent` 非聚合语义；U5 删除 `IntegrationEvent` / `IntegrationEventData` 家族；`@Published`/`Delivery`/`MessageHeaders` 保留 | 纯度不动（仅 JDK + jakarta.validation） |
| `orion-event-core` | `Channel`、`DeliveryPlanner`(+默认实现，内含 route 纯函数)、`OutboxDelivery`、中性发送 envelope、`ChannelPublisher`、门面 `EventBus`、`EventBusImplementation` | enforcer 仅 `orion-api`+slf4j+lombok；零 Spring/Reactor；`EventJsonCodec` 不暴露 Gson AST |
| `orion-event-bus-inmemory` | `LocalChannelPublisher`（吃现有 Filter 链 + `EventHandlerInvoker`） | 仍 orion-core-free |
| `orion-event-bus-redis/kafka` | 切 `EventBusImplementation`；`BrokerChannelPublisher` 装配 | 摘 `orion-core` 依赖（U4 后） |
| `orion-outbox-core/-jpa` | 快照列（channel/transport_target/topic/origin_consumer_id）expand-contract 迁移、键扩展、批处理器接 `DeliveryPlanner`、补偿按快照 | 迁移脚本归 outbox-jpa |
| `orion-spring` | listener 合一；中性 `ReceivedEventEnvelope` 与统一 handler/invoker 注册面 | — |
| `orion-spring-boot-starter-core` | `EventBusConfig` 重写（router/channel publisher/单入口装配）+ capability gate | 存在 DISTRIBUTED/LOCAL_FIRST 声明但无 broker 时 fail-fast；NoOp 仅测试显式 opt-in；U6 前 LOCAL_FIRST pre-write fail-fast |
| `orion-spring-boot-starter-jpa` | `consumerId` 注入、receipt-aware LOCAL_FIRST 本地派发装配（与本地 handler 同事务） | `LOCAL_FIRST` 必须有 `ReceivedEventRepository`，缺席 fail-fast |
| `orion-test-support-core` | Fake 双总线 → 单一 `FakeEventBus` + channel 断言 DSL | 不引 starter 依赖 |

### 5.8 错误处理与失败语义（继承为主）

- per-channel 行各自 INIT/PROCESSING/SUCCEED/FAILED + lease 抢占 + 补偿重试——P0-3/P0-4 状态机零语义变更，只换键粒度；部分成功（本地成功、broker 失败）首次可精确表达与补偿。
- broker 侧 PEL/DLQ（Redis）与 offset/DLT（Kafka）机制不变；消费幂等不变。
- `DISTRIBUTED` 无 topic → 启动 fail-fast（P3-2b 既有校验自动覆盖新路径）。
- 快照 `transport_target` ≠ 在场 broker → **fail-loud/park**，不静默重投到新 broker（切换前必须 drain/reconcile，§9-d）。

## 6. 方案对比

| 方案 | 描述 | 取舍 | 结论 |
| --- | --- | --- | --- |
| **A · 一步到位** | 单窗口一次 commit 链完成路由+存储+退役+LocalFirst | 改动纠缠（schema、拓扑、SPI、删除四类变更互相掩盖回归信号），验收不可分 | 否——违背仓内「任务单一职责 + 独立可验收」纪律 |
| **B · 分段受控合并（推荐，r4 序）** | 先存储 expand（U1，行为等价）→ 再通用发送/消费能力（U3/U4，additive、路由关闭）→ 再激活 LOCAL / DISTRIBUTED（U2，contract 收紧）→ 退役（U5）→ receipts/统一注册面验收后开通 LocalFirst（U6）→ 门禁（U7）；每步独立 RED→GREEN + IT | 窗口内新旧接口短暂共存（不标 `@Deprecated`，发布前删净，终态零 Deprecated 不破） | **推荐**——复刻 SR 线已验证的「additive 先行、破坏收尾、守卫钉死」节奏；U2→U6 窗口对 `LOCAL_FIRST` 保持 pre-write fail-fast，避免能力未到即开闸 |
| **C · 只合入口不删接口** | 增设单入口与 router，`domain()/integration()` 长期保留 | 三套入口并存、SPI 双份维护成本原封不动；「零 Deprecated」精神下留冗余接口即永久双轨 | 否——不解决立项要解决的问题 |

## 7. 测试与验收策略（仓内硬约束原样适用）

| 层 | 覆盖 |
| --- | --- |
| H2 单测 | `DeliveryPlanner` 路由/快照生成对拍、事务外 publish fail-fast、事务回滚、`originConsumerId` 快照、U2 阶段 `LOCAL_FIRST` pre-write fail-fast、状态机 `(eventId, channel)` 条件更新、`channel` NULL 兼容读 |
| Testcontainers IT（MySQL） | **Expand 段**（V2_0_0_061）：老库 DOMAIN/INTEGRATION 混合数据回填归类正确、旧键读写不受影响（混版兼容）、DROP COLUMN 回滚可执行；**Contract 段**（V2_0_0_062）：preflight 先断言 `channel IS NULL = 0`，再断言非终态 DISTRIBUTED 行快照字段缺失计数 = 0；验证 LOCAL_FIRST 双行可插入、`(eventId, channel)` 并发抢占与 `uk` 前导列点查 |
| Testcontainers IT（Redis/Kafka） | `EventBusImplementation` 切换后 Redis/Kafka Fidelity 回归（K6/C6c 套件重跑）；U2 窗口 `@Published(DISTRIBUTED)` 域事件端到端（发布→broker→typed handler→幂等）且 `LOCAL_FIRST` 在写行前 fail-fast；U6 后 LocalFirst 双腿 receipts：本地先成→远端跳过、**broker 先到→处理并记录、本地腿跳过**、本地终态失败→远端兜底、异 consumerId 照常消费；`transport_target` 不匹配 → park 不重投 |
| 退役守卫 | SR 式 guard：删除集（`EventBus.domain()/integration()`、`DomainEventBus`、`IntegrationEventBus`、`SimpleEventBusManager`、Fake 双总线等）AST/FQN 扫描 RED→GREEN |
| 性能门禁（ADR-0002 §5 ③） | GA-1 harness 复测：命令→AFTER_COMMIT < 50ms 不退化；`uk_outbox_event_channel` 前导列点查无回退；补偿 1 万条 < 5s |
| 稳定性门禁 | 全 Reactor 5× 零 flaky（SR-4b-b 同口径：Surefire XML 全量计数，每轮一致） |

禁止项照旧：不用 mock 模拟 Redis/Kafka/MySQL 语义；IT 只进 `orion-integration-test`；test-support-core 不引 JPA/Redis/starter。

## 8. 任务拆解基线（已进入 `09-execution-plan-2.x-unified-bus.md`）

| 任务 | 内容 | 性质 |
| --- | --- | --- |
| **U0** | 立 ADR-0008（触发信号复裁 + per-channel 快照语义评审 = 门禁② + §9 a~k 裁决落档）+ 回写 ADR-0001～0007 与 02/03/05/08/10 + 新建执行计划 + reconcile/切 broker/存量行 drain-or-backfill 运维口径入迁移指南 | 非编码 |
| **U1** | per-channel 存储 **expand**：`V2_0_0_061`（channel/transport_target/topic/origin_consumer_id nullable + channel 回填，origin 列为 write-only 预留；partitionKey 复用 `stream_id`）+ 实体/端口快照字段 + `DeliveryPlanner`/`OutboxDelivery` 骨架（纯 Java，未接线）+ 迁移/混版兼容 IT；旧 `event_id` 唯一键和状态机调用语义暂时不动（拓扑不动，行为等价，可回滚） | additive |
| **U3** | 通用**发送**能力（additive、路由关闭）：默认 planner + 事务 writer + `EventBusImplementation.publish(OutboxDelivery)` SPI + Redis/Kafka 通用 wire envelope（承载纯 DomainEvent payload）；不接聚合/显式 publish/listener/补偿，旧 `IntegrationEventBus` 路径并行不动 | additive |
| **U4** | 通用**消费**能力（路由关闭）：新增中性 `ReceivedEventEnvelope<T extends DomainEvent>` + typed dispatch api 化 + `ReceivedEventRepository.save(DomainEventEnvelope<? extends DomainEvent>, consumerId)` SPI 破坏 + 纯 DomainEvent wire 消息可反序列化派发；旧 Integration 路由仅在分支内短暂委托中性能力，U5 删除 | 半破坏 |
| **U2** | **激活 LOCAL / DISTRIBUTED 扇出（不可逆点）**：**preflight = 旧实例清场 + 混跑 NULL channel 二次回填/零值断言 + 存量非终态 DISTRIBUTED 行 drain-or-backfill（§5.6 第二项断言计数为 0）** + `V2_0_0_062` contract 收紧（NOT NULL + `uk` 置换）+ 批处理器/直发经 `DeliveryPlanner` 产快照行 + 提交事件/端口合一 + listener/补偿按快照派发（默认 LOCAL 行为等价；**仅开通 `@Published(DISTRIBUTED)`，`@Published(LOCAL_FIRST)` 由启动校验 gate fail-fast 至 U6**；此后 roll-forward only） | 核心 |
| **U5** | Integration 家族与双总线整批退役：除旧 bus/组合器外，一并删除 api/core `IntegrationEvent`、`IntegrationEventData` 全族、Integration handler/consumer/invoker/type/topic/position/committed-event 与 legacy fallback；所有 fixture 迁 `DomainEvent + @Published`；retirement guard + 终态 manifest | **破坏** |
| **U6** | **正式开通 LOCAL_FIRST（解除 U2 gate）**：双腿共享 receipts check-and-record（精确 `consumerId`，`origin_consumer_id` 列启用）+ 消费注册面统一 + 无幂等仓储 fail-fast + origin header 仅观测/诊断（ACK-skip 必须以已确认 receipt 为据） | 增强 |
| **U7** | Unified-Bus Fidelity IT + GA-1 性能复测（门禁③）+ 全 Reactor 5× 门禁 | 门禁 |

依赖（**r4 执行序，「能力先行、分段开闸」**）：`U0 → U1 → U3 → U4 → U2 → U5 → U6 → U7`；U3 与 U4 可部分并行；文档回写与各任务并行。U2 之前路由保持关闭（`@Published(≠LOCAL)` 仅声明+校验，与今日一致）；U2 开闸后仅产生分布式 DomainEvent 的单条 DISTRIBUTED 行，`LOCAL_FIRST` 仍在写入前 fail-fast；U6 才产出 LOCAL + DISTRIBUTED 双行。分支命名沿 SR 惯例：`refactor/2x-u{N}-{kebab}`，每任务落 commit 即写 `acceptance/2x-u{N}-*.md`。

## 9. Owner 裁决（2026-07-31，U0 权威输入）

| 项 | 最终裁决 |
| --- | --- |
| **a** | 四个业务触发信号虽未客观成立，仍由 owner 主动立项；依据是零业务占用窗口和双 SPI 维护成本，不继续等待外部信号。 |
| **b** | 2.2 作为 SR 退役终点定版；U 线进入 **2.3 破坏性窗口**。 |
| **c** | LOCAL_FIRST 与单总线在同一 2.3 窗口交付，但只在 U6 安全前置通过后开闸。 |
| **d** | channel 为逻辑 `{LOCAL,DISTRIBUTED}`；`transport_target` 是不可变快照而非路由键；target mismatch park；切 broker 前 drain/reconcile；不做多 broker 并存。 |
| **e** | `IntegrationEvent` 一并退役；对外发布一律 `DomainEvent + @Published`，无 legacy 类型隐式路由。 |
| **f** | ADR-0002 标记 **Superseded by ADR-0008**，不整体转 Accepted。 |
| **g** | 有 DISTRIBUTED/LOCAL_FIRST 声明但无 broker 时启动 fail-fast；LOCAL-only 可无 broker；NoOp 仅测试显式 opt-in。 |
| **h** | `EventBus.publish(E)` 必须在活动事务内由 planner 写 per-channel Outbox；提交后 at-least-once；无事务 fail-fast，不即时 fallback，不 `REQUIRES_NEW`。 |
| **i** | `@Published(≠LOCAL)` 事件类自身就是 wire contract；用 schema version + upgrader 演进；兄弟服务只共享薄事件契约或镜像 DTO，禁止依赖 application API/Command。 |
| **j** | LOCAL_FIRST 是双投递且无跨通道顺序屏障；严格本地成功后远端需另立 `LOCAL_THEN_DISTRIBUTED` 模式/ADR。 |
| **k** | 彻底删除 Integration 数据/消费契约；repository 改中性 `DomainEventEnvelope<? extends DomainEvent>` 边界，中性 envelope 承载 broker 元数据；receipt DB/唯一键/事务语义不变。 |

以上裁决已由 [ADR-0008](../../../document/project-refactor-plan/adr/0008-unified-event-model-and-bus.md)
Accepted 承载。r1～r4 中与本表冲突的“推荐/待定”文字只作为评审过程历史，不再具有执行权威。

## 10. 明确不做（范围红线）

Polling/CDC 发布模式（08 §1 模式 B/C）、多 broker 并存仲裁（ADR-0005 预留独立 ADR）、
`ExternalContractFilter`（等真实外部 schema 需求，ADR-0007 §8）、broker 订阅生命周期 SPI 归一、
receipt 数据库模型重构、`LOCAL_THEN_DISTRIBUTED`、Reactor 化、event store/rebuild、
`Message<H,P>` 完整重构。

## 11. Refs

- 前身与门禁：ADR-0002 §2/§4/§5/§7 · 10-event-model-comparison §6/§7 · 09-execution-plan-p3 §7.2
- 约束来源：ADR-0001 §2.2 · ADR-0003 §2 · ADR-0004 · ADR-0005 §2.2/§2.5/§2.7 · ADR-0006 §2.8 · ADR-0007 §8
- 现状证据：§2 逐文件引用 · acceptance/README（SR-0～SR-4d 全 ✅、遗留 #10/#12/#15）· GA-1 性能基线 harness
- U0 产物：`adr/0008-unified-event-model-and-bus.md` · `09-execution-plan-2.x-unified-bus.md` ·
  `migration/2.3-unified-event-bus-upgrade.md`
