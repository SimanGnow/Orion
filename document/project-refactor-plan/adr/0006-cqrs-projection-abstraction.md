# ADR-0006 · CQRS 投影抽象（Projection / ProjectionStore，双通道参考实现）

> 状态：**已接受（Accepted）** · 起草日期：2026-07-16 · 阶段：2.1 主线之一（与 K 系列平行）
> 前置 ADR：[ADR-0002](./0002-unified-event-bus-design.md)（起草时 Proposed，现由 ADR-0008 替代；§4/§5 为历史输入）· [ADR-0004](./0004-event-type-hierarchy-merge.md)（受控类型合并，只合 api 不合 core）· [ADR-0005](./0005-kafka-event-bus-adapter.md)（Kafka adapter，additive 技术验证）
> 驱动任务：[`../09-execution-plan-2.1-cqrs.md`](../09-execution-plan-2.1-cqrs.md) §3 C0~C6b（+ C6c backlog）
> 驱动文档：[`../08-future-evolution.md`](../08-future-evolution.md) §2.1(8)（`CQRS 投影`：抽象 `Projection` + `ProjectionStore`，与 `orion-query-*` 配套）· [`../10-event-model-comparison.md`](../10-event-model-comparison.md) §3.1（Wow `ProjectionHandler` 订阅同一总线）
> 相关：[`../01-references.md`](../01-references.md) §29（「Orion 当前不是强 ES」）· [`../02-architecture.md`](../02-architecture.md) §1.1（2.1+ 预留模块）· [`../03-abstractions.md`](../03-abstractions.md)

> **2026-07-31 后续裁决**：[ADR-0008](./0008-unified-event-model-and-bus.md) 接受 2.3 单总线。
> Projection / ProjectionStore / checkpoint SPI 和同资源事务要求不变；变化仅在绑定层：U4/U6 用中性
> received envelope、统一 handler 注册面和共享 receipt 替代本地/Integration 双 invoker。
>
> **2026-08-01 U4 覆盖裁决**：**ADR-0008/U4 supersedes §2.6** 中“`LOCAL_FIRST` 的 Redis 腿可直接
> 驱动 C3a 异步投影”的旧表述。异步投影属于 broker-only envelope handler，不存在于本地腿；在现行
> `(consumerId,eventId)` 整组 receipt 下，本地腿先记 receipt 会使 broker 投影永久跳过。因此权威规则为：
> **LOCAL_FIRST + broker-only ReceivedEventHandler => U6 startup fail-fast**。支持该组合须另立 ADR 设计
> per-binding receipt identity；`DISTRIBUTED` 异步投影与共享 `DomainEventHandler` 不受影响。

本 ADR 是 C0 非编码任务，目的：把 2.1 主线之一「CQRS 投影抽象」的 **additive 技术验证定位、SPI 面（`Projection` / `ProjectionStore` / `ProjectionCheckpoint`）、双通道参考实现边界、不做 rebuild 的硬约束、幂等/进度职责分层、单总线前向兼容红线** 写死，作为 C1~C6b 编码任务的范围基线（C6c Redis Fidelity 为 C6b 后 backlog）。一旦接受，后续任务不得在未另起 ADR 的情况下扩大到「引入 event store」「破坏性总线合并」「读侧另造查询抽象」——这三项分别归未来 ES 立项、[ADR-0002](./0002-unified-event-bus-design.md) §4 阶段三/四、以及既有 `Query`/`QueryHandler` 面。

---

## 1. 背景（Context）

### 1.1 立项驱动与定位校准

[`08-future-evolution.md`](../08-future-evolution.md) §2.1 列出 8 项 2.1 演进候选，其中 Saga（§2.1.7）与 **CQRS 投影（§2.1.8）** 两项无「前置条件」。2.1 主线 A（Kafka adapter，K0~K6）由 [ADR-0005](./0005-kafka-event-bus-adapter.md) 承接，正在 K6 收口；本 ADR 承接 §2.1(8)「抽象 `Projection` + `ProjectionStore`，与 `orion-query-*` 配套」，作为**与 K 系列平行的另一条 2.1 additive 主线**。

**定位校准（对齐 ADR-0005 §2.2 口径）**：当前无业务使用框架（ADR-0005 §2.2「技术验证 ≠ 真实多 broker 需求」同款事实）。本 ADR 的真实驱动**同样是技术验证**——验证「既有事件基础设施（进程内领域事件派发 + 跨进程集成消费幂等）能否支撑一套通道无关的读模型投影抽象」，而非某个具体业务的读写分离诉求。因此设计以**通用抽象优先**，不编造伪业务场景倒推 SPI。

