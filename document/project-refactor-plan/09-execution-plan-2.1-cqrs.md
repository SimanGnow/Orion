# 09-2.1-cqrs · 实施计划（CQRS 投影抽象立项 · 与 K 系列平行 · 触发式演进）

> 上级文档：[`../project-refactor-plan.md`](../project-refactor-plan.md) · 同级：[`09-execution-plan.md`](./09-execution-plan.md)（P0/P1）· [`09-execution-plan-p2.md`](./09-execution-plan-p2.md)（P2）· [`09-execution-plan-p3.md`](./09-execution-plan-p3.md)（P3 窗口期）· [`09-execution-plan-2.1.md`](./09-execution-plan-2.1.md)（2.1 主线 A · Kafka adapter）
> 驱动文档：[`08-future-evolution.md`](./08-future-evolution.md) §2.1(8)（`CQRS 投影`）· [`10-event-model-comparison.md`](./10-event-model-comparison.md) §3.1（Wow `ProjectionHandler`）· [`adr/0006-cqrs-projection-abstraction.md`](./adr/0006-cqrs-projection-abstraction.md) **Accepted**（承接）
>
> **状态：立项已确认（CQRS 投影抽象，additive 技术验证），C0 起执行。** 与 2.1 主线 A（Kafka adapter，K0~K6）**平行**——两者各自独立 ADR + 执行计划文件（沿袭 09-p2/p3/2.1 分文件惯例）。本文 §3 起 C0→C6b（+ backlog **C6c** Redis 异步 Fidelity）任务级展开。
>
> **落地前动作（立项已确认，由 C0 承接）**：① [`../project-refactor-plan.md`](../project-refactor-plan.md) §1 导航行补 2.1-CQRS 指针；② [`05-roadmap.md`](./05-roadmap.md) §1 gantt「2.1+ 演进」段落补本文链接；③ [`09-execution-plan-2.1.md`](./09-execution-plan-2.1.md) §1 决策矩阵补注（CQRS 投影为与 Kafka adapter 平行的 additive 主线）。三项均归 C0 影响文件（见 §3 C0）。

---

## 0. 触发条件确认

| 条件 | 状态 | 依据 |
| --- | --- | --- |
| 2.0.0-GA 已收口（5x 零 flaky 220/0/0） | ✅ | GA-4 验收（2026-07-01） |
| CQRS 投影列 08 §2.1 演进候选且**无前置条件** | ✅ | [`08-future-evolution.md`](./08-future-evolution.md) §2.1(8)（与 Saga 并列无前置） |
| 命令/查询左半边已稳定（`Command`/`Query`/`Mediator`） | ✅ | `orion-api` `com.orion.api.command` + `orion-core` `Mediator`（P1-2 起稳定） |
| 投影雏形已存在（`@ProjectionProcess`） | ✅ | `orion-core` `@ProjectionProcess` + `orion-spring` `DomainProjectionRegistrar` |
| 消费幂等已落定（P2-7） | ✅ | `IntegrationEventHandlerInvoker` + `(consumer_id,event_id)` 唯一约束 |
| 不违反 ADR-0002 §5 门禁 | ✅ | 本立项 additive、前向兼容路径 B、不启动破坏性总线合并（见 §7.1 / ADR-0006 §2.8） |

> **关键定位**：CQRS 投影抽象是**技术验证**（对齐 ADR-0005 §2.2「技术验证 ≠ 真实需求」口径）——验证既有事件基础设施能否支撑通道无关的读模型投影。**当前无业务使用框架**，通用抽象优先，不编造伪业务场景倒推 SPI。硬约束：**Orion 无 event store，本期不做 rebuild-from-scratch**（ADR-0006 §2.5）。

---

## 1. 立项定位与关键裁决（来自 ADR-0006）

十一条裁决全文见 [`adr/0006-cqrs-projection-abstraction.md`](./adr/0006-cqrs-projection-abstraction.md) §2，任务展开依赖的核心裁决摘要：

| # | 裁决 | 对任务的约束 |
| --- | --- | --- |
| 一 | additive 技术验证定位 | 零破坏迁移、零 SPI 破坏、opt-in（C1~C6b 范围红线） |
| 二 | 四个新增 SPI（C3a 回写后含 ProjectionCheckpointStore）（`Projection` / `ProjectionStore` / `ProjectionCheckpoint` / `ProjectionCheckpointStore`） | 落 `orion-projection-core`（C1） |
| 三 | 双通道各一个参考实现 | 同步（重构 `@ProjectionProcess`，C2）+ 异步（接入 `IntegrationEventConsumer`，C3a/C3b） |
| 四 | `@ProjectionProcess` 重构为适配器（向后兼容） | C2 保 `on(Event)` 零改动可用，不删注解 |
| 五 | **不做 rebuild** | 抽象面不预留 `rebuild(from)`，能力边界 = 向前不丢不重 + 断点续传（C3a） |
| 六 | 一致性 = 两正交轴（Delivery × ProjectionDispatchPhase） | 不定义 ProjectionConsistency；一致性由 delivery 通道 + local dispatch phase + Store 事务契约形成（C4） |
| 七 | checkpoint 与消费去重正交（三层职责） | 新增 `projection_checkpoint` 表（分片位点，§2.7 回写），不造第四层去重（C3a） |
| 八 | 单总线前向兼容（三红线 + 两风险） | SPI 不引用双总线类型；反向耦合 + 投递轴不消失如实记录（C1 贯穿） |
| 九 | 读侧走既有 `QueryHandler`（不另造） | C4 读侧经 `Mediator` 查读模型，不建 `ProjectionRepository` |
| 十 | 仅聚合内有序 | 复用 `partitionKey=arId→event_id`，不做版本检测重排（C3b） |
| 十一 | 新建 projection 模块组 | `orion-projection-core` + `orion-projection-jpa`；Mongo 复用 `orion-query-mongo`；starter 分层原则（C5） |

---

## 2. 参考资产与 SPI 契约面（CQRS 投影落点）

> `orion-projection-core` = **通道无关投影抽象**，package `com.orion.projection`。下表为复用/新建的契约面。

**复用既有资产（零改动）**：

