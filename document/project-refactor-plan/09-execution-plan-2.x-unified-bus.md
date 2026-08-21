# 09 · 执行计划（2.3 统一事件模型与单一事件总线）

> 上级文档：[`../project-refactor-plan.md`](../project-refactor-plan.md)
> 权威裁决：[ADR-0008](./adr/0008-unified-event-model-and-bus.md)
> 设计基线：[`../../docs/superpowers/specs/2026-07-30-unified-event-bus-merge-kickoff-design.md`](../../docs/superpowers/specs/2026-07-30-unified-event-bus-merge-kickoff-design.md)
> 迁移指南：[`migration/2.3-unified-event-bus-upgrade.md`](./migration/2.3-unified-event-bus-upgrade.md)
> 状态：**U0～U7 已验收（U6-S2、U6-S3 行为验收通过、历史 TDD 门禁未满足并已登记；U7 于 2026-08-21 以共享 codec、终态 manifest、真实容器、性能与双轴复审完成收口）**
> 版本策略：2.2 为 SR 退役终点；本计划在 **2.3 破坏性窗口**执行。U6-S4b 已关闭兼容窗口，当前终态为零生产 Deprecated、零 Integration/EventBus 兼容面。

---

## 0. 执行红线

- 固定顺序：`U0 → U1 → U3 → U4 → U2 → U5 → U6 → U7`。
- U3/U4 可局部并行；U2 必须等待二者验收，不能先激活再补能力。
- U2 只激活 DISTRIBUTED；LOCAL_FIRST 在 U6 前必须 pre-write fail-fast。
- `DurableEventPublisher.publish/publishAll` 是唯一活跃发布端口，只允许在活动事务内经 `DeliveryPlanner` 写快照；不得即时 fallback 或
  `REQUIRES_NEW`。旧 `EventBus.publish(E)` facade 已在 U6-S4b 删除。
- 补偿只读不可变快照；不得重新解析注解、TopicResolver 或当前 broker。
- U5 删除全部 Integration 类型/命名/旧总线，不留 Integration shim；U6-S4b 已删除 EventBus 发布 facade、
  starter bean 与两个 listener 旧构造器，并将生产 `@Deprecated` 清单恢复为空。
- 每个任务控制在 1～3 个工程日，独立可编译、可验收，并新增对应 acceptance 记录。

---

## U0 · ADR、版本与兼容策略落档（1 天，文档）

### 范围

接受 ADR-0008，把 §9 a～k 的 owner 裁决转成权威决策；终态化 ADR-0002；冻结 2.3 版本、执行序、
迁移 preflight、roll-forward 和零兼容策略。回写所有仍把双总线/Integration 模型写成当前终态的权威文档。

### 影响文件

- `document/project-refactor-plan/adr/0001-*.md` ～ `0008-*.md`
- `document/project-refactor-plan/{02-architecture,03-abstractions,05-roadmap,08-future-evolution,10-event-model-comparison}.md`
- `document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md`
- `document/project-refactor-plan/migration/2.3-unified-event-bus-upgrade.md`
- `document/project-refactor-plan.md`
- `docs/superpowers/specs/2026-07-30-unified-event-bus-merge-kickoff-design.md`

### 验收

- ADR-0008 Accepted；ADR-0002 明确 Superseded。
- a～k 每项只有一个无歧义的最终结论。
- 旧术语命中仅位于显式历史或“U5 删除对象”上下文。
- `git diff --check` 通过；未修改生产源码、测试源码或迁移 SQL。

### 依赖

无。U0 是其余任务的唯一启动门。

### 参考

- [ADR-0008](./adr/0008-unified-event-model-and-bus.md)
- [立项设计](../../docs/superpowers/specs/2026-07-30-unified-event-bus-merge-kickoff-design.md)

---

## U1 · Outbox 快照 expand（2～3 天）

### 范围