### 1.2 现状实证（2026-07-16 复核）

CQRS 的**命令/查询分离左半边今日已存在**，右半边（投影）仅有雏形：

| 关注点 | 现状代码 | 成熟度 |
| --- | --- | --- |
| 命令/查询标记 | `orion-api`：`Request` / `Command<R>` / `Query<R>`（`com.orion.api.command`） | ✅ 稳定 |
| 处理器标记 | `orion-api`：`@CommandHandler` / `@QueryHandler` | ✅ 稳定 |
| 分发 | `orion-core`：`Mediator`（MediatR 风格，同步）按 `CommandExchange` / `QueryExchange` 走 Filter 链 | ✅ 稳定 |
| **投影雏形** | `orion-core`：`@ProjectionProcess`（meta `@Component`）+ `orion-spring`：`DomainProjectionRegistrar` 扫描 `on(DomainEvent)` 方法注册为**进程内同步**领域事件处理器 | ⚠️ 雏形——无 SPI 抽象、无 checkpoint、无重建、无跨进程形态 |
| 读侧查询工具 | `orion-query-jpa`：`QuerydslWrapper`（QueryDSL 封装，`ReadDb` 已废弃）· `orion-query-mongo`：`MongoQueryExecutor` / `MongoProjection`（字段裁剪） | ✅ 可复用 |
| 跨进程消费 | `orion-spring`：`IntegrationEventHandlerInvoker`（Bean 由 `starter-jpa` 在 `ReceivedEventRepository` 存在时装配）；`(consumer_id, event_id)` 唯一约束幂等（P2-7） | ✅ 可复用 |

**两个类型敏感站点已因 ADR-0004 类型合并加了守卫**，直接约束投影订阅缝的形态：

1. `EventHandlerInvoker.registerHandler`（`orion-event-core`）在**注册期 fail-fast** 拒绝 `DomainEventHandler<集成事件子类型>`（resolved 事件类型 IS-A `api.IntegrationEvent` 即抛 `IllegalStateException`，ADR-0004 §2.6 站点 #6）。
2. `DomainProjectionRegistrar`（`orion-spring`）在 `isAssignableFrom(DomainEvent)` 判定后加 `&& !IntegrationEvent.class.isAssignableFrom(paramType)`，**优先排除集成事件**（ADR-0004 §2.4 站点 #1）。

**推论**：今日双通道**必然绑不同 invoker**——进程内领域投影只能走 `EventHandlerInvoker`（且拒绝集成事件），跨进程集成投影只能走 `IntegrationEventConsumer`。这不是缺陷，是 P3-3 单总线前的既定语义。本 ADR 的中性订阅缝设计必须接受这一现实（§2.3）。

### 1.3 硬约束：无 event store，无真相源可回放

Orion 无 event store；outbox 是 AFTER_COMMIT「发布即走」+ **仅失败补偿**（`orion-outbox-core`），已发布成功的事件无留存、无重放接口。这条约束直接锁死投影的「全量 rebuild-from-scratch」能力——**没有真相源可回放**（§2.5 裁决）。此约束与 [`01-references.md`](../01-references.md) §29「Wow 是完整 CQRS+ES 框架，Orion 当前不是强 ES」一致，本 ADR 不透支该定位。

---

## 2. 裁决（Decision）

### 2.1 裁决一 · additive 技术验证定位（零破坏红线）

| 红线 | 说明 |
| --- | --- |
| **0 DB 破坏迁移** | 新增 `projection_checkpoint` 表为 additive（新表，非改现有表），零现有 schema 变更、零 Flyway 破坏。同步通道读模型表由使用方业务定义，框架不预置。 |
| **0 SPI 破坏** | 不改 `orion-api` / `orion-event-core` 既有 SPI；新增 `Projection` / `ProjectionStore` / `ProjectionCheckpoint` / `ProjectionCheckpointStore` 为**新增** SPI，不动既有事件/命令/查询契约。 |
| **0 既有行为变更** | `Mediator` 命令/查询链、双总线、AFTER_COMMIT 边界、`IntegrationEventHandlerInvoker` 幂等不动。`@ProjectionProcess` 现有 `on(Event)` 语义**向后兼容**（§2.4）。 |
| **opt-in** | 投影能力经独立 starter 或按需装配 opt-in，2.0-GA / 现有应用形态不受影响。 |