| 资产 | 包 | 复用关系 |
| --- | --- | --- |
| `@ProjectionProcess` | `com.orion.core.event.annotation` | **C2 重构为 `Projection` 适配器入口**（向后兼容 `on(Event)`） |
| `DomainProjectionRegistrar` | `com.orion.spring.event.domain` | **C2 重构为中性订阅缝适配层**（保留集成事件排除守卫，ADR-0004 站点 #1） |
| `EventHandlerInvoker` | `com.orion.event.core.domain` | 同步通道**今日绑定层**（注册期 fail-fast 拒绝集成事件，ADR-0004 站点 #6）——适配器经中性缝路由，不硬绑 |
| `IntegrationEventConsumer` | `com.orion.event.core.integration` | 异步通道**中性消费入口**（`IntegrationEventHandlerInvoker` 承载幂等，P2-7） |
| `Query` / `QueryHandler` | `com.orion.api.command` / `com.orion.api.annotation` | 读侧查询（C4，不另造） |
| `Mediator` | `com.orion.core.application.mediator.impl` | 读侧分发（C4） |
| `QuerydslWrapper` | `com.orion.query.jpa` | JPA 读模型查询（C4） |
| `MongoQueryExecutor` | `com.orion.query.mongo` | 异构读存储查询（C3b 异步 Mongo 读存储） |

**新建 SPI（`orion-projection-core`，C1）**：

| 抽象 | 职责 | 前向兼容红线（ADR-0006 §2.8） |
| --- | --- | --- |
| `Projection` | 事件 → 读模型变更处理单元 | 通道无关；**不引用** `DomainEventBus`/`IntegrationEventBus`/`EventHandlerInvoker`/`IntegrationEventHandlerInvoker` |
| `ProjectionStore` | 读模型持久化端口（家族标记） | 同事务写（TransactionalProjectionStore，C2）；异步经 projection.on() + ProjectionCheckpointStore（C3a） |
| `ProjectionCheckpoint` | 异步投影位点（position-based resume，**分片维度**，ADR-0006 §2.7 回写） | 正交于消费去重；同步强一致通道不用 |
| `ProjectionCheckpointStore` | 异步投影 checkpoint-only 仓储端口（C3a 回写新增） | 仅 `checkpoint(ProjectionCheckpoint)`；单调推进守卫；取代 @Deprecated CheckpointedProjectionStore |

**新建表（`orion-projection-jpa`，C3a，additive）**：

| 表 | 列 | 语义 |
| --- | --- | --- |
| `projection_checkpoint` | 复合键 `(projection_name, shard)`（`shard` = Kafka `topic-partition` / Redis stream key）+ `last_processed_position` + 审计列 | 投影断点续传、进度可观测；分片维度位点（全局标量在多 partition 下会跳过未处理事件，ADR-0006 §2.7 回写）；单调推进守卫；**不承担去重**（去重复用 `received_event`，P2-7） |

**一致性 = 两正交轴（ADR-0006 §2.6，单一源）**：Delivery（投递到哪：`LOCAL`/`LOCAL_FIRST`/`DISTRIBUTED`）× ProjectionDispatchPhase（本地投影何时：`IN_TRANSACTION` 同事务 / `AFTER_COMMIT` 提交后）；不定义 ProjectionConsistency。完整口径见 ADR-0006 §2.6（本文不重复表，避免散落，缓解 Shotgun Surgery）。

---

## 3. 任务清单（2.1-C 系列 · CQRS 投影抽象 · 范围/影响文件/验收标准/依赖/引用，1-3 天粒度）

> 分支 `refactor/2.1-c{编号}-{kebab}`，验收文档 `acceptance/2.1-c{编号}-{kebab}.md`，落 commit 即写验收。全程回归基线：P0-9 故障注入 + P2-9 加固 + GA 兼容 IT 套件保持绿。

### 2.1-C0 立 ADR-0006（CQRS 投影抽象）+ 回写 02/05/08 + 决策矩阵补注（ADR，非编码）

- **范围**：新增 **ADR-0006「CQRS 投影抽象（Projection / ProjectionStore，双通道参考实现）」Accepted**，固化十一条裁决：① additive 技术验证定位（零破坏红线）；② 四个新增 SPI（C3a 回写后）；③ 双通道各一个参考实现；④ `@ProjectionProcess` 重构为适配器（向后兼容）；⑤ **不做 rebuild**（无 event store 硬约束）；⑥ 一致性 = 两正交轴（Delivery × ProjectionDispatchPhase，不定义 ProjectionConsistency）；⑦ checkpoint 与消费去重正交（三层职责）；⑧ 单总线前向兼容（三红线 + 两风险：反向耦合 / 投递轴不消失）；⑨ 读侧走既有 `QueryHandler`；⑩ 仅聚合内有序；⑪ 新建 projection 模块组。**回写** [`08-future-evolution.md`](./08-future-evolution.md) §2.1(8)（`CQRS 投影` 标注立项）、[`02-architecture.md`](./02-architecture.md) §1.1（`orion-projection-*` 从预留转在建）、[`05-roadmap.md`](./05-roadmap.md) §1（gantt 补本文），并在 [`09-execution-plan-2.1.md`](./09-execution-plan-2.1.md) §1 决策矩阵补注「CQRS 投影为与 Kafka adapter 平行的 2.1 additive 主线」。
- **影响文件**：新增 [`adr/0006-cqrs-projection-abstraction.md`](./adr/0006-cqrs-projection-abstraction.md)（✅ 已随本立项落）；改 `02-architecture.md` §1.1、`05-roadmap.md` §1、`08-future-evolution.md` §2.1、`09-execution-plan-2.1.md` §1 补注；`project-refactor-plan.md` §1 导航行 + 本文 §3 起接入。
- **验收标准**：①ADR-0006 Accepted，十一条裁决写清，特别是「不做 rebuild」硬约束 + 「单总线前向兼容三红线 + 两风险」如实记录；②明确「技术验证 ≠ 真实需求 ≠ 引入 event store ≠ 启动总线合并」；③02/05/08/2.1 口径同步，无悬挂引用。
- **依赖**：无（2.0-GA 已收口；ADR-0004/0005 已 Accepted）。
- **引用**：ADR-0002 §2.3/§4/§5（路径 B / 门禁）；ADR-0004 §2.4/§2.6（类型守卫）；ADR-0005 §2.2（技术验证口径）；08 §2.1(8)；10 §3.1。

### 2.1-C1 新建 `orion-projection-core` 模块骨架 + 四 SPI + 中性订阅缝 + 边界守卫