新增 per-channel 快照存储能力但保持 2.2 读写行为：增加 `channel`、`transport_target`、`topic` 与
`origin_consumer_id`；既有行回填单通道值；端口/实体支持新字段；旧 `event_id` 唯一键暂时保留。
同时在纯 Java 边界建立 `Channel`、`OutboxDelivery` 与 `DeliveryPlanner` 端口骨架但不接路由。
新列和新端口在后续任务启用前均是兼容或 write-only 预留。

### 影响文件

- `orion-outbox/orion-outbox-jpa/src/main/resources/db/migration/V2_0_0_061__*.sql`
- `orion-outbox-core/.../OutboxEventEntity.java`
- `orion-outbox/orion-outbox-jpa/.../OutboxEvent.java`
- `orion-event-core` 的 `Channel` / `OutboxDelivery` / `DeliveryPlanner` 端口骨架
- Outbox 实体构造、fixture、example 基线 DDL、MySQL migration IT
- `orion-integration-test` 的混版/回填验证

### 验收

- 老库 DOMAIN/INTEGRATION 混合数据可无损回填；旧代码仍可读写。
- 默认行为仍是一事件一行，既有唯一键与状态机语义不变。
- 新列值、索引和回滚 SQL 经真 MySQL 验证。
- planner 端口保持纯 Java、没有生产调用点，未改变 2.2 拓扑。
- 迁移脚本可由 2.2 基线顺序升级，且不提前启用 LOCAL_FIRST。

### 依赖

U0。

### 参考

- ADR-0008 §2.4
- 立项设计 §5.1 / §5.6
- [U1 验收记录](./acceptance/2x-u1-outbox-snapshot-expand.md)

---

## U3 · 中性发送能力（2～3 天）

### 范围

实现 `DeliveryPlanner`、不可变 `OutboxDelivery` 快照与中性的 distributed publisher 边界。
新增事务 writer 能力并验证其加入调用方事务；Redis/Kafka 发送端消费相同快照字段，
`transport_target` 不匹配时 fail-loud 且不做动态改投。U3 不接聚合事件、`EventBus.publish(E)`、listener
或补偿；这些生产接线全部留 U2，能力落地期间路由保持关闭。完整裁决见
[U3 设计补充](../../docs/superpowers/specs/2026-07-31-u3-neutral-sending-capability-design.md)。

### 影响文件

- `orion-event-core`：`DeliveryPlanner` 默认实现、中性 wire envelope、broker SPI、快照/通道模型
- `orion-outbox-core` / `orion-outbox-jpa`：快照写入端口与实现
- `orion-event-bus-redis` / `orion-event-bus-kafka`：中性 publisher adapter
- adapter 既有 auto-config：同一 bean 暴露新旧发送 SPI，不新增生产调用者
- planner、事务回滚、adapter fidelity 与 target mismatch 测试

### 验收

- writer 无事务确定性失败；有事务时提交/回滚分别持久化/撤销全部计划行。
- planner 完整表达 LOCAL/DISTRIBUTED/LOCAL_FIRST；V062 前 writer 对同 eventId 双行在 SQL 前失败。
- Redis/Kafka 对同一快照的 topic/type/schema/partition payload 对拍一致。
- target mismatch 零 broker I/O；Kafka 新 SPI 等待 ack、失败同步抛出。
- 新能力没有生产调用点，2.2 默认行为与旧 Integration wire 格式无变化。

### 依赖

U1。

### 参考

- ADR-0008 §2.3 / §2.4
- ADR-0005 的 adapter fidelity 与失败闭环
- [U3 验收记录](./acceptance/2x-u3-neutral-sending-capability.md)

---

## U4 · 中性消费与 receipt SPI（2～3 天）

### 范围

建立 `ReceivedEventEnvelope<T extends DomainEvent> extends DomainEventEnvelope<T>` 和统一 handler 注册面；将
`com.orion.event.core.receive.ReceivedEventRepository#save(...)` 改为
`save(DomainEventEnvelope<? extends DomainEvent>, String consumerId)`；Redis/Kafka 反序列化、typed dispatch、
position、receipt 全部摘除 Integration 类型约束。为避免 U2 前断链，旧 Integration 路由可在分支中短暂
委托中性能力，但不新增 shim/Deprecated，U5 必须整族删除。