### 2.2 裁决二 · SPI 面（四个新增抽象）

投影抽象落 `orion-projection-core`，仅依赖 `orion-api` + `orion-event-core`（对齐 `orion-outbox-core` 的 core 层依赖口径）。四个抽象（C3a 回写后，原 CheckpointedProjectionStore 被 ProjectionCheckpointStore 取代）：

| 抽象 | 职责 | 关键约束 |
| --- | --- | --- |
| **`Projection`** | 声明「某类事件 → 读模型变更」的处理单元 | 通道无关；不感知事件来自进程内派发还是 broker 消费 |
| **`ProjectionStore`** | 读模型写入的持久化端口（家族标记） | 同事务写（{@code TransactionalProjectionStore}，C2）；异步写经 {@code projection.on()} 自持 store（C3a），不再经 ProjectionStore 承载 checkpoint |
| **`ProjectionCheckpoint`** | 异步投影的进度位点（position-based resume，**分片维度** `(projection_name, shard)`，§2.7 回写） | **正交于**消费去重（§2.7）；同步强一致通道不使用 |
| **`ProjectionCheckpointStore`** | 异步投影 checkpoint-only 仓储端口（C3a 回写新增） | 仅 `checkpoint(ProjectionCheckpoint)`；单调推进守卫；取代 `CheckpointedProjectionStore`（@Deprecated，C1 兼容） |

> **2026-07-22 回写（C3a design baseline）**：`CheckpointedProjectionStore<T>` @Deprecated（被 `ProjectionCheckpointStore` 取代，C1 兼容不删）。C3a 异步通道用 `projection.on()` + `checkpointStore.checkpoint()`（invoker `@Transactional`）。详见上表 `ProjectionCheckpointStore` 行。
>
> **2026-07-25 回写（C3b · 事务边界限定）**：上述「同事务闭合」**仅限同一 JPA 资源路径**——`received_event` + JPA 读模型 + `projection_checkpoint` 在 invoker `@Transactional` 内三写原子（C3a 强一致）。**Mongo（或其它异构读存储）路径**（§2.11 / C3b）：`Projection#on` 的异构写**不**参与该 JPA 事务；checkpoint 失败时 JPA 侧回滚、Mongo 文档可能残留，须幂等 upsert + 重投收敛（最终一致）。不得无条件宣称「received_event + 异构读模型 + checkpoint 三写同事务」。

**SPI 红线（单总线前向兼容，见 §2.8）**：`Projection` / `ProjectionStore` / `ProjectionCheckpoint` / `ProjectionCheckpointStore` **不得引用** `DomainEventBus` / `IntegrationEventBus` 这两个会被 [ADR-0002](./0002-unified-event-bus-design.md) P3-3 删除的类型，也不得引用 `EventHandlerInvoker` / `IntegrationEventHandlerInvoker` 具体类。订阅缝锚到「事件类型 → 投影处理」的中性入口，投递差异由 delivery 语义（§2.6）表达。

### 2.3 裁决三 · 双通道各一个参考实现

抽象跨 **delivery 轴两端**（进程内 / 跨进程），每端一个参考实现验证抽象可落地：

| 通道 | 参考实现 | 复用点 | 落点 |
| --- | --- | --- | --- |
| **同步（进程内）** | `@ProjectionProcess` **重构为 `Projection` SPI 的一个适配器** | 现有 `DomainProjectionRegistrar` → 中性订阅缝；JPA 同库读模型表 | `orion-projection-core` 适配层 + `orion-projection-jpa` |
| **异步（跨进程）** | 接入既有 integration 消费链 | 注入 `IntegrationEventConsumer`（`IntegrationEventHandlerInvoker` 承载幂等，P2-7）；异构读存储（JPA 异库 / Mongo） | `orion-projection-core` 消费适配 + `orion-projection-jpa` / 复用 `orion-query-mongo` |

**同步适配器不硬绑 `EventHandlerInvoker`**（§1.2 推论 + §2.8 红线）：适配器绑中性订阅缝，由绑定层在今日双总线下路由到 `EventHandlerInvoker`；单总线（P3-3）订阅归一后只换绑定层，`Projection` 实现与两个参考实现不动。

### 2.4 裁决四 · `@ProjectionProcess` 重构为适配器（向后兼容）