- **范围**：新建 `orion-projection-core` Maven 模块（package `com.orion.projection`），落四个新增 SPI（C3a 回写后：Projection/ProjectionStore/ProjectionCheckpoint/ProjectionCheckpointStore；CheckpointedProjectionStore @Deprecated） 与中性订阅缝抽象。① root `pom.xml` `<modules>` 补 `orion-projection-core`；② `orion-bom` `<dependencyManagement>` 补 `orion-projection-core` 内部坐标；③ 模块 `pom.xml` 依赖 = `orion-event-core` + `orion-api` + lombok(provided)，**不依赖 `orion-core`**（对齐 `orion-outbox-core` 口径；若消费适配必须触 `IntegrationEventConsumer`，依赖收敛在 `orion-event-core` 端口，不引 `orion-core` 内部实现），配 `enforce-projection-core-deps` maven-enforcer `bannedDependencies`（镜像 outbox-core 白名单）；④ 定义 `Projection`（事件类型 → 读模型变更处理单元）、`ProjectionStore`（读模型持久化端口家族标记）、`ProjectionCheckpointStore`（checkpoint-only，C3a 回写新增）、`ProjectionCheckpoint`（position-based resume 位点）；⑤ **中性订阅缝**：定义「事件类型 → 投影处理」的中性注册入口（不引用 `DomainEventBus`/`IntegrationEventBus`/`EventHandlerInvoker`/`IntegrationEventHandlerInvoker`，ADR-0006 §2.2/§2.8 红线 1），绑定层由 C2/C3a 在各通道提供。**本任务只落 SPI + 中性缝骨架，不实现具体通道**（分 C2/C3a/C3b）。
- **影响文件**：`pom.xml`（root modules）；`orion-bom/pom.xml`（dependencyManagement）；新增 `orion-projection-core/pom.xml`（依赖 + enforcer）；`orion-projection-core/src/main/java/com/orion/projection/Projection.java` / `ProjectionStore.java` / `ProjectionCheckpoint.java` / 中性订阅缝接口（如 `ProjectionRegistrar`）；`orion-integration-test/src/test/java/com/orion/it/arch/ArchitectureRules.java`（新增 `PROJECTION_CORE_ALLOWED_PACKAGES` 常量 + 工厂，镜像 `OUTBOX_CORE_ALLOWED_PACKAGES`）；`orion-integration-test/.../arch/InfrastructureSplitBoundaryTest.java`（新增 `@Test` import `com.orion.projection`）。
- **验收标准**：①`mvn -pl orion-projection-core -am install` 通过；②`enforce-projection-core-deps` 生效——引入白名单外依赖即 fail；③**ArchUnit 断言 SPI 不引用双总线类型**（`Projection`/`ProjectionStore`/`ProjectionCheckpoint`/`ProjectionCheckpointStore` 的字节码不 import `DomainEventBus`/`IntegrationEventBus`/`EventHandlerInvoker`/`IntegrationEventHandlerInvoker`——ADR-0006 §2.8 红线 1 钉死为守卫，防后续任务破红线）；④`orion-projection-core` 不依赖 `orion-core`（边界守卫绿，镜像 outbox-core）；⑤SPI Javadoc 声明前向兼容红线 + 两风险（反向耦合 / 投递轴不消失）。
- **依赖**：2.1-C0。
- **引用**：`orion-outbox-core` 模块 pom + `ArchitectureRules` 模板；ADR-0006 §2.2/§2.8/§2.11；P1-9 边界守卫。

### 2.1-C2 同步参考实现：`@ProjectionProcess` 重构为 `Projection` 适配器 + `orion-projection-jpa` 同库 ProjectionStore

- **范围**：实现同步（进程内）通道参考实现。① 新建 `orion-projection-jpa` 模块（package `com.orion.projection.jpa`），依赖 `orion-projection-core` + `orion-query-jpa`；② **`@ProjectionProcess` + `DomainProjectionRegistrar` 重构为 `Projection` SPI 适配器**——`DomainProjectionRegistrar` 扫描的 `on(DomainEvent)` 方法映射到中性订阅缝（C1），由绑定层在今日双总线下路由到 `EventHandlerInvoker`；**向后兼容红线**：现有 `on(Event)` 写法零改动继续可用（沿袭 P1-2/ADR-0004 兼容期手法），**不删 `@ProjectionProcess`**；③ 保留集成事件排除守卫（`DomainProjectionRegistrar` 站点 #1，`!IntegrationEvent.isAssignableFrom(paramType)`）+ 继承 `EventHandlerInvoker` 注册期 fail-fast（站点 #6）——同步领域投影仅注册领域事件；④ `orion-projection-jpa` 提供 JPA `ProjectionStore` 同库实现（**同事务写契约**：投影写与写模型同事务，读模型表由使用方业务定义，框架不预置具体表）；⑤ **同事务强一致经新增 opt-in 派发缝**（ADR-0006 §2.6 回写）——现状 `@ProjectionProcess` 投影经 `EventPublisherListener`（AFTER_COMMIT + `REQUIRES_NEW`）在提交后执行，**不存在**命令事务内路径；C2 新增显式命令事务内派发点承载同事务语义，**既有 `@ProjectionProcess` 保留 AFTER_COMMIT 语义零行为变更**（否则与向后兼容红线冲突）。**本任务只落同步通道 + 同事务强一致语义**（AFTER_COMMIT 最终一致归 C4，异步通道归 C3a/C3b）。
- **影响文件**：新增 `orion-projection-jpa/pom.xml`；`orion-projection-jpa/src/main/java/com/orion/projection/jpa/JpaProjectionStore.java`（同库同事务实现）；改 `orion-spring/.../event/domain/DomainProjectionRegistrar.java`（重构为中性订阅缝适配层，保留守卫）；改 `orion-core/.../event/annotation/ProjectionProcess.java`（若需补 SPI 关联 Javadoc，注解本身不动语义）；`pom.xml`（root modules）；`orion-bom/pom.xml`；`orion-integration-test/.../arch/StarterModulesBoundaryTest.java`（projection 模块边界用例，若适用）；`orion-projection-jpa/src/test/...`（同步投影切片/集成测试）。
- **验收标准**：①现有 `@ProjectionProcess` 的 `on(DomainEvent)` 写法**零改动仍工作且保留 AFTER_COMMIT 语义**（向后兼容回归——取一个既有投影样例，重构后行为等价，含派发时机不变）；②新 `Projection` SPI 与 `@ProjectionProcess` 适配器双入口都能注册进程内投影；③集成事件排除守卫仍生效（`on(IntegrationEvent子类)` 不被注册为领域投影，站点 #1）+ `EventHandlerInvoker` 注册期 fail-fast 仍拦截（站点 #6）；④同事务强一致（**经新增 opt-in 派发缝，非既有 AFTER_COMMIT 路径**）：命令事务内投影写入，投影失败回滚写模型（Testcontainers MySQL 验证事务边界——命令回滚时读模型无脏写）；⑤`orion-projection-jpa` 不引用双总线类型（边界守卫绿）。
- **依赖**：2.1-C1。
- **引用**：`@ProjectionProcess` / `DomainProjectionRegistrar`；`EventHandlerInvoker`（ADR-0004 §2.6 站点 #6）；ADR-0004 §2.4 站点 #1；`QuerydslWrapper`（P1-5）；ADR-0006 §2.3/§2.4/§2.6。