### 影响文件

- `orion-api`：`DomainEventEnvelope` / `DomainEvent` 非聚合语义
- `orion-event-core`：继承 `DomainEventEnvelope<T>` 的中性 envelope、handler/consumer/position 契约
- `orion-core` / `orion-spring`：统一 invoker 与注册面
- `orion-event-bus-redis` / `orion-event-bus-kafka`：中性 codec/listener
- `orion-jpa`：`ReceivedEventRepository` 与 `JpaReceivedEventRepository`
- starter-JPA / integration-test 的 receipt、并发和 typed dispatch 测试

### 验收

- 纯 `DomainEvent` wire 消息能由 Redis/Kafka 反序列化、升级、typed dispatch，并以同一 envelope
  直接记 receipt。
- `(consumer_id,event_id)` 唯一约束与并发先到者胜语义不变。
- repository 生产实现、调用点和测试不再要求 Integration payload。
- 无外部实现兼容层；公共 SPI 破坏进入 2.3 迁移指南。
- broker-only envelope handler 与业务 payload handler 分开登记；U6 固定执行
  **LOCAL_FIRST + broker-only ReceivedEventHandler => U6 startup fail-fast**，DISTRIBUTED 异步投影不受影响。

### 依赖

U1；可与 U3 局部并行，U2 同时等待 U3/U4。

### 参考

- ADR-0008 §2.6
- ADR-0006 的投影/receipt 事务边界
- ADR-0007 §8 的旧终态与 ADR-0008 覆盖说明

---

## U2 · 激活 DISTRIBUTED 扇出（2～3 天，不可逆点）

> 实施状态（2026-08-03）：实现、review follow-up、真实 MySQL/Redis/Kafka Testcontainers 矩阵和完整
> reactor 零错误门禁均已通过，**U2、U5 均已验收，U6 为下一项工作**。`112bc79` 收口了 snapshot listener
> 的 starter 装配时序。生产目标库仍须先完成迁移指南中的 preflight/drain-or-backfill，再单独执行
> `V2_0_0_062`；详见 [U2 验收记录](acceptance/09-execution-plan-2.x-unified-bus/2x-u2-distributed-fanout-activation.md)。

### 范围

先执行旧实例清场和存量行 preflight，再落
`V2_0_0_062` contract：分布式快照字段收紧、唯一键改为 `(event_id,channel)`。聚合收集和显式 publish
都通过 planner 生成快照；AFTER_COMMIT 与补偿按快照派发。只激活 `@Published(DISTRIBUTED)`；
LOCAL_FIRST 保持 pre-write fail-fast。

### 影响文件

- `V2_0_0_062__*.sql` 与 MySQL contract migration IT
- `DomainEventBatchProcessor`、committed-event publisher/listener、补偿与 claim 路径
- `PublishedEventContractValidator` / starter capability gate
- Redis/Kafka 端到端 IT 与存量 backfill/reconcile 工具或脚本

### 验收

- 所有旧 writer 下线后再次按 `event_kind` 回填 `channel`，preflight 首先断言 `channel IS NULL` 计数为 0。
- preflight 随后断言非终态 DISTRIBUTED 行 `topic/transport_target` 缺失计数为 0。
- `@Published(DISTRIBUTED)` 从事务内写行到 sibling consumer receipt 端到端通过。
- LOCAL 默认行为等价；LOCAL_FIRST 在任何写行前失败。
- `(event_id,channel)` 并发插入/claim 正确；激活后明确 roll-forward only。

### 依赖

U3、U4 均验收；部署前必须停止 2.2 旧实例并完成 drain-or-backfill。

### 参考

- ADR-0008 §2.4 / §2.5
- 迁移指南 §3 / §4

---

## U5 · Integration 家族与双总线退役、兼容窗口收口（2～3 天）

### 范围