`@ProjectionProcess` + `DomainProjectionRegistrar` 现有能力（扫描 `on(DomainEvent)` 方法 → 注册为进程内同步投影）**降级为新 `Projection` SPI 的一个适配器**：

- **向后兼容红线**：现有 `on(Event)` 写法**零改动继续可用**（沿袭 [ADR-0004](./0004-event-type-hierarchy-merge.md) / P1-2 式兼容期手法——旧写法经适配器映射到新 SPI，不破坏使用方）。
- **不直接废弃**：仓库惯例是「先兼容后收口」（P1-9 式分阶段下线），本期只做「旧写法 → 新 SPI 适配器」的重构，**不删 `@ProjectionProcess`**。是否在未来大版本收口留待另议。
- 集成事件排除语义（`DomainProjectionRegistrar` 站点 #1）在适配器内**保持不变**——进程内领域投影仅注册领域事件，集成事件走异步通道。

### 2.5 裁决五 · 不做 rebuild-from-scratch（硬约束）

本期投影**不提供全量重建能力**。理由 = §1.3 硬约束：Orion 无 event store，已发布事件无回放真相源。

- **抽象面不预留 `rebuild(from)` 接口**——预留一个当前无法实现的接口是伪抽象，违背「通用抽象优先但不透支未建能力」。
- 全量 rebuild 归**未来 ES 立项**（需先引入 event store，与「Orion 非强 ES」定位冲突，超出技术验证范围）。
- **受限重建（broker 回放）亦不做**：Kafka offset reset / Redis Stream 回放只能覆盖 broker 保留期内事件、非全量，且强耦合具体 broker retention，本期不纳入抽象。
- 本期能力边界 = **向前消费不丢不重**（§2.7 幂等 + 位点）+ 断点续传（checkpoint），**不含**从零重放历史。ADR 明确记录此边界，防未来读者误期。

### 2.6 裁决六 · 一致性 = 两条正交轴（Delivery × ProjectionDispatchPhase），不定义 ProjectionConsistency

投影一致性**不由单一 enum 决定**，而是两条**正交轴**共同形成（2026-07-19 C2 design baseline 回写）：

- **轴一 · Delivery**（`com.orion.api.event.Delivery`，[ADR-0002](./0002-unified-event-bus-design.md) §2.3）——决定**投递到哪里**：`LOCAL`=`[local]` / `LOCAL_FIRST`=`[local, redis]` / `DISTRIBUTED`=`[redis]`。与投影事务时机**正交**。
- **轴二 · ProjectionDispatchPhase**（C2 新增，`com.orion.projection.ProjectionDispatchPhase`）——决定**本地投影何时执行**：`IN_TRANSACTION`（命令事务内、提交前）/ `AFTER_COMMIT`（提交后）。仅本地腿适用。

| Delivery / 本地腿 | 投影绑定（ProjectionDispatchPhase） | 语义 |
| --- | --- | --- |
| `LOCAL` | `IN_TRANSACTION` | 同事务强一致（投影写与写模型同事务，命令提交即读模型可见；投影失败回滚写模型） |
| `LOCAL` | `AFTER_COMMIT` | 本地最终一致（写模型提交后派发；投影失败不影响写模型，读模型有瞬时滞后） |
| `DISTRIBUTED` | broker consumer（C3a） | 跨进程最终一致；**不触发本地事务投影**（C2 gate 3） |
| `LOCAL_FIRST` | 本地腿按绑定执行；broker-only 异步投影禁止绑定 | 双投递；`LOCAL_FIRST` **仍有 local 腿**（按 `IN_TRANSACTION`/`AFTER_COMMIT` 绑定执行一次），但**不决定**投影事务时机；U6 对 broker-only `ReceivedEventHandler` 启动 fail-fast，见页首 U4 覆盖裁决 |

> **`local.durable` 不是 per-projection opt-in**（2026-07-19 回写）：它是本地腿是否经 Outbox 的可靠性配置（ADR-0002 §2.3 `orion.event.local.durable`，默认 true；关掉则本地腿退化纯内存派发、无补偿）。同事务强一致由 `ProjectionDispatchPhase=IN_TRANSACTION` 表达，**不**由 `local.durable` 表达——`local.durable` 是全局可靠性谱系，非投影级开关。