### 2.1-C3a 异步参考实现（上）：接入 `IntegrationEventConsumer` + `projection_checkpoint` 表 + 断点续传

> **review followup #1 拆分**：原 C3 同时含消费接入、建表迁移、checkpoint、JPA/Mongo 双存储、保序与 IT，超 1–3 天粒度约束——拆为 C3a（消费接入 + checkpoint + 续传）/ C3b（保序 + Mongo 路径 + 异步通道 IT 收口）。原「依赖：2.1-C2」与依赖图 `C1 --> C3`、并行段「C2/C3 可并行」三处矛盾，统一修正为 **C3a 依赖 C1**（异步通道不依赖同步通道产物）。

- **范围**：实现异步（跨进程）通道核心链路。① 异步投影作为一个 `IntegrationEventConsumer` 消费者**接入既有集成消费链**（`IntegrationEventHandlerInvoker` 承载 `(consumer_id,event_id)` 幂等，P2-7）——**不碰 `received_event`、不自造第四层去重**（ADR-0006 §2.7 三层职责）；② 新增 `projection_checkpoint` 表（additive，**复合键 `(projection_name, shard)`** + `last_processed_position` + 审计列，`shard` = Kafka `topic-partition` / Redis stream key，单调推进守卫——ADR-0006 §2.7 回写：全局标量位点在多 partition 下会跳过未处理事件）承载**投影进度/断点续传**，与消费去重正交；③ `ProjectionCheckpointStore`（checkpoint-only 端口，取代 @Deprecated CheckpointedProjectionStore）JPA 实现。**C3a design 阶段须明确 broker 位点（consumer group offset / PEL）与 checkpoint 在「停-投-续」场景的协作次序**（ADR-0006 §2.7 回写：broker 位点是消费恢复第一权威）。**同事务硬约束（同一 JPA 资源路径）**：`projection.on()`（JPA 读模型）+ `checkpointStore.checkpoint()` 必须在同一 invoker `@Transactional` 事务内与 `received_event` 闭合；checkpoint 失败回滚 received_event + JPA read model + checkpoint。**Mongo 等异构读模型不在本约束内**——最终一致 + 幂等 upsert，归 C3b（ADR-0006 §2.2 2026-07-25 回写 / §2.11）。**不做 rebuild-from-scratch**（ADR-0006 §2.5 硬约束——无 event store，抽象面不预留 `rebuild(from)`）。
- **影响文件**：`orion-projection-core/.../` 异步消费适配（`IntegrationEventConsumer` 接入 + checkpoint 提交编排）；`orion-projection-jpa/.../JpaProjectionCheckpointStore.java` + `projection_checkpoint` 建表迁移（Flyway，additive 新表，复合键）；`orion-projection-jpa/.../JpaProjectionCheckpointStore.java`（checkpoint-only，取代 CheckpointedProjectionStore）；`orion-projection-jpa/src/test/...`（消费接入 + checkpoint 续传测试）。
- **验收标准**：①异步投影消费集成事件写读存储，同一 `(consumer_id,event_id)` 重复投递仅生效一次（**复用** `IntegrationEventHandlerInvoker` 幂等，非自造）；②`projection_checkpoint` 按 `(projection_name, shard)` 记录进度，投影重启后按分片位点续传（Testcontainers 验证：停-投-续，不重复处理已 checkpoint 事件；多 partition 场景各分片独立续传，无跳过）；③位点单调推进守卫（回退写拒绝）；④checkpoint 与 `received_event` 正交（checkpoint 表不含去重职责、`received_event` 不含进度职责——职责分层断言）；⑤**抽象面无 `rebuild(from)` 接口**（ADR-0006 §2.5 断言）；⑥异步 `ProjectionCheckpointStore` 不引用双总线类型（边界守卫绿）。
- **依赖**：2.1-C1。
- **引用**：`IntegrationEventConsumer` / `IntegrationEventHandlerInvoker`（P2-7 幂等）；ADR-0006 §2.5/§2.7（回写后口径）。

### 2.1-C3b 异步参考实现（下）：聚合内有序 + Mongo 异构读存储路径

- **范围**：① **聚合内有序**（ADR-0006 §2.10）：复用 `partitionKey=arId→event_id` 口径（P2-6/P3-2a/ADR-0005 §2.6），投影器保证同一聚合按序处理，跨聚合不保序、不做版本检测重排；② 异构读存储参考：复用 `orion-query-mongo` 的 Mongo 读存储路径（**不新建 `orion-projection-mongo`**，ADR-0006 §2.11）；③ 异步通道集成测试收口（`orion-integration-test/.../projection/`）。
- **影响文件**：`orion-projection-jpa/.../`（保序编排，如适用）；Mongo 读存储样例经 `orion-query-mongo`；`orion-bom/pom.xml`（如需 mongo 测试依赖）；`orion-integration-test/.../projection/`（异步投影 + checkpoint 续传 + 聚合内保序集成测试）。
- **验收标准**：①同一 `partitionKey`（`arId`）事件按序投影，跨聚合乱序不影响正确性（**主证据**：Testcontainers **Kafka 多分区** partitionKey 保序；**Redis：N/A**——单消费者天然有序，C3b 用户裁决不单开 TC，见 acceptance followup）；②Mongo 异构读存储路径端到端可用（经 `MongoQueryExecutor`，零新查询抽象；**事务语义**：最终一致 + 幂等 upsert，非 C3a JPA 三写同事务）；③C3a 验收项在集成测试层复验（消费 + 续传 + 正交，含 ResumeIT）。
- **依赖**：2.1-C3a。
- **引用**：`partitionKey` 口径（P2-6/P3-2a/ADR-0005 §2.6）；`MongoQueryExecutor`（读存储）；ADR-0006 §2.10/§2.11。

### 2.1-C4 一致性 = 两正交轴（Delivery × ProjectionDispatchPhase）+ 读侧经 QueryHandler 打通