删除 api/core `IntegrationEvent`、`IntegrationEventData` 全族、Integration 专属
handler/consumer/invoker/type/topic/position 契约、双总线 `domain()/integration()`、旧 committed events 与
所有 legacy codec/fallback。业务与测试 fixture 统一迁 `DomainEvent + @Published`。移除只服务旧路径的
Maven 边和自动配置，不提供 Integration shim。

本批次同时完成 U5/U6 兼容窗口收口：生产发布统一使用 `DurableEventPublisher`；`EventBus` 只保留
短期源码兼容面，并在接口、`EventBusConfig.eventBus()` bean、`EventPublisherListener` 两个旧构造器上
标记 `@Deprecated(forRemoval = true)`。中性发送 SPI 从
`com.orion.event.bus.EventBusImplementation` 迁移为
`com.orion.event.transport.EventTransport`，目标异常同包迁移；测试 fake 改为
`FakeDurableEventPublisher`，按 `EventData` 批次记录。

### 影响文件

- `orion-api` / `orion-core` / `orion-event-core`
- `orion-spring` / starter-core / starter-JPA
- Redis/Kafka/InMemory adapter
- outbox-JPA、projection 参考实现、test-support、integration-test、example
- 源码/字节码 retirement guard 与 2.3 迁移文档

### 验收

- 生产与测试源码、构建产物中 Integration 删除 manifest 全部不存在。
- 生产发布只有 `DurableEventPublisher` 入口；`EventBus` 不再被活跃生产/测试代码注入或调用，仅保留四处短期兼容声明。
- `EventTransport` 只暴露 `transportTarget()` 与 `send(OutboxDelivery)`；旧 `EventBusImplementation` 和旧异常 FQN 不存在。
- 所有对外 fixture 使用 `@Published`，LOCAL fixture 不需要 broker。
- 全 Reactor 编译与聚焦 fidelity/receipt/transaction 测试通过；U5/U6 窗口关闭后再验收生产源码零 `@Deprecated`。

### 依赖

U2。

### 参考

- ADR-0008 §2.1 / §2.2 / §2.6
- ADR-0007 的 SR 式直接退役方法

---

## U6-S1 · DomainEvent 模型收敛（独立切片）

### 范围

取消运行时事件模型中泛化的 `Event` / `DomainEventData` 历史层：`DomainEvent` 成为唯一
事件契约，`EventData<T extends DomainEvent>` 承载 payload、事件元数据和 `arId`。Projection
SPI 的泛型上界、JPA/Outbox/receipt/投影适配器与测试夹具同步迁移；聚合批次类型改名为
`DomainEventBatch`，避免与后续单事件 `DomainEventEnvelope` 混淆。

`EventData` 在本切片仍是过渡名称；不启用 `LOCAL_FIRST`，不启用 `origin_consumer_id`，不实现
共享 receipt，也不删除 U5 仍登记的 EventBus 兼容声明。

### 验收

- `Event` 与 `DomainEventData` API 类型不可加载；`DomainEvent` 直接声明 `getId()` / `getRaisedAt()`。
- `EventData` 的类型上界为 `DomainEvent`，并抽象声明 `getArId()`；快照保留冻结 arId，接收信封
  以冻结 `partitionKey` 作为 arId。
- Projection SPI 只接受 `DomainEvent`；JPA 仅保留带 `fromRecord` 解码能力的
  `GenericDomainEventData` 实现。
- 全 Reactor 与 U5 退役守卫通过，未修改数据库 schema/Flyway，`LOCAL_FIRST` 仍由既有 gate 拒绝。

### 依赖

U5 已验收。

### 参考

- [`2x-u6-domain-event-model-convergence.md`](./acceptance/09-execution-plan-2.x-unified-bus/2x-u6-domain-event-model-convergence.md)
- ADR-0008 §2.7

## U6-S1b · Outbox 契约收敛（独立切片）

### 范围