> **2026-07-19 回写（C2 design baseline）**：原 §2.6 表把「AFTER_COMMIT」对到 `LOCAL_FIRST/DISTRIBUTED` 是**误用**（`LOCAL_FIRST`=`[local,redis]` 双投递，非 after-commit 语义，ADR-0002 §2.3）；同事务强一致原写 `LOCAL + local.durable` 也误（`local.durable` 非 per-projection）。修正为**两条正交轴**：Delivery（投递到哪）× ProjectionDispatchPhase（本地投影何时）。`@ProjectionProcess` 现状 = `LOCAL + AFTER_COMMIT`（零行为变更）；C2 新增 `IN_TRANSACTION` opt-in 派发缝——在 `DefaultDomainEventCollector.beforeCommit` 内 `persistAndPublish` 之后直接调专用 `InTransactionProjectionDispatcher.dispatch`（独立注册表，**非** `EventHandlerInvoker`，否则重复派发），异常原样抛 -> 命令事务回滚（写模型 + 读模型 + Outbox 一并回滚）。**不**用新 `@TransactionalEventListener(BEFORE_COMMIT)`——Spring 6.1.15 进入 beforeCommit 时同步器快照已取，新注册的 BEFORE_COMMIT listener 会错过本轮回调。

> **2026-07-16 回写（review followup #1）**：原表「同事务强一致 · 今日实现」误写为「进程内同步投影在命令事务内执行（对齐 `DomainProjectionRegistrar` 同步语义）」——经代码核实（`EventPublisherListener.java:35/45`），`DomainProjectionRegistrar` 注册的处理器由 `@TransactionalEventListener`（AFTER_COMMIT）+ `REQUIRES_NEW` 在提交后触发，「同步」（SYNC，同线程）不等于「同事务」。修正口径：**既有 `@ProjectionProcess` 投影保留 AFTER_COMMIT 语义零行为变更（C2 向后兼容红线）；同事务强一致是 C2 新增的显式 opt-in 派发缝（命令事务内调用投影），非「对齐现状」**。否则「零行为变更」与「同事务强一致」不可能同时成立。

**前向兼容意义**（§2.8）：`ProjectionDispatchPhase` 是本地投影派发时序（C2 新增），与 `Delivery` 正交；[ADR-0002](./0002-unified-event-bus-design.md) P3-3/P3-4 单总线落地后，`Delivery` 轴自动继承 §2.3/§7.4.2 元数据路由，`ProjectionDispatchPhase` 不动（投影器代码不动）。CQRS 抽象**不定义 `ProjectionConsistency` enum**——一致性由 delivery 通道 + local dispatch phase + Store 事务契约共同形成（§2.8 红线 2）。

### 2.7 裁决七 · checkpoint 与消费去重正交（职责三分层）

异步投影的进度/幂等**新增独立 `projection_checkpoint` 表**，与既有消费去重**正交共存**，三层职责严格不重叠：

| 层 | 载体 | 职责 | 归属 |
| --- | --- | --- | --- |
| **发布侧可靠性** | outbox（未来 per-channel 行，P3-3） | 事件可靠发出 | `orion-outbox-*` |
| **消费侧去重** | `received_event` 的 `(consumer_id, event_id)` 唯一约束（P2-7）；未来叠加 P3-4 双层去重 | 同一事件不被重复消费 | `IntegrationEventHandlerInvoker` |
| **投影进度** | `projection_checkpoint`（复合键 `(projection_name, shard)` + `last_processed_position`；`shard` = Kafka `topic-partition` / Redis stream key——**分片维度位点**，非全局标量） | 投影断点续传、进度可观测 | 本 ADR 新增 |

**红线**：投影**不自造第四层去重**——消费 exactly-once 复用既有 `received_event`（异步投影作为一个 `consumer_id` 接入 `IntegrationEventHandlerInvoker`）；未来 P3-4 双层去重落地后投影**接入而非旁路**。checkpoint 仅记「处理到哪」，不承担「是否重复」。

> **2026-07-16 回写（review followup #1）**：原表位点模型为 `projection_name` 单键 + 全局标量 `last_processed_position`——该模型表达不了 Kafka 多 partition / 多 stream 的恢复位点（保序仅在分片内成立（§2.10 `partitionKey`），跨分片无全序，全局标量恢复会跳过其他分片未处理事件）。修正为**分片维度复合键** `(projection_name, shard)`。**并发更新语义**：同一 shard 任一时刻仅一个消费者持有（Kafka partition assignment / Redis Stream 单消费者），无跨写者竞争；实现须加**单调推进守卫**（新位点 ≤ 已记录位点时拒绝回退写）。**位点权威边界**：消费恢复的第一权威是 broker 位点（Kafka consumer group offset / Redis PEL），checkpoint 承担投影侧进度可观测与读存储重放判据，**不替代 broker 位点**——C3a design 阶段须明确两者在「停-投-续」场景下的协作次序。