- **范围**：① **一致性 = 两正交轴**（ADR-0006 §2.6，不定义 ProjectionConsistency）：同步「同事务强一致」= `LOCAL`+`IN_TRANSACTION`，「AFTER_COMMIT 最终一致」= `LOCAL`+`AFTER_COMMIT`（Delivery × ProjectionDispatchPhase）；今日双总线下——**AFTER_COMMIT 最终一致复用现有派发时机，同事务强一致经 C2 新增的 opt-in 派发缝**（ADR-0006 §2.6 回写：现状 `@ProjectionProcess` 无命令事务内路径），一致性由 delivery 通道 + local dispatch phase + Store 事务契约共同形成（前向兼容：P3-3/P3-4 落地后自动继承元数据路由，投影器不动）；② **读侧打通**（ADR-0006 §2.9）：投影写入读模型后，经既有 `Query`/`QueryHandler`/`Mediator`（配 `QuerydslWrapper`/`MongoQueryExecutor`）端到端读回，投影侧只写、**query 面不引新抽象**（不建 `ProjectionRepository`）；③ 前向兼容锚点在代码注释/文档中标注引用 ADR-0002 路径 B 的 delivery 模型（Proposed），记录反向耦合风险。
- **影响文件**：`orion-projection-core/.../` 一致性语义配置面（两正交轴对齐，不定义 ProjectionConsistency）；`orion-projection-jpa/.../`（两种一致性落地）；`orion-integration-test/.../projection/`（端到端：命令 → 投影 → `QueryHandler` 读回，两种一致性各一条）；相关 Javadoc/acceptance 记录前向耦合锚点。
- **验收标准**：①同事务强一致：命令提交即 `QueryHandler` 读到读模型更新（同事务，无滞后）；②AFTER_COMMIT 最终一致：命令提交后读模型经短暂滞后可见，投影失败不回滚写模型（两种语义行为差异经 IT 验证）；③一致性**不由单一 enum 决定**（代码断言——两正交轴 Delivery × ProjectionDispatchPhase，无 ProjectionConsistency enum；同事务=LOCAL+IN_TRANSACTION，本地最终一致=LOCAL+AFTER_COMMIT）；④读侧全程经 `Mediator`+`QueryHandler`，无新增查询抽象（`orion-query-*` 复用）；⑤前向兼容锚点如实标注 ADR-0002 路径 B 引用 + 反向耦合风险（文档核对）。
- **依赖**：2.1-C2、2.1-C3b（一致性轴覆盖同步/异步两通道，需两通道产物齐备）。
- **引用**：ADR-0002 §2.3（Delivery 轴）/§7.4.2（delivery 元数据）；ADR-0006 §2.6（两正交轴单一源）；`Query`/`QueryHandler`/`Mediator`；`QuerydslWrapper`；ADR-0006 §2.6/§2.8/§2.9。

### 2.1-C5 `orion-spring-boot-starter-projection`（或并入 starter-jpa）+ 自动装配分层

> **前置**：启动器封装形态（独立 `starter-projection` vs 并入 `starter-jpa`）由本任务 **design 阶段裁决**——ADR-0006 §2.11 只定分层原则，不定具体封装。design 须对比两方案（独立 starter 隔离性 vs 并入 starter-jpa 减模块数），取得用户批准后落地。

- **范围**：按 design 裁决落地投影自动装配。**分层原则**（ADR-0006 §2.11，无论哪种封装均须满足）：① 投影自动装配 **opt-in**，2.0-GA / 现有应用形态不受影响；② `@ConditionalOnMissingBean` 兜让（投影 bean 不覆盖用户自定义）；③ **消费侧 `@ConditionalOnBean(IntegrationEventConsumer.class)`**——无 `starter-jpa`（即无 `IntegrationEventConsumer`/`ReceivedEventRepository`）则异步投影通道不激活，仅同步通道可用（镜像 ADR-0005 §2.4 消费能力边界）；④ 若独立 `starter-projection`，配 `enforce-starter-projection-deps` 白名单 + `META-INF/spring/...AutoConfiguration.imports` 注册投影自动装配类。
- **影响文件**：按 design——新增 `orion-spring-boot-starter-projection/pom.xml` + `AutoConfiguration.imports`（独立方案）**或** 改 `orion-spring-boot-starter-jpa/.../OrionJpaStarterAutoConfig.java` + imports（并入方案）；`orion-projection-*/.../config/OrionProjectionAutoConfig.java`（条件装配）；`pom.xml`（root modules，若新 starter）；`orion-bom/pom.xml`；`orion-integration-test/.../arch/StarterModulesBoundaryTest.java`（starter 边界用例）；新增 `docs/superpowers/specs/YYYY-MM-DD-cqrs-projection-starter-design.md`（封装裁决 design）。
- **验收标准**：①经批准的 starter design 无 TBD（封装形态裁决 + 依据）；②投影 opt-in 生效——不引入投影 starter/装配的现有应用零行为变更；③消费侧 `@ConditionalOnBean(IntegrationEventConsumer)`：无 starter-jpa 时异步通道不激活、同步通道仍可用（切片测试）；④`@ConditionalOnMissingBean` 兜让（用户自定义 `ProjectionStore` 优先）；⑤starter 边界守卫绿。
- **依赖**：2.1-C2、2.1-C3b、2.1-C4。
- **引用**：ADR-0005 §2.4（消费能力边界镜像）；`OrionJpaStarterAutoConfig`（并入方案基线）；starter-redis/kafka 聚合壳模式（独立方案基线）；ADR-0006 §2.11。

### 2.1-C6a CQRS 投影 Fidelity design（brainstorming + 经批准的独立 design，非编码门禁）

> **review followup #1 拆分**：原 C6 同时含 design、TDD、Fidelity IT、全量回归与 5x 门禁，超 1–3 天粒度——拆为 C6a（design 门禁，非编码）/ C6b（Fidelity IT + 门禁执行）。镜像 K6 的实际执行形态（design r1~r5 为独立批准门禁，先于实现）。

- **范围**：**实现前置门禁**：完成 C6 brainstorming，形成并经用户批准的独立 design（执行计划/ADR 冻结范围不代替设计批准），覆盖：双通道测试边界、同事务（**经 C2 opt-in 派发缝**）vs 最终一致验证、checkpoint 分片位点续传时序（含 broker 位点协作次序，ADR-0006 §2.7 回写）、聚合内保序、幂等复用真实性、测试落点（`orion-projection-jpa` vs starter 模块，按 C5 裁决）。design 无 TBD、固定单一方案后方可进入 C6b。
- **影响文件**：新增 `docs/superpowers/specs/YYYY-MM-DD-cqrs-projection-fidelity-design.md`。
- **验收标准**：①经批准的 design 无 TBD，每项待验证行为有明确 RED 断言设计；②双通道场景清单冻结（含同事务回滚无脏写、最终一致滞后可见、幂等、续传、保序、读侧经 `QueryHandler`）；③禁止项明确（禁 H2/内存 fake/mock broker/mock 唯一约束）。
- **依赖**：2.1-C5。
- **引用**：ADR-0005 §5 K6 design 门禁先例（design r5 批准后方进 TDD）；ADR-0006 §2.5/§2.6/§2.7（回写后口径）。