删除 `orion-outbox-core` 中重复的 `com.orion.outbox.core.port.OutboxEventEntity` /
`OutboxEventFactory` 和零实现、零调用的 `OutboxRepository`，统一使用
`com.orion.core.outbox` canonical 契约。更新退役守卫和 Outbox snapshot fixture，保留状态机、JPA 映射、
投递路径与 `OutboxFindNextRetry` 全部行为。

本切片不改名或迁移 `OutboxFindNextRetry`，不修改数据库 schema/Flyway，不删除其他 active
`com.orion.outbox.core.port` 端口，不触碰 LOCAL_FIRST 或 EventBus 兼容面。

### 验收

- 三个 port 侧源文件、runtime FQN 和活动源码引用均不存在；canonical entity/factory 仍是唯一契约。
- `OutboxSnapshotContractTest`、Outbox/JPA 回归、退役守卫和现有 lock/application/outbox 守卫通过。
- `OutboxFindNextRetry` 源文件、JPA 实现、自动配置 bean 与补偿器调用方未被修改或迁移。
- 项目 JDK 21 下全 Reactor `mvn -q clean install` 通过；本切片不改变数据库 schema/Flyway。

### 依赖

U6-S1、U5 已验收。

### 参考

- [`2x-u6-outbox-contract-convergence.md`](./acceptance/09-execution-plan-2.x-unified-bus/2x-u6-outbox-contract-convergence.md)
- [`2026-08-05-u6-outbox-contract-convergence-design.md`](../../docs/superpowers/specs/2026-08-05-u6-outbox-contract-convergence-design.md)

## U6-S2 · DomainEventEnvelope 契约收敛（独立切片）

### 范围

将 U6-S1 留下的过渡 `EventData<T extends DomainEvent>` 正式收敛为
`DomainEventEnvelope<T extends DomainEvent>`，删除 `orion-api` 中旧契约并把全 Reactor 的
发送、消费、事件溯源、Outbox、receipt、Projection 与测试夹具统一迁移到新名称。保留
`DomainEventDataSnapshot`、`GenericDomainEventData`、`ReceivedEventEnvelope` 的公开类名和运行时语义；
`PublishedEventEnvelope` 继续作为不含 `arId` 的独立 wire record，不强行实现该运行时 envelope。

本切片不修改数据库 schema/Flyway、Outbox 状态机、`OutboxFindNextRetry`、broker wire 字段、
`LOCAL_FIRST`/receipt 激活或 U5 EventBus 兼容窗口行为。

### 影响文件

- `orion-api`：以 `DomainEventEnvelope` 替换并删除旧 `EventData` API
- `orion-core` / `orion-event-core`：事件存储、派发、planner、快照与 receipt 公共签名
- `orion-jpa` / `orion-outbox-core` / `orion-outbox-jpa`：持久化 wrapper、mapper、reader/writer 与批处理
- `orion-spring` / in-memory EventBus / starter 与 Redis、Kafka 相关测试：调用边界和测试 fixture
- `orion-integration-test`、U6-S2 设计/计划、架构摘要、验收记录与索引

### 验收

- `DomainEventEnvelope<T extends DomainEvent>` 是唯一活动的 `orion-api` 事件数据契约，声明
  `getEventId()`、`getPayload()`、`getTimestamp()`、抽象 `getArId()`。
- `EventData.java` 源文件和 `com.orion.api.event.data.EventData` 运行时类型均不存在；活动 Java
  源码不再引用旧 API FQN，历史退役清单中的旧 FQN 字符串保留为守卫素材。
- 全 Reactor 的生产代码、测试、JPA/Outbox/Spring/EventBus 适配器完成类型迁移；快照 `arId` 与接收
  `partitionKey` 冻结语义不变，既有 wrapper 类名不变。
- U5/U6 架构守卫、聚焦回归和项目 JDK 21 下全量 `mvn -q clean install` 通过；不引入 schema、
  retry finder、LOCAL_FIRST 或 receipt 行为变化。

### 依赖

U6-S1、U6-S1b、U5 已验收。

### 参考