### 2.8 裁决八 · 单总线前向兼容（三红线 + 两风险）

「统一事件模型 + 单事件总线」（[ADR-0002](./0002-unified-event-bus-design.md) 路径 B，P3-3/P3-4）当前 **Proposed 且被 §5 门禁锁住、无排期**（触发信号 #1「第二个 broker」已由 ADR-0005 §2.2 裁决「Kafka adapter = 技术验证，当前不足以触发」）。CQRS 作为 2.1 additive **会先于单总线落地**。裁决 = **前向兼容而不前向依赖**：

**三条设计红线**：

1. **SPI 不引用双总线类型**：`Projection` / `ProjectionStore` / `ProjectionCheckpoint` / `ProjectionCheckpointStore` 不引用 `DomainEventBus` / `IntegrationEventBus` / `EventHandlerInvoker` / `IntegrationEventHandlerInvoker`（§2.2）。订阅缝中性，投递差异用 delivery 语义。
2. **不定义 ProjectionConsistency**：一致性由 delivery 通道、local dispatch phase（`ProjectionDispatchPhase`）和 Store 事务契约共同形成（§2.6 两正交轴），**不自造一致性 enum/开关**。
3. **复用双层去重**：投影消费接入 `received_event`（P2-7）+ 未来 P3-4 双层去重，不造第四层（§2.7）。

**两个必须诚实记录的风险**：

- **反向耦合**：红线 1/2 的锚点表述引用了路径 B 的 delivery/channel 元数据模型，而**该模型本身仍 Proposed 未定稿**。若其评审时改动，本 ADR 与 C 系列的锚点措辞须跟修。**记为已接受的前向耦合成本**——赌注是单总线终会落地（10 §7.4 是 2.x 终态愿景）；若判定单总线永不落地，此耦合为净负担，届时另议解耦。
- **投递轴不消失**：单总线消除的是**类型分裂**（`DomainEvent ∥ IntegrationEvent`）与**顶层总线接口分裂**（`domain()` / `integration()`），**不是投递轴**——`delivery=LOCAL/DISTRIBUTED/LOCAL_FIRST`（ADR-0002 §2.3）保留。故 CQRS 双通道区分在单总线后从「按类型/按总线」变为「按 delivery 元数据/按 channel」而非合一。ADR 点明此点，防未来读者误以为「单总线 = 双通道该合并」。

### 2.9 裁决九 · 读侧走既有 Query/QueryHandler（不另造）

投影写入读模型后，读侧查询**复用既有 `Query` / `QueryHandler` / `Mediator`**（配 `QuerydslWrapper` / `MongoQueryExecutor`），投影侧**只负责写读模型表**，query 面**不引新抽象**。理由：CQRS 命令/查询左半边已稳定（§1.2），读侧与投影写侧正交，另造 `ProjectionRepository` 会与既有 `QueryHandler` / `orion-query-jpa` 职责重叠。

### 2.10 裁决十 · 乱序：仅保证聚合内有序

异步投影**仅保证同一聚合（`arId`）内有序**，跨聚合不保序：

- 复用既有 `partitionKey` 口径：默认 `arId` → 回退 `event_id`（P2-6 / P3-2a / ADR-0005 §2.6）。Kafka 同分区保序、Redis Stream 单消费者天然有序。
- 投影器只保证同一聚合按序处理；跨聚合乱序由使用方自理，框架不做全局重排序（无 event store、无全局序，全局重排不可行）。
- **不做投影器版本检测**（比对事件 window 元数据丢弃乱序）——Orion 非强 ES、无统一版本字段保证，该机制成本高且前提不成立。

### 2.11 裁决十一 · 模块落点

新建 **projection 模块组**，对齐 `orion-outbox-core` / `orion-outbox`、`orion-event-core` / `orion-event-bus-*` 的 core/适配分层惯例：