### 2.1-C6b CQRS 投影 Fidelity IT（Testcontainers 真容器双通道端到端）+ 并入 5x 零 flaky 门禁

- **范围**：**前提已满足**：C6a design（`docs/superpowers/specs/2026-07-25-cqrs-projection-fidelity-design.md`）**全文已批准**（2026-07-25）。按其执行；C6b 过程豁免见 design §4.1。`@SpringBootTest` + Testcontainers（MySQL：`projection_checkpoint`/`received_event`/读模型；**异步主路径 = Kafka**——禁 H2/mock broker）。**Redis Stream 异步投影 Fidelity 不在 C6b**（双 broker + C3b Redis N/A），归 **`2.1-C6c`**。唯一测试类：`com.orion.it.cqrs.fidelity.ProjectionFidelityIT`（S1–S10 方法级；**禁止**拆类/改 5x 类表）。经 C5 生产 AutoConfig：invoker/store/registrar 禁止手写替身；Kafka 仅 `KafkaConsumerAutoConfig`（+ TopicAdmin 如需），**不**加载 `OrionEventBusKafkaAutoConfig`/`OrionEventBusRedisAutoConfig`。S5 = 真 listener 失败不 ACK → 同 offset 重投。过程：C2–C5 能力默认**事后回归**（须流程豁免）；mutation ≠ 业务 RED。
- **影响文件**：`orion-integration-test/.../cqrs/fidelity/ProjectionFidelityIT.java` + fixture；acceptance `2.1-c6b-…`。
- **验收标准**：①过程按 C6a §4.1；②`ProjectionFidelityIT` 全绿（含 S5 真重投）；③真实 `@Transactional` invoker 幂等；④停-投-续+保序；⑤读侧 QueryHandler；⑥无 rebuild；⑦**CMD-GATE** 单次全绿 + **CMD-FIDELITY ×5**（命令全文见 C6a design D6，实现期禁止改类表）；⑧reactor + 验收闭环。
- **依赖**：2.1-C6a。
- **引用**：C6a design D1/D6；K6 Fidelity；P0-9/P2-9/GA 类表见 design；ADR-0006 §2.5–§2.7。

### 2.1-C6c Redis Stream 异步投影 Fidelity + Redis 消费装配时序收口（backlog，非 C6b 门禁）

> **前置（2026-07-26 修订）**：① design 门禁由「可选」升格为**必须**（镜像 C5/C6a 先例）——**首要裁决 = IT 落点**，候选：A 拆分双落点（装配回归+#13 → `starter-redis` test 侧，端到端 PEL 协同 → `orion-integration-test` 选择性加载）/ B 全量 `starter-redis` test 侧（K6 镜像，最高装配 fidelity；该模块现无容器测试设施，需先补 testcontainers 基建）/ C 全量 `orion-integration-test` 选择性加载（最省，但 #13 组合回归须真实自动发现，选择性加载测不出时序）。② 纳入**跨任务通用遗留 #13**（README：「下次触碰 Redis 消费自动配置时补 `afterName` 与 starter-jpa 组合装配回归测试；最迟在下一次 Redis adapter 发布前清理」——本任务即「下次触碰」）；#13 同时为装配部分提供**业务 RED**（真实自动发现下 Redis 消费组件静默漏装），缩小事后回归豁免面。

- **范围**：在 C6b（Kafka 异步 Fidelity）**之后**：① 对 Redis Stream 异步投影做真容器端到端 Fidelity：集成事件经 Redis Stream 消费 → 真实 `IntegrationEventHandlerInvoker` 幂等（`received_event`）→ 异步投影写 JPA 读模型 → `IMediator`+`QueryHandler` 读回；覆盖 at-least-once 重投与 PEL/恢复协同（对齐 P0-7 / P2-9 Redis 重投范式）。**须单独处理**与 Kafka 的 classpath 双 broker 守卫（守卫 bean 注册于 `OrionEventBusKafkaAutoConfig`——独立 TestApp 模块或不加载该 AutoConfig 即不触发）。**不**重复 C6b 的 Kafka 保序 / Mongo 异构主证据（C3b Redis 保序 N/A 仍成立）。② **遗留 #13 收口**：Redis 消费装配的两处 `@ConditionalOnBean(IntegrationEventConsumer)` 求值点（`RedisStreamConsumerAutoConfig` 与 `OrionEventBusRedisAutoConfig.redisStreamListener`）声明晚于提供该 bean 的 `OrionJpaStarterAutoConfig`（`afterName` 字符串引用，镜像 `KafkaConsumerAutoConfig` K3-followup#2 手法，不引入模块依赖；`afterName` 加在哪个类 / 是否迁移 listener bean 归 design）+ starter-jpa 组合装配回归测试（**真实自动发现**——手工 `@ImportAutoConfiguration` 指定顺序会掩盖时序缺陷）。
- **影响文件**：`orion-event-bus-redis/.../config/RedisStreamConsumerAutoConfig.java`（+ `OrionEventBusRedisAutoConfig.java` 如 design 裁决迁移 listener bean）（#13）；`orion-integration-test/.../cqrs/fidelity/` 下 Redis 专用 IT（建议 `ProjectionRedisFidelityIT`，与 `ProjectionFidelityIT` 分文件，避免双 broker）+ TestApp/fixture 和/或 `orion-spring-boot-starter-redis` test 侧（含 testcontainers profile/依赖基建，镜像 starter-kafka）——**按 design 裁决**；相关 `pom.xml` test 依赖 / enforcer 白名单；新增 `docs/superpowers/specs/YYYY-MM-DD-c6c-redis-projection-fidelity-design.md`；acceptance `2.1-c6c-redis-projection-fidelity.md` + 索引 + README §跨任务通用遗留 #13 销账。
- **验收标准**：①**经批准的 C6c design 无 TBD**（落点裁决 + #13 修复与回归方案 + 过程口径/豁免范围）；②Redis 消费装配声明 `afterName` 后，真实自动发现装配下 starter-jpa 组合回归**先 RED（漏装复现）后 GREEN**，README #13 销账；③真 Redis Stream + 真 MySQL：同 event 重投投影仅一次（真实 invoker 事务 + UK）；④PEL/恢复路径与投影协同有断言（非 mock Stream）；⑤读侧经 `QueryHandler`；⑥不加载 `OrionEventBusKafkaAutoConfig`（或模块隔离）使双 broker 守卫不触发；⑦聚焦套件单次全绿 + 记录精确命令；⑧验收文档与索引闭环。
- **依赖**：2.1-C6b。
- **引用**：C6a design §8 / D4；C3b Redis N/A 保序；`RedisStreamFidelityIT` / `RedisStreamRecoveryIT`（`it/redis/`）/ `RedisReplayIdempotencyIT`（`it/event/`）；`KafkaConsumerAutoConfig`（followup#2 `afterName` 镜像）；`acceptance/README.md` §跨任务通用遗留 #13；ADR-0005 §2.4 消费边界；ADR-0006 §2.7。