- [`2x-u6-domain-event-envelope-convergence.md`](./acceptance/09-execution-plan-2.x-unified-bus/2x-u6-domain-event-envelope-convergence.md)
- [`2026-08-06-u6-domain-event-envelope-convergence-design.md`](../../docs/superpowers/specs/2026-08-06-u6-domain-event-envelope-convergence-design.md)
- [`2026-08-06-u6-domain-event-envelope-convergence.md`](../../docs/superpowers/plans/2026-08-06-u6-domain-event-envelope-convergence.md)

## U6-S3 · LOCAL/broker 共享 receipt 执行内核（2～3 天）

### 范围

抽取 LOCAL 与 broker 共用的 receipt-aware 执行内核，以精确 `(consumerId,eventId)` 执行
`exists → saveAndFlush → dispatch`。broker 腿保留 payload handler 后执行 broker-only envelope handler；
LOCAL_FIRST 本地腿把完整 EventExchange/filter 链包进 receipt 事务，普通 LOCAL 行为不变。

每条派发使用独立 `REQUIRES_NEW` receipt/handler 事务：失败时 receipt 与同库业务副作用一起回滚，外层
Outbox 状态机仍可把该通道标为 FAILED 并继续另一通道。S3 保持启动与动态 publish 两个 LOCAL_FIRST gate
关闭，不启用 origin 写入，不删除兼容 API。

### 影响文件

- `orion-event-core`：receipt-aware executor 端口、共享 `EventHandlerRegistry` 边界
- `orion-spring`：事务执行器、`ReceivedEventHandlerInvoker`
- `orion-spring-boot-starter-core`：固定 class-based Spring AOP 代理，保持具体类装配与方法级事务拦截兼容
- `orion-outbox-core` / `orion-outbox-jpa`：LOCAL 快照派发与装配
- `orion-integration-test`：MySQL receipt 回滚、并发仲裁与 closed-gate IT

### 验收

- 公共算法在 handler 前完成唯一键仲裁；已有 receipt 时不进入任何 handler。
- broker payload/envelope handler 顺序不变；LOCAL_FIRST 本地腿仍经过完整 filter 链。
- handler 失败回滚 receipt 与同库副作用，LOCAL Outbox 行可独立进入 FAILED；并发败者不执行 handler。
- 普通 LOCAL、DISTRIBUTED、补偿与 AFTER_COMMIT 既有语义不变。
- 启动扫描和动态 publish 仍在任何 Outbox 写入前拒绝 LOCAL_FIRST。

### 依赖

U6-S2 review Gate 0 已由 `9adb4fe` 固化；U6-S2 行为验收通过且历史 TDD 门禁未满足并已如实登记；
U4、U5、U6-S1/S1b 已验收。

### 参考

- [`2026-08-12-u6-local-first-safe-activation-design.md`](../../docs/superpowers/specs/2026-08-12-u6-local-first-safe-activation-design.md)
- [`2026-08-12-u6-local-first-safe-activation.md`](../../docs/superpowers/plans/2026-08-12-u6-local-first-safe-activation.md)
- [`2026-08-18-u6-repository-constructor-transaction-safety-design.md`](../../docs/superpowers/specs/2026-08-18-u6-repository-constructor-transaction-safety-design.md)
- [`2026-08-19-u6-milestone-reacceptance-closure-ledger.md`](../../docs/superpowers/validation/2026-08-19-u6-milestone-reacceptance-closure-ledger.md)
- ADR-0008 §2.7 / U4 receipt 设计 §7～§10

## U6-S4a · LOCAL_FIRST 安全能力与正式开闸（2～3 天）

### 范围

由 starter-JPA 根据唯一 broker、receipt repository、receipt executor、有效 consumerId 和共享 handler registry
组装默认 fail-closed 的 `LocalFirstDeliveryCapability`。启动 validator 与动态 publisher 共用该能力；前置全部
满足后才允许 planner 生成 LOCAL/DISTRIBUTED 两行，并把同一精确 consumerId 冻结到两行
`origin_consumer_id`。