| 模块 | 职责 | 依赖 |
| --- | --- | --- |
| **`orion-projection-core`**（新建） | `Projection` / `ProjectionStore` / `ProjectionCheckpoint` / `ProjectionCheckpointStore` SPI + 中性订阅缝 + 两通道装配骨架 | `orion-api` + `orion-event-core`（不依赖 `orion-core`，对齐 outbox-core 口径；若消费适配必须触 `IntegrationEventConsumer` 则依赖收敛在 event-core 端口，具体见 C1 边界守卫） |
| **`orion-projection-jpa`**（新建） | JPA `ProjectionStore` 实现 + `projection_checkpoint` 表 + 同步/异步 JPA 读模型参考实现 | `orion-projection-core` + `orion-query-jpa` |
| Mongo 读存储 | 异步通道异构读存储参考 | 复用既有 `orion-query-mongo`（不新建 `orion-projection-mongo`，本期技术验证不铺开第三模块） |

**启动器封装**（独立 `starter-projection` vs 并入 `starter-jpa`）**留到执行计划 C5 任务的 design 阶段裁决**——本 ADR 只定**自动装配分层原则**：投影自动装配须 opt-in、`@ConditionalOnMissingBean` 兜让、消费侧 `@ConditionalOnBean(IntegrationEventConsumer)`（无 starter-jpa 则异步通道不激活，镜像 ADR-0005 §2.4 消费能力边界）。

---

## 3. 与既有 ADR 的关系（回写要点）

| ADR | 关系 |
| --- | --- |
| [ADR-0002](./0002-unified-event-bus-design.md)（Proposed） | 本 ADR 前向兼容其路径 B（§2.8）。**不改 ADR-0002 状态**；在其 §2.5 消费链路旁**不新增内容**（投影作为 `IntegrationEventConsumer` 的一个消费者接入，无需 ADR-0002 改动）。若 P3-3/P3-4 落地，届时回写「投影双通道随 delivery 元数据迁移，`Projection` SPI 不动」。 |
| [ADR-0004](./0004-event-type-hierarchy-merge.md)（Accepted） | 复用其两个类型守卫（§1.2）：`EventHandlerInvoker` 注册期 fail-fast + `DomainProjectionRegistrar` 集成事件排除。同步投影适配器**继承**这两个守卫，不放松。 |
| [ADR-0005](./0005-kafka-event-bus-adapter.md)（Accepted） | 同款「技术验证 ≠ 真实需求」定位口径（§1.1）。异步投影可消费 Kafka / Redis 两 adapter 的集成事件（经 `IntegrationEventConsumer` 中性接入，不绑具体 broker）。 |

---

## 4. 与现有文档的关系（同步要点）

| 文档 | 同步点 |
| --- | --- |
| [`08-future-evolution.md`](../08-future-evolution.md) §2.1(8) | `CQRS 投影` 从「候选」标注「立项（ADR-0006 Accepted 承接，C0~C6b + C6c backlog）」。 |
| [`02-architecture.md`](../02-architecture.md) §1.1 | `orion-projection-core` / `orion-projection-jpa` 从「预留/未列」转「2.1 在建（ADR-0006 Accepted）」。 |
| [`05-roadmap.md`](../05-roadmap.md) §1 | gantt「2.1+ 演进」补 CQRS 投影主线 + 本文链接。 |
| [`../../project-refactor-plan.md`](../../project-refactor-plan.md) §1 | 导航行补 2.1 CQRS 指针（`09-execution-plan-2.1-cqrs`）。 |
| [`09-execution-plan-2.1.md`](../09-execution-plan-2.1.md) | §1 决策矩阵补注：CQRS 投影为与 Kafka adapter 平行的 2.1 additive 主线（各自独立 ADR + 执行计划，沿袭分文件惯例）。 |

---

## 5. 后续任务冻结

本 ADR 接受后，以下任务**范围基线**冻结（[`../09-execution-plan-2.1-cqrs.md`](../09-execution-plan-2.1-cqrs.md) §3）：