---

## 4. 任务依赖与并行机会

```mermaid
flowchart TD
    C0[2.1-C0 立 ADR-0006 + 回写 02/05/08 + 2.1 补注]
    C1[2.1-C1 projection-core 骨架 + 四 SPI + 中性缝 + 边界守卫]
    C2[2.1-C2 同步参考实现 + @ProjectionProcess 重构适配器]
    C3a[2.1-C3a 异步消费接入 + checkpoint 表 + 断点续传]
    C3b[2.1-C3b 聚合内有序 + Mongo 读存储路径]
    C4[2.1-C4 一致性两正交轴 + 读侧 QueryHandler 打通]
    C5[2.1-C5 starter + 自动装配分层]
    C6a[2.1-C6a Fidelity design 门禁（非编码）]
    C6b[2.1-C6b Kafka 异步 Fidelity IT + 5x 门禁]
    C6c[2.1-C6c Redis Stream 异步投影 Fidelity backlog]

    C0 --> C1 --> C2
    C1 --> C3a --> C3b
    C2 --> C4
    C3b --> C4 --> C5 --> C6a --> C6b --> C6c
```

**并行机会**：C2（同步）与 C3a/C3b（异步链）在 C1 SPI + 中性缝就位后可并行起草——两通道各绑不同 invoker（§1.2 推论），互不阻塞。C4 需两通道都在（依赖 C2 + C3b，一致性轴覆盖同步/异步 + 读侧统一打通）。**关键路径（门禁主链）**：`C0 → C1 → C3a → C3b → C4 → C5 → C6a → C6b`；**C6c** 为 C6b 之后的 Redis 异步 Fidelity backlog（非 C6b 门禁）。

**与既有资产衔接**：同步通道复用 `@ProjectionProcess`/`DomainProjectionRegistrar`（重构为适配器，向后兼容）；异步通道复用 `IntegrationEventHandlerInvoker` 幂等（零改动，P2-7）；读侧复用 `Query`/`QueryHandler`/`Mediator`+`QuerydslWrapper`/`MongoQueryExecutor`（零改动）——CQRS 投影 **零 `orion-api` / `orion-event-core` 既有 SPI 改动**（新增 `Projection`/`ProjectionStore`/`ProjectionCheckpoint`/`ProjectionCheckpointStore` 为 additive 新 SPI），这正是本立项验证「既有事件基础设施支撑读模型投影」的价值点。新增仅 `projection_checkpoint` 表（additive）+ 四 SPI + **两个核心实现模块**（`orion-projection-core` + `orion-projection-jpa`；starter 封装形态由 C5 design 裁决——若选独立 `starter-projection` 则另增第三个聚合壳模块）。

---

## 5. 数据迁移与兼容（本期：additive）

> **CQRS 投影为 additive 立项：新增 `projection_checkpoint` 表（新表非改表）、新增四 SPI、新建两模块，零现有 schema 破坏、零核心 SPI 改动、零既有行为变更。**

- **兼容红线**：①`@ProjectionProcess` 现有 `on(Event)` 写法**向后兼容零改动**（C2 重构为适配器，不删注解）；②`received_event` 幂等表复用、无新增列（异步投影作为一个 `consumer_id` 接入，ADR-0006 §2.7）；③`orion-api`/`orion-event-core` 既有 SPI 面零改动——新增 SPI 为 additive；若落地中发现必须改既有 SPI 或必须引用双总线类型，即为红线破坏，**回退补 ADR-0006 / 03-abstractions.md 再继续**（不绕过抽象层硬塞）；④`orion-projection-core` 不依赖 `orion-core`（对齐 outbox-core 口径，边界守卫钉死）；⑤2.0-GA 形态不受影响，投影能力 opt-in。
- **不做 rebuild（硬约束记录）**：Orion 无 event store，已发布事件无回放真相源，本期**不提供全量重建**，抽象面不预留 `rebuild(from)`（ADR-0006 §2.5）。全量 rebuild 归未来 ES 立项（与「Orion 非强 ES」定位冲突，超技术验证范围）。

---

## 6. 阶段验收门禁

| 检查项 | 要求 |
| --- | --- |
| 测试通过 | P0-9 + P2-9 + GA 套件 + CQRS 投影双通道 Fidelity IT 全绿；连跑 5 次零 flaky |
| SPI 零破坏 | `orion-api`/`orion-event-core` 既有 SPI 无改；新增 `Projection`/`ProjectionStore`/`ProjectionCheckpoint`/`ProjectionCheckpointStore` 为 additive；**ArchUnit 断言 SPI 不引用双总线类型**（前向兼容红线 1，C1 钉死） |
| 依赖方向 | `enforce-projection-core-deps` + `enforce-projection-jpa-deps`（+ starter 白名单，若独立）+ `PROJECTION_CORE_ALLOWED_PACKAGES` ArchUnit 全绿；`orion-projection-core` 不依赖 `orion-core`（镜像 outbox-core） |
| 幂等/进度分层 | 异步投影去重复用 `received_event`（P2-7，无自造第四层）；`projection_checkpoint` 仅记进度、不承担去重（三层职责正交，ADR-0006 §2.7） |
| 一致性 | 一致性 = 两正交轴（Delivery × ProjectionDispatchPhase，不定义 ProjectionConsistency，ADR-0006 §2.6）；同事务强一致（LOCAL+IN_TRANSACTION）+ AFTER_COMMIT 最终一致（LOCAL+AFTER_COMMIT）行为差异经 IT 区分 |
| 不做 rebuild | SPI 无 `rebuild(from)` 方法（显式断言，ADR-0006 §2.5）；能力边界 = 向前不丢不重 + 断点续传，不含从零重放 |
| 向后兼容 | `@ProjectionProcess` 现有 `on(Event)` 写法零改动可用（C2 回归） |
| 前向兼容 | 单总线前向兼容三红线成立；反向耦合 + 投递轴不消失两风险如实记录（ADR-0006 §2.8） |
| 门禁定位 | additive 立项，不启动 ADR-0002 §5 破坏性总线合并；前向兼容路径 B 而不前向依赖 |
| 文档同步 | 每任务落 commit 即写 `acceptance/2.1-c{编号}-*.md` + 更新索引 |