`ReceivedEventHandler` 继续是 broker-only 平面；绑定 LOCAL_FIRST 时在注册点确定性失败。origin 只用于诊断
和识别 receipt-aware 本地快照，任何重复判断仍只查询持久化 receipt。

### 影响文件

- `orion-event-core`：LOCAL_FIRST capability、planner 与快照 identity
- `orion-spring`：动态 publish gate、broker-only 注册限制
- starter-core / starter-JPA：启动 gate、能力与 consumerId 装配
- JPA/Redis/Kafka mapper 与 fidelity 测试
- `orion-integration-test`：启动矩阵、双通道顺序/失败/异 consumerId 真容器 IT

### 验收

- LOCAL_FIRST 在调用方事务中原子写入 LOCAL+DISTRIBUTED 两行，rollback 两行全撤销。
- 本地先到、broker 先到均只执行同 consumer payload handler 一次；不同 consumerId 各处理一次。
- 本地终态失败无 receipt 时远端仍处理；两行状态独立，无跨通道父子/等待屏障。
- origin 从数据库到 Redis/Kafka wire 保真；仅有相同 origin、没有 receipt 时不得跳过。
- 缺 broker/repository/executor/有效 consumerId/共享注册面，或存在 LOCAL_FIRST broker-only binding 时启动失败；
  动态未扫描事件也在 SQL 前失败。
- LOCAL-only 无 broker 应用与 DISTRIBUTED 异步投影不受影响。

### 依赖

U6-S3 行为验收通过，历史 TDD 门禁未满足并已如实登记；2026-08-17 经用户明确批准，以该行为验收
作为 U6-S4a 的技术前置。目标数据库部署 LOCAL_FIRST 前仍须按迁移指南完成 U2/V062。

### 参考

- [`2026-08-12-u6-local-first-safe-activation-design.md`](../../docs/superpowers/specs/2026-08-12-u6-local-first-safe-activation-design.md)
- [`2026-08-12-u6-local-first-safe-activation.md`](../../docs/superpowers/plans/2026-08-12-u6-local-first-safe-activation.md)
- ADR-0008 §2.7 / kickoff 设计 §5.5

## U6-S4b · EventBus 兼容窗口终结（1 天）

> 状态：**✅ 已验收（2026-08-18）** · 代码 commit：`695dd0e`
> 验收：[2x-u6-s4b-eventbus-retirement.md](./acceptance/09-execution-plan-2.x-unified-bus/2x-u6-s4b-eventbus-retirement.md)

### 范围

U5/U6 兼容窗口关闭时，删除 `EventBus` 接口、`EventBusConfig.eventBus()` bean 和
`EventPublisherListener` 两个旧构造器，并移除本批次新增的四处 `@Deprecated(forRemoval = true)` 标记；
终态发布端口只保留 `DurableEventPublisher`。本切片不再修改 LOCAL_FIRST 行为，不改 adapter 模块/类名。

### 影响文件

- `orion-event-core`：删除旧 `EventBus` FQN
- starter-core / `orion-spring`：删除兼容 bean 与构造器
- `orion-integration-test`：EventBus 退役守卫与零 Deprecated manifest
- ADR-0008、03-abstractions、2.3 migration guide：将唯一生产发布端口统一表述为 `DurableEventPublisher`
- 受影响的构造/装配测试与 acceptance 索引

### 验收

- 旧 EventBus 源文件、运行时 FQN、生产 import 和三个兼容载体全部不存在。
- 生产源码 `@Deprecated` 清单为空；U4/U5/U6 退役守卫通过。
- `DurableEventPublisher`、`EventDispatcher`、`InMemoryEventBus` 与 Redis/Kafka 适配器行为不变。
- 全 Reactor 在项目 JDK 21 下通过。

### 依赖

U6-S4a 已验收。

### 参考

- ADR-0008 §2.7 / §2.8
- ADR-0008 §2.3、03-abstractions §4、2.3 migration guide（终态入口术语回写）
- [U5 EventBus 兼容窗口设计](../../docs/superpowers/specs/2026-08-03-u5-eventbus-retirement-design.md)
- [`2026-08-12-u6-local-first-safe-activation-design.md`](../../docs/superpowers/specs/2026-08-12-u6-local-first-safe-activation-design.md)