- **C1**（`orion-projection-core` 骨架 + SPI + 边界守卫）：四抽象定义（C3a 回写后含 ProjectionCheckpointStore） + 中性订阅缝 + 依赖边界镜像 outbox-core；SPI 不引用双总线类型（§2.2/§2.8 红线 1）。
- **C2**（同步参考实现）：`@ProjectionProcess` 重构为 `Projection` 适配器（向后兼容 `on(Event)`，§2.4，**保留 AFTER_COMMIT 语义零行为变更**）+ `orion-projection-jpa` 同库 `ProjectionStore` + 同事务强一致语义（§2.6，**经新增 opt-in 派发缝**，2026-07-16 回写）。
- **C3a**（异步参考实现·上）：接入 `IntegrationEventConsumer` + `projection_checkpoint` 表（§2.7，分片位点复合键，2026-07-16 回写）+ 断点续传 + JPA `ProjectionCheckpointStore`。
- **C3b**（异步参考实现·下）：聚合内有序（§2.10）+ Mongo 读存储路径 + 异步通道集成测试收口。
- **C4**（一致性 + 读侧打通）：一致性 = 两正交轴（Delivery × ProjectionDispatchPhase，§2.6，不定义 ProjectionConsistency）+ 读侧经 `QueryHandler` 查读模型端到端（§2.9）。
- **C5**（starter + 自动装配）：分层原则（§2.11）落地；独立 starter vs 并入 starter-jpa 由本任务 design 裁决。
- **C6a**（Fidelity design 门禁，非编码）：经批准的独立 design，冻结场景清单、5x 命令与禁止项。
- **C6b**（Fidelity IT + 5x 门禁）：同步 + **Kafka** 异步真容器端到端（checkpoint 分片续传 / 保序 / 幂等 / Mongo 异构），并入 5x；**不含** Redis Stream 异步 Fidelity。
- **C6c**（backlog）：Redis Stream 异步投影 Fidelity（C6b 之后；双 broker 隔离）。

> **2026-07-16 回写（review followup #1）**：原 C3/C6 超 1–3 天任务粒度，拆为 C3a/C3b、C6a/C6b（执行计划 §3 同步）；任务依赖统一为 C3a←C1、C4←C2+C3b（原「C3 依赖 C2」与依赖图矛盾，已修正）。

任务实施中若发现「现有架构表达不出需求」（如必须引入 event store 才能满足某场景、或 SPI 必须引用双总线类型），应先回写本 ADR 或 [ADR-0002](./0002-unified-event-bus-design.md)，**不得**绕过 ADR 层硬塞实现。

---

## 6. Refs

- 上游裁决：[ADR-0002](./0002-unified-event-bus-design.md)（路径 B / §5 门禁）· [ADR-0004](./0004-event-type-hierarchy-merge.md)（类型合并守卫）· [ADR-0005](./0005-kafka-event-bus-adapter.md)（additive 技术验证口径）
- 驱动任务：[`../09-execution-plan-2.1-cqrs.md`](../09-execution-plan-2.1-cqrs.md) §3 C0~C6b（+ C6c backlog）
- 驱动文档：[`../08-future-evolution.md`](../08-future-evolution.md) §2.1(8) · [`../10-event-model-comparison.md`](../10-event-model-comparison.md) §3.1（Wow `ProjectionHandler`）
- 定位红线：[`../01-references.md`](../01-references.md) §29（Orion 非强 ES）
- 复用点：`@ProjectionProcess` / `DomainProjectionRegistrar`（进程内投影雏形）· `IntegrationEventHandlerInvoker`（P2-7 消费幂等）· `Query`/`QueryHandler`/`Mediator`（读侧）· `QuerydslWrapper`（P1-5）/ `MongoQueryExecutor`（读存储）
- 类型守卫：`EventHandlerInvoker.registerHandler`（ADR-0004 §2.6 站点 #6 fail-fast）· `DomainProjectionRegistrar`（ADR-0004 §2.4 站点 #1 集成事件排除）

---

## 7. 2026-07-29 · 2.2 终态 API 退役增补

用户已确认不存在 `CheckpointedProjectionStore` 的外部实现或引用，故本 ADR 的 2.2 终态裁决删除该 SPI，
不保留兼容别名或转发接口。

- **替代模型**：异步投影由 `Projection#on(...)` 写入读模型，
  `ProjectionCheckpointStore#checkpoint(ProjectionCheckpoint)` 持久化位点；两项职责不再由单一 SPI 合并。
- **兼容性裁决**：本决定取代本 ADR 既有 C1「保留 `CheckpointedProjectionStore` 兼容性」的约定；此前文字保留为
  当时设计与 C3a 回写的历史记录，不再代表当前公开 API。
- **语义不变**：C3a 在同一 JPA 资源路径上仍保持 `received_event`、读模型与 checkpoint 由 invoker
  `@Transactional` 闭合的事务语义；C3b 的 Mongo 等异构读模型仍不参与该 JPA 事务，依赖幂等 upsert 与重投收敛。