---

## 7. 不在本期范围 / 与门禁的关系

### 7.1 破坏性总线合并（P3-3/P3-4）——CQRS 投影**前向兼容而不触发**

CQRS 投影为 additive 立项，**前向兼容** ADR-0002 路径 B（单总线）但**不触发、不依赖**（ADR-0006 §2.8）。本期**不启动** P3-3（单总线 + per-channel Outbox）/ P3-4（LocalFirst + 双层去重）——两者仍是破坏性变更，须走 09-p3 §7.2 门禁后里程碑 + ADR-0002 §5 三项前置。

- **前向兼容姿态**：`Projection` SPI 不引用双总线类型（红线 1）、不定义 ProjectionConsistency（红线 2，§2.8）、复用双层去重（红线 3）；单总线落地后投影器代码不动、仅换绑定层。
- **两个如实记录的风险**（ADR-0006 §2.8）：① **反向耦合**——锚点引用路径 B 的 delivery/channel 元数据模型（仍 Proposed），其评审改动则本文与 ADR-0006 锚点措辞跟修；② **投递轴不消失**——单总线消除类型/顶层总线接口分裂，非投递轴，双通道区分在单总线后从「按类型」变「按 delivery 元数据」而非合一。

### 7.2 引入 event store / 全量 rebuild——归未来 ES 立项

全量 rebuild-from-scratch 需 event store（持久化已发布事件），与 [`01-references.md`](./01-references.md) §29「Orion 非强 ES」定位冲突，超出本技术验证范围。本期**不引入 event store**、**不预留 `rebuild(from)` 接口**（预留无法实现的接口是伪抽象）。未来若真实需求驱动 ES，单独立 ADR。

### 7.3 读侧查询另造抽象——不做

读侧复用既有 `Query`/`QueryHandler`/`Mediator`+`orion-query-*`（ADR-0006 §2.9），本期**不建** `ProjectionRepository`/`ReadModelRepository`——会与既有 `QueryHandler`/`orion-query-jpa` 职责重叠。

---

## 8. 决策记录

1. **CQRS 投影立项 = additive 技术验证**（2026-07-16，[ADR-0006](./adr/0006-cqrs-projection-abstraction.md) Accepted 承接）。定位对齐 ADR-0005 §2.2「技术验证 ≠ 真实需求」——当前无业务使用框架，通用抽象优先，不编造伪业务场景。与 2.1 主线 A（Kafka adapter）平行，各自独立 ADR + 执行计划。
2. **抽象跨 delivery 轴两端，双通道各一个参考实现**：同步（重构 `@ProjectionProcess` 为 `Projection` 适配器，向后兼容）+ 异步（接入 `IntegrationEventConsumer`，复用 P2-7 幂等）。今日双总线是绑定层，单总线后仅换绑定。
3. **不做 rebuild-from-scratch（硬约束）**：Orion 无 event store、已发布事件无回放真相源，抽象面不预留 `rebuild(from)`。能力边界 = 向前不丢不重 + 断点续传（`projection_checkpoint`）。全量 rebuild 归未来 ES 立项。
4. **checkpoint 与消费去重正交（三层职责）**：发布侧可靠性（outbox）/ 消费侧去重（`received_event`，P2-7）/ 投影进度（`projection_checkpoint`，新增）严格不重叠，投影不造第四层去重。
5. **一致性 = 两正交轴（Delivery × ProjectionDispatchPhase，§2.6）**：同事务强一致（`LOCAL`+`IN_TRANSACTION`）/ AFTER_COMMIT 最终一致（`LOCAL`+`AFTER_COMMIT`），不定义 ProjectionConsistency。前向兼容路径 B delivery 轴元数据路由。
6. **仅聚合内有序**：复用 `partitionKey=arId→event_id`（P2-6/P3-2a），跨聚合不保序、不做版本检测重排（无 event store、无全局序）。
7. **读侧走既有 QueryHandler，不另造**：投影只写读模型，query 面复用 `Query`/`QueryHandler`/`Mediator`+`orion-query-*`。
8. **单总线前向兼容而不依赖（三红线 + 两风险）**：SPI 不引用双总线类型 / 不定义 ProjectionConsistency（§2.8 红线 2）/ 复用双层去重；反向耦合（锚点引用 Proposed 模型）+ 投递轴不消失如实记录。
9. **新建 projection 模块组**：`orion-projection-core`（不依赖 `orion-core`，镜像 outbox-core）+ `orion-projection-jpa`；Mongo 复用 `orion-query-mongo`。starter 封装（独立 vs 并入 starter-jpa）由 C5 design 裁决，ADR 只定分层原则。
10. **文档形态 = 独立 `09-execution-plan-2.1-cqrs.md`**（沿袭 P2/P3/2.1 分文件惯例）；导航/roadmap/2.1 补注回写由 C0 承接（见 §落地前动作）。
11. **C6c 修订（2026-07-26，规格检查触发）**：① 纳入跨任务通用遗留 #13——代码坐实 `RedisStreamConsumerAutoConfig` 无 `afterName`（`@AutoConfiguration(after = OrionEventBusRedisAutoConfig.class)` 仅此）而 Kafka 镜像 `KafkaConsumerAutoConfig` 已修（`afterName = "com.orion.starter.jpa.OrionJpaStarterAutoConfig"`，K3-followup#2）；#13 为装配部分提供业务 RED，缩小事后回归豁免面。② design 门禁「可选」升格「必须」，首要裁决 = IT 落点（三候选见 §3 C6c 前置注；`orion-integration-test` classpath 双 adapter 并存决定全量自动发现只能落 `starter-redis` test 侧——K6 同款约束）。③ 措辞收敛：读模型 = JPA（删无所指的「既有 Redis 读路径」——仓内无 Redis 读模型存储）。派生同步：README §跨任务通用遗留 #13 触发清理行指派 2.1-C6c。