---

## U7 · 终态守卫、Fidelity 与性能门（2～3 天）

> 状态：**✅ 已验收（2026-08-21）** · 代码终态 `b51ca44` · 全 Reactor `632 / 0 / 0 / 0` ·
> [验收记录](./acceptance/09-execution-plan-2.x-unified-bus/2x-u7-terminal-fidelity-performance.md)

### 范围

冻结 2.3 公共 API/删除 manifest；重跑 Redis/Kafka 双 adapter fidelity、Outbox/receipt 并发、事务和启动
capability 组合；建立性能基线并处理双重 JSON 解析等已知热点；完成文档与示例最终对账。

U4 暂留的 Redis/Kafka canonical 根字段解析与校验重复在此收口：U5 删除 legacy decoder 后，抽取两个
adapter 共同依赖的 Gson receive-codec 薄模块，统一 canonical root 解析、公共字段校验与 codec 调用；
`orion-event-core` 继续保持零 Gson，adapter 只保留 broker topic/key 校验和位点派生。

### 影响文件

- `orion-integration-test` 的 ArchUnit/源码/字节码守卫
- Redis/Kafka Testcontainers fidelity 与并发套件
- benchmark / 性能报告
- 共享 Gson receive-codec 模块与 Redis/Kafka canonical parser parity 守卫
- acceptance、架构、迁移、配置与示例文档

### 验收

- Integration 删除 manifest、旧双总线 FQN、converter/fallback、生产 `@Deprecated` 均为零。
- Redis/Kafka 对 topic/type/schema/partition/upgrade/receipt 的等价测试全部通过。
- LOCAL、DISTRIBUTED、LOCAL_FIRST、无 broker、无事务、target mismatch 的矩阵齐全。
- 完整 Reactor 基线稳定，性能无不可接受回退；若未达标，U7 内消除双重 JSON 解析。
- Redis/Kafka 不再各自维护 canonical root 字段提取/校验 helper；共享 parser 的成功、畸形字段与升级矩阵一致。
- 2.3 升级指南可由 2.2 用户逐项执行，无未归属遗留。

验收结果：两个旧 adapter codec 已无 shim 退役；共享 `orion-event-codec-gson` 统一 canonical
`parse/decode` 与内置 tree decode，Redis/Kafka 仅保留 broker 校验/位点职责。真实 Redis/MySQL gate
`45 / 0 / 0 / 0`、真实 Kafka gate `12 / 0 / 0 / 0`、最终 Reactor `632 / 0 / 0 / 0`；性能矩阵除
Redis 1 KiB upgrade-on-read 为 `+8.04%` 外均持平或提升，latest 路径提升 `45.89%～68.29%`。
独立 Standards/Spec 复审无开放 P0～P2，U7-R1/R2/R3 全部 CLOSED。

### 依赖

U6。

### 参考

- ADR-0008 §7
- `acceptance/README.md` 遗留 #10～#12

---

## 1. 部署序

单环境升级必须按以下顺序：

1. 部署 U1 expand 版本，仍运行 2.2 行为；
2. 完成 U3/U4 能力版本验证，路由保持关闭；
3. 停止所有 2.2/旧写入实例；
4. 再次按 `event_kind` 回填混跑期新增的 NULL channel，并确认 `channel IS NULL` 计数为 0；
5. drain 非终态分布式行，或用一次性工具补齐其不可变快照；preflight 确认缺失快照计数为 0；
6. 执行 U2 contract migration 并部署 DISTRIBUTED 激活版本；
7. U5 删除旧 API 后完成调用方迁移；
8. U6 验收 receipt/注册面前置后才允许 LOCAL_FIRST；
9. U7 冻结终态。

步骤 6 之后不支持数据库降级回旧唯一键；故障处理采用关闭新 delivery 声明、park/补偿和前向修复。
