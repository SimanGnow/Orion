# 09 · 执行计划(2.x 壳退役)· @Deprecated 兼容壳整批退役

> 上级文档:[`09-execution-plan.md`](./09-execution-plan.md)
> 依据:[`migration/2.0-ga-upgrade.md`](./migration/2.0-ga-upgrade.md) §3.7「退役动作清单」 · [`../project-architecture-review-2.1.md`](../project-architecture-review-2.1.md) §5
> 状态：**已验收**（SR-0 / SR-1 / SR-2 / SR-3a / SR-3b / SR-4a / SR-4c / SR-4b-a / SR-4b-b / SR-4d 均已验收；2.1.0 定版后 2.1 GA 门禁解除，主干 2.2.0-SNAPSHOT；ADR-0007 Accepted 见 [`adr/0007-shim-retirement.md`](./adr/0007-shim-retirement.md)。本清单经 SR-0 brainstorming 门冻结为执行基线）
> 修订:r2(2026-07-18)——review followup #1:InfrastructureSplitBoundaryTest 拆分而非整删、ReceivedEventRepository 移入红线、SR-1 排除兼容语义载体、补 core.outbox 删除集、SR-3/SR-4 拆 a/b、验收 grep 收窄到精确范围、5x 门禁补 258 tests 基线与重定基线要求、依赖图口径统一。
> 修订:r3(2026-07-18)——review followup #2:PipelineBehaviorRegistry 撤出整类删除集(活跃核心实现,仅删 @Deprecated 成员)、SR-3a/3b 补活跃调用方迁移项(Strategy import/CoreEventConfig/HandlerRegistry,不再是「纯删除」)、EventTypeShimCompatTest 先拆行为测试再删 shim 用例、新增 §0.4 成员级 @Deprecated 裁决清单。
> 修订:r4(2026-07-18)——review followup #3:补全逐类型全仓引用扫描(§0.5),闭合三组活跃调用方——PipelineBehavior(7 引用:LoggingBehavior/CommandLockBehavior/ValidationBehavior/EventBusConfig 等须迁 Filter)、EntityId(6 引用:DomainRepository/DomainEventEnvelope/BaseRepository/BaseRepositoryFactoryBean 迁 api.domain.EntityId)、event 兼容载体(TopicRegistry/IntegrationEventHandlerInvoker/Fake*EventBus 随旧接口删除同步摘 implements);修正 core.event.DomainEvent 连锁(非壳真实基类,删 Event 父接口须同步改其 implements 子句)。
> 修订:r5(2026-07-18)——review followup #4:闭合 `core.event.Event` 完整依赖链——除 DomainEvent(r4)外,补 `IntegrationEvent`(L4 import + L24 `implements ..., Event` → 改仅实现 `api.event.IntegrationEvent`)与红线保留的 `EventData`(L10 `<T extends core.event.Event>` → 边界改 `api.event.Event`);§0.5 该行区分「2 import + 3 同包 implements/边界依赖」;`IntegrationEvent.java`(L66 反射读旧 `@Subscribe`)补入 SR-3b 影响文件;补数据包装类与测试回归。
> 修订:r6(2026-07-18)——review followup #5:引入**双口径扫描**(import + 全限定引用),补此前 import-only 漏掉的边——① `AggregateRoot<ID extends EntityId>` 同包泛型边界(§0.5 EntityId 改「6 import + 1 同包边界」,SR-1 补 `AggregateRoot.java`);② 旧 `@Subscribe` 全限定注解引用(`RedisStreamFidelityIT:188`/`KafkaObservationSurfaceIT:128` 归 SR-1,`TopicRegistry:222` 载体反射归 SR-3b,`LegacyCoreSubscribeEvent` 等 legacy 语义测试组 SR-3b 处置);③ §0.5 追加全限定引用扫描脚本与 EventBus/IntegrationEventBus 全限定引用点。
> 修订:r7(2026-07-18)——review followup #6:① 补兼容载体 `ExternalApiIntegrationEventIT`(L32 `@Autowired IntegrationEventBus` 旧接口注入,GA-4 ②(c))入 §0.5 载体清单 + SR-3a 影响文件;② 收窄双口径扫描——宽正则会命中红线保留类型(IntegrationEvent/EventData/OutboxEventEntity)、非删除集正常类型(EventStore)、JavaDoc/注释,「零命中」不可作验收标准;改为由 manifest 逐类型生成精确 FQN 模式,四路分离输出(删除集编译引用 / 删除集反射·字符串引用 / 红线保留类型 / 注释文档命中),仅前两路要求归零。
> 修订:r8(2026-07-18)——review followup #7:① 全文「三类残留扫描」旧口径统一改指 §0.5 四路扫描(SR-3a/SR-4a 措辞回改,验收判据 = (a)(b) 归零、(c) 核对、(d) 忽略);② §0.5 (a) 编译引用补**第三子口径**——精确 FQN 模式抓不到同包简单名 `implements Event` / `<ID extends EntityId>`(r4/r5/r6 靠人工发现的边),追加「同包简单名 extends/implements/type-bound 扫描(按 §0.2 manifest 简单名 + 同包目录范围)或 Java AST 解析」作为编译引用的必跑子步骤。
> 修订:r9(2026-07-18)——终稿复盘:① 章节乱序修复(§0.3 任务链移回 §0.2 之后,顺序恢复 0.1→0.5);② **`core.event.DomainEvent` 口径更正**——它无类级 `@Deprecated`、不在 migration §3.7 退役清单,是与 `IntegrationEvent` 同族的 P3-1a 红线保留基类,此前 §0.5 误列为删除集类型;补入 §0.1 红线表,其 19 处引用迁移降级为「可选统一,SR-0 裁决是否纳入 SR-1」,仅 implements 子句连锁(SR-3a)为必需。
> 修订:r10(2026-07-18)--**SR-0 裁决冻结(ADR-0007 Accepted)**:① 版本窗口定 2.2 破坏性(SR-0+SR-1 现行 / SR-2+ 等 2.1 GA,基线最终 2.1 tip);② 外部消费者调查确认无(无 distributionManagement/发布流水线);③ `ReceivedEventRepository` 永久留红线,不立项 SPI ADR(§0.1);④ `OutboxEventEntity.getEventType()` 留至 3.0(§0.1/§0.4);⑤ `DomainEvent` 19 引用不纳入 SR-1(§0.5);⑥ §0.4 全量重盘(`grep -rn '@Deprecated' orion-*/src/main` = 61，r11 更正)补 5 项新发现(`exists` L54/`DomainEventBus.publish` L18/`OutboxRowFixtures.preparedRow` L28/`query-jpa` `ReadDb`+`QueryDslHelper` 类级),`OrionHandlerBeanDefinitionRegistrar` L51 勘误为代码分支非注解;⑦ §0.5 计数列改标 import-only + FQN 引用归任务描述,`ShimInterfaceCompatTest` 补入 shim 测试删除清单;⑧ migration §3.7 `ReceivedEventRepository` 口径修订(移出别名集群)。
> 修订:r12(2026-07-18)--**SR-1 执行勘误 §0.5 计数**:SR-1 实施时核实,§0.5 表中 `DomainEventHandler`(4)、`Command`/`CommandHandler`(各 3 import) 计数系 Agent A 误报--example 处理器/命令处理器 pre-SR-1 已迁 `com.orion.event.core.domain.DomainEventHandler` / `com.orion.api.{command,annotation}.*`(P3-1a 类型合并期间),SR-1 实际无可迁旧 import(0)。§0.5 该三类型计数更正为 0(SR-1 N/A),仅 `Subscribe` 2 非载体 import 迁移 + 1 载体留 SR-3b。SR-1 实迁 15 文件(EntityId 6 + event.bus 6 非载体 + Subscribe 2 import + @Subscribe 2 FQN)。
> 修订:r13(2026-07-18)--**r12 撤销（本身错误）**:r12 称 DomainEventHandler/Command/CommandHandler「实际 0、example pre-SR-1 已迁」系 SR-1 执行时 `orion-*/src` glob 未递归进 `orion-example/example-*/src` 的误判（仅核到 OrderPayCmdHandler 单例已迁）。review 复核发现 11 处旧 import 实存于 orion-example（OrderId/EntityId 1 + 4 DomainEventHandler + 3 Command + 3 CommandHandler），SR-1 review followup #1 已迁 + 补源码扫描守卫 `ShimImportMigrationGuardTest`（RED：8 违例文件 -> GREEN）。§0.5 DomainEventHandler=4 / Command=3 / CommandHandler=3 计数恢复有效（非 0）。SR-1 实迁 15+8=23 迁移文件（+1 守卫文件）。
> 修订:r11(2026-07-18)--**SR-0 review followup #1 修正**:[P0] SR-3a->SR-3b 编译断链闭合--引用 SR-3a 删除集 event/bus 类型的测试(`ShimInterfaceCompatTest`/`RedisEventBusTopicResolver{Standalone,StarterCore,Stub}IT`/`EventTypeShimCompatTest` 剩余)前置到 SR-3a 迁移或删除,SR-3b 仅留 legacy @Subscribe 语义部分(`LegacyCoreSubscribeEvent`/`TopicResolverTest` 不引用 SR-3a 删除集);[P1] §0.4 全量 @Deprecated 计数更正 65->61(精确过滤口径见 ADR §2.3,排除注释 + 2 行 @SuppressWarnings 假阳);migration §3.6 getEventType 退役版本 2.x->留至 3.0(对齐 ADR §3.4);DomainEvent §0.5/§SR-1 口径回填「SR-0 已裁决不纳入 SR-1」;阶段状态统一「SR-1 可启动,SR-2+ 受 2.1 GA 门禁」(09-2.x line5/113 + 09-execution-plan 导航 line19);[P2] 验收记录 OutboxEventRepository->OutboxEventEntity 笔误。
> 修订:r14(2026-07-26)--**M0 合流后 §0.5 重扫**:SR-1 从 C0 分叉后，C 链新增 `ProjectionFidelityIT` 与 `projection/TestAggregateId` 两处 `core.domain.EntityId` 非载体 import；`ShimImportMigrationGuardTest` 先 RED（2 文件）后迁 `api.domain.EntityId` GREEN。当前 EntityId 盘点更新为 **8 import + 1 同包边界**。同时澄清「归零」仅指 SR-1 范围的非载体调用方；§0.5 明列的兼容载体及其后续删除集仍由 SR-3a/SR-3b 销账，不把预期保留项误报为 SR-2 阻塞。
> 修订:r15(2026-07-27)--**SR-2 执行回写**:① 状态翻「SR-0/SR-1/SR-2 已验收,SR-3a 可启动」(2.1.0 定版 + 主干 2.2.0-SNAPSHOT,GA 门禁解除);② §SR-2 ③ 勘误——`orion-lock-redis`/`orion-event-bus-redis`/`orion-event-bus-inmemory` 的 IT test 依赖 P1-6 拆分时已直接声明,旧壳依赖纯冗余,本任务只删不加;③ §SR-2 ⑤ 用例数 7->8(2.1-C2 新增 `projectionJpaOnlyAllowedDeps`,口径=删 2 个 infra 专属、其余全留);④ 影响文件补 `ArchitectureRules`(删 `INFRASTRUCTURE_RESIDUAL_ALLOWED_PACKAGES` + `infrastructureOnlyEventBusResidual()`)与 `ShimImportMigrationGuardTest`(载体白名单摘 `SimpleEventBusManager.java`);⑤ 新增源码扫描守卫 `ShellModuleRetirementGuardTest` 承载验收标准①(ArchUnit 对已退役模块恒绿,不可用作守卫)。
> 修订:r16(2026-07-27)--**SR-2 review followup #1**:① §SR-4b 范围② 补 owner——`project-architecture-review-2.1.md` §3/§4/§6 与 `migration/2.0-ga-config-reference.md` §CI 守卫表(此前无任务认领的失效面,均引用已删/已更名的壳守卫类);② 验收标准① 的「两 artifactId 零命中」以**明文词边界**为口径(标签形式抓不到 javadoc / pom `<description>` 的悬空提及,后者会成为 SR-3a 判断旧构造器调用方的错误输入);③ SR-2 测试基线以同命令实测记账:pre-SR-2 全量 520 / integration-test 312 -> SR-2 后 517 / 310(SR-4b 基线重定的起算点)。
> 修订:r17(2026-07-28)--**SR-3a 执行回写**:① 11 个 core event/bus manifest shim 全删，活跃实现/装配/IT 改用 api、event-core 与 event.bus 端口；② 保留 `DomainEvent`、`IntegrationEvent`、data wrapper 与 `ReceivedEventRepository` 红线，仅摘 `core.event.Event` 三条依赖边；③ 新增源码退役守卫（manifest + 精确 FQN/字符串 + 同包简单名 + 三条边），先 RED 后 GREEN；P2-3 默认 invoker 行为和红线包装契约从旧 shim 测试独立保留；④ `PackageCycleTest` frozen 记录经 ArchUnit 官方 refreeze 自动收窄计数 58→56，随后关闭 refreeze 复验；⑤ 全量 `mvn clean install` exit=0，详见 [`acceptance/2x-sr3a-event-bus-shim-retirement.md`](./acceptance/2x-sr3a-event-bus-shim-retirement.md)。
> 修订:r18(2026-07-28)--**SR-3b 执行回写**:① 14 个 core lock/application/outbox manifest shim 原子删除，`orion-core → orion-outbox-core` shim-only 依赖同时摘除；② Logging/Validation/CommandLock 迁为直接 Filter（100/150/200），HandlerRegistry 与 registrar 仅识别 API handler 注解，`PipelineBehaviorRegistry` 仅保留 Filter 核心；③ legacy `core.@Subscribe` 反射和 SR-1 carrier fixture 删除，Redis/Kafka 继续使用 `resolved != null && !resolved.isEmpty()`；④ ArchUnit 官方 refreeze 将旧 cycle UUID 写为空、恢复 `freeze.refreeze=false`，随后 `PackageCycleTest` 改为直接 `beFreeOfCycles()`；⑤ 14-file guard RED→GREEN、真实 Redis/MySQL Testcontainers 与完整 `mvn clean install` 均 exit=0，详见 [`acceptance/2x-sr3b-lock-application-outbox-shim-retirement.md`](./acceptance/2x-sr3b-lock-application-outbox-shim-retirement.md)。
> 修订:r19(2026-07-28)--**SR-4a 扩展裁决**:用户确认不存在外部 `OutboxEventEntity` 实现及 `orion-query-jpa.{ReadDb,QueryDslHelper}` 内外部消费者；故 SR-4a 删除两处 `getEventType()` 契约、`OutboxEvent` 旧 override、两组 jpa/query-JPA 类及其专属测试/依赖边。`QuerydslWrapper` 与 `orion-query-jpa` 模块保留，`ReceivedEventRepository` 仍为永久红线；r10/r11 的旧保留判断由本裁决取代。
> 修订:r20(2026-07-29)--**SR-4c Query-JPA 模块退役扩展裁决（待执行）**:用户确认 `QuerydslWrapper` 与 `orion-query-jpa` artifact 均无内外部消费者；SR-4a 当日的模块保留范围为历史事实，SR-4c 将删除整个模块及其 reactor/BOM/starter/integration 边，并让 `orion-projection-jpa` 直接声明 `spring-boot-starter-data-jpa`。不新增 QueryDSL 替代品或兼容坐标；`ReceivedEventRepository` 仍为永久红线。
> 修订:r21(2026-07-29)--**SR-4c 执行回写**:保留 r20 作为批准当日的历史裁决；已删除整个 `orion-query-jpa` artifact 与 `QuerydslWrapper`，并销账 root/BOM/starter-JPA/projection-JPA/integration-test 专属 Maven 边。projection-JPA 已直接声明 `spring-boot-starter-data-jpa`；退役 guard 先 RED 后 GREEN，真实 projection Testcontainers 与一次完整 reactor `clean install` 均 exit=0。详见 [`acceptance/2x-sr4c-query-jpa-module-retirement.md`](./acceptance/2x-sr4c-query-jpa-module-retirement.md)；SR-4b 的基线重定与 5x 门禁仍未执行。
> 修订:r22(2026-07-29)--**SR-4b 终态拆分**:原 SR-4b 拆为 SR-4b-a（两项终态 API 删除、七项源码 deprecation manifest、文档对账、一次真实全 Reactor 基线）与 SR-4b-b（仅在冻结的 SR-4b-a commit 上重复同一门禁 5 次）。用户确认 `CheckpointedProjectionStore` 无外部实现或引用，纳入 SR-4b-a 删除且不留 shim；`OutboxRowFixtures.preparedRow(String)` 的 `forRemoval` 转发已删，`processingRow(String)` 为唯一 fixture API。r10 的 61 项为历史盘点，不再充当终态验收；终态仅允许七项精确 manifest，`ReceivedEventRepository#save(IntegrationEventData<?>)` / `#exists(String)` 仍为永久红线。
> 修订:r23(2026-07-29)--**SR-4b-b 执行回写**:仅在冻结 source SHA `f3d3277e8689fd348749c3f779846d805fce30bc` 上，以 SR-4b-a 的同一 JDK、Maven 本地仓库、Docker/Testcontainers 与完整 Reactor 参数连续执行 5 次；5/5 均 exit=0，且每轮 140 份 Surefire/Failsafe XML 都是全 Reactor `541 / 0 / 0 / 0`。候选 source/POM/test/manifest 未改变，任务只追加验收证据与状态，不做 API 或依赖变更。
> 修订:r24(2026-07-30)--**SR-4d 主线收口 / P2 review followup**:SR-4d 自 `631f97a` 分叉期间，`main` 已独立追加 SR-4b-b 的冻结 5× 证据；本次合并保留两条历史并将当前状态统一为全部已验收。SR-4b-b 只由 `f3d3277` 的五次 `541 / 0 / 0 / 0` 证明；SR-4d 的后续 `9ea44c9` 一次 `544 / 0 / 0 / 0` 结果不替代该门禁。

## 0. 定位与红线

**定位**:退役 P1-3/P1-4/P1-5/P1-6/P2-4 遗留的全部 `@Deprecated` 兼容壳(两个壳模块 + `orion-core` 别名集群 + jpa 转发壳),并消除 `core→outbox→core` ArchUnit frozen 包循环。**这是破坏性变更**,不得混入 2.1 additive 主线(Kafka K*、CQRS C*),须在独立的 2.x 破坏性版本窗口执行。

### 0.1 红线:不在本次退役范围

以下类型仍被运行时绑定或**没有替代物**,删除属于 SPI 收敛(另立 ADR),不属于壳退役:

> **历史边界说明（SR-4d 覆盖）**：下表保留 SR-0 / SR-4b-a 的裁决快照。SR-4d 已删除 core event-data
> 包装、converter/manager 与两个旧 ReceivedEventRepository 单参 default 方法；当前状态以本文件 SR-4d
> 任务和 ADR-0007 §8 为准。

| 类型 | 仓内非 core 模块 import 数 | 原因 |
| --- | --- | --- |
| `core.event.integration.IntegrationEvent` | 44 | `IntegrationHandler<E extends core.IntegrationEvent>` 类型绑定(D2 泄漏,ADR-0005 §2.7) |
| **`core.event.DomainEvent`**(r9 补) | 19 | 同族抽象基类:无类级 `@Deprecated`、不在 migration §3.7 退役清单,P3-1a 保留口径与 `IntegrationEvent` 一致;仅其 `implements ..., Event` 子句随 Event 删除连锁修改(SR-3a) |
| `core.outbox.OutboxEventEntity` / `OutboxEventFactory` | 12 | outbox-jpa 实体契约(P3-1a 保留 core 抽象基类) |
| `core.event.data.{EventData,DomainEventData,IntegrationEventData}` 包装家族 | 3+ | **历史：SR-4d 已删除**；活跃路由直接使用 api.event.data。 |
| `core.event.integration.IntegrationEventConverter` / `ConversionManager` | 3 | **历史：SR-4d 已删除**；未来 ExternalContractFilter 只能由 P3-3 独立设计。 |
| **`core.event.integration.ReceivedEventRepository`** | 多处(jpa/spring/starter/IT) | 宿主 SPI 保留；**SR-4d 已删除旧 `save` / `exists` 单参 default 方法**，只保留 consumer-aware 正式签名。 |

### 0.2 删除集 manifest(SR-0 产出终版)

红线之外、本次退役的**完整**对象集(SR-0 逐项复核后冻结为 manifest,各任务验收对照 manifest 而非模糊 grep):

- **壳模块**:`orion-redis`(9 类)、`orion-infrastructure`(3 类)。
- **core event/bus 别名**:`core.event.bus.{EventBus,DomainEventBus,IntegrationEventBus}`、`core.event.integration.{IntegrationEventConsumer,IntegrationEventTopicProvider,IntegrationEventTypeResolver}`、`core.event.{Event,EventProcessingStrategy,EventProcessingMode,DomainEventHandler}`、`core.event.domain.EventHandlerInvoker`。
- **core lock 别名**:`core.lock.{DistributedLock,LockAdapter}`、`core.exception.OrionLockException`。
- **core application 别名**:`core.application.{Command,Query,Request}`、`core.application.annotation.{CommandHandler,QueryHandler,Subscribe}`、`core.application.mediator.PipelineBehavior`、`core.domain.EntityId`。**注意(r3):`PipelineBehaviorRegistry` 不在整类删除集**——它是活跃核心实现(`addFilter`/`getFilters` 为现行 Filter 链,`MediatorAutoConfig` 装配并注入 `Mediator`),仅其 `@Deprecated` 成员 `addBehavior`/`getBehaviors` 入 §0.4 成员级清单。
- **core outbox 别名**(r2 补,原清单漏列;外部 import 均为 0):`core.outbox.{WorkerIdGenerator,DefaultWorkerIdGenerator,OutboxRepository}`。
- **jpa 转发壳**:`orion-jpa` 的 `extension.{ReadDb,QueryDslHelper}`。
- **SR-4a 已验收范围（2026-07-28，ADR-0007 §3.4/§3.6，r19）**:① `ReceivedEvent(IntegrationEventData)` 旧构造已删；② `OutboxEventEntity.getEventType()` 已删（`orion-core` 与 `orion-outbox-core` 两处声明及 `OutboxEvent` override，`getEventKind()` 成为唯一抽象契约）；③ `orion-jpa` 转发壳与 `orion-query-jpa.{ReadDb,QueryDslHelper}` 已删（用户确认无内外部消费者）。SR-4a 当日 `QuerydslWrapper` 与 `orion-query-jpa` 模块留存，`ReceivedEventRepository` 继续留红线。
- **SR-4c 已验收范围（2026-07-29，r20 裁决 / r21 执行）**:`QuerydslWrapper` 与整个 `orion-query-jpa` artifact 已删除；根 reactor、BOM、starter-JPA、projection-JPA、integration-test 的专属 Maven 边已销账，`orion-projection-jpa` 已直接声明 `spring-boot-starter-data-jpa`。没有提供替代查询抽象、兼容 jar 或迁移 shim；`ReceivedEventRepository` 及其两个旧单参 default 方法仍为永久红线。
- **SR-4b-a 终态 API 删除（2026-07-29，r22）**:`CheckpointedProjectionStore` 已按用户确认的零外部实现/引用范围纳入删除，不保留 `storeAndCheckpoint` rename shim；异步投影改以 `Projection#on(...)` 写读模型、`ProjectionCheckpointStore#checkpoint(...)` 提交位点。`OutboxRowFixtures.preparedRow(String)` 已删除，`processingRow(String)` 为唯一现行 fixture API。两项均为有意的 2.2 破坏性删除；`ReceivedEventRepository` 及其两个旧单参 default 方法不在此范围。

### 0.3 任务链

`SR-0`(裁决)与 `SR-1`(import 迁移,additive)**可并行**,两者都完成后才能进入 `SR-2 → SR-3a → SR-3b → SR-4a → SR-4c → SR-4b-a → SR-4b-b`。分支按 `refactor/2x-sr{N}-{kebab}` 命名,基线分支由 SR-0 裁决。

### 0.4 成员级 @Deprecated 裁决清单(r3 新增,SR-0 逐项裁决)

SR-4b-a 的终态扫描要求「剩余 `@Deprecated` 与保留 manifest 严格一致」,因此**方法/构造器级** deprecated 也须逐项裁决(删除 or 保留至下一窗口),不能只盘类级。以下为 2026-07-18 SR-0 的历史盘点冻结；其终态替代口径见 §0.4.1：

| 成员 | 位置 | 裁决（SR-0 冻结，SR-4a/SR-4c 扩展裁决见 ADR-0007 §3.4/§3.6/§3.6.1/§3.7/§3.8） |
| --- | --- | --- |
| `PipelineBehaviorRegistry.addBehavior/getBehaviors` | `orion-core` | **删**(SR-3b，旧 `PipelineBehavior` 兼容分支，宿主类保留) |
| `RedisStreamListener` 旧 4 参构造器 | `orion-event-bus-redis` L49 | **删**(SR-3a，参数类型 `IntegrationEventConsumer`/`Resolver` 为删除集) |
| `RedisStreamPendingRecoveryScheduler` 旧 6 参构造器 | `orion-event-bus-redis` L56 | **删**(SR-3a，含 `TopicProvider` 删除集类型) |
| `IntegrationEventHandlerInvoker` 旧单参构造器 | `orion-spring` L48 | **删**(SR-3a，摘 implements 时一并清) |
| `IntegrationEvent.generateTopic()` | `orion-core`(P3-1b 迁 `TopicResolver`) | **删**(SR-3b，宿主红线保留；随旧 `@Subscribe` 删清 L66 反射回退) |
| `ReceivedEventRepository` 旧单参 default 方法(`save` L35/`exists` L54) | `orion-core`(P2-7) | **留红线**(随 §0.1 宿主永久红线) |
| `ReceivedEvent(IntegrationEventData)` 旧构造 | `orion-jpa` | **删**(SR-4a，零仓内调用) |
| `OutboxEventEntity.getEventType()` 锚点 | `orion-core`/`orion-outbox-core` | **删**(SR-4a；用户确认无外部实现，`getEventKind()` 成为唯一抽象契约) |
| `OrionHandlerBeanDefinitionRegistrar` L51 旧 CommandHandler 分支 | `orion-spring` L51 | **代码分支清理**(SR-3b；**非 `@Deprecated` 注解**，L51 是 JavaDoc 标记的 FQN 识别分支) |
| `ReceivedEventRepository.exists(String)` L54（r10 新发现） | `orion-core` | **留红线**(随宿主，原表仅列 `save`) |
| `DomainEventBus.publish(oldMode,…)` L18（r10 新发现） | `orion-core` | **随类删**(SR-3a，宿主在删除集) |
| `OutboxRowFixtures.preparedRow(String)` L28（r10 新发现） | `orion-test-support-jpa` | **已删**(SR-4b-a，`forRemoval=true`，P0-3 遗留；`processingRow(String)` 为唯一现行 API) |
| `orion-query-jpa.ReadDb` 类级 L30（r10 新发现） | `orion-query-jpa` | **删**(SR-4a；用户确认无内外部消费者，见 §0.2 尾③) |
| `orion-query-jpa.QueryDslHelper` 类级 L16（r10 新发现） | `orion-query-jpa` | **删**(SR-4a；用户确认无内外部消费者，见 §0.2 尾③) |

> 本表非穷尽——SR-0 以 `grep -rn "@Deprecated" orion-*/src/main` 全量重盘为准,新增项补入本表后再冻结。该历史过程与 61 项计数保留为证据；SR-4b-a 的可执行终态验收只使用下一节的七项精确 manifest。

### 0.4.1 SR-4b-a 历史 `@Deprecated` manifest（r22；已由 SR-4d 覆盖）

`r10/r11` 记录的 **61** 项是 SR-0 当时的扫描快照，不是当前验收阈值。下列七项是 SR-4b-a
冻结候选上的历史 AST 期望；SR-4d 后，现行 AST 期望为零项，五个类型和两个旧单参方法也必须缺席：

| 源码相对路径 | 声明 | 保留理由 |
| --- | --- | --- |
| `orion-core/src/main/java/com/orion/core/event/data/DomainEventData.java` | `DomainEventData` | 同上 |
| `orion-core/src/main/java/com/orion/core/event/data/EventData.java` | `EventData` | API 数据包装兼容窗口仍有效 |
| `orion-core/src/main/java/com/orion/core/event/data/IntegrationEventData.java` | `IntegrationEventData` | 同上 |
| `orion-core/src/main/java/com/orion/core/event/integration/IntegrationEventConversionManager.java` | `IntegrationEventConversionManager` | starter 的 no-op 兼容装配仍须保留 |
| `orion-core/src/main/java/com/orion/core/event/integration/IntegrationEventConverter.java` | `IntegrationEventConverter` | 等待 ADR-0002 阶段三的 `ExternalContractFilter` |
| `orion-core/src/main/java/com/orion/core/event/integration/ReceivedEventRepository.java` | `ReceivedEventRepository#exists(String)` | 同上 |
| `orion-core/src/main/java/com/orion/core/event/integration/ReceivedEventRepository.java` | `ReceivedEventRepository#save(IntegrationEventData<?>)` | 永久红线 SPI 的旧单参 default 委托 |

这不是 `ReceivedEventRepository` SPI 收敛授权：历史表中的宿主接口仍保留，但表中两个旧单参
default 方法已由 SR-4d 删除；现行 SPI 只接受 consumerId + eventId 的明确调用。

### 0.5 删除集逐类型全仓引用扫描(r4 新增,SR-0 冻结前重跑)

「删除集类型 → 全仓生产/测试引用」逐类型扫描(2026-07-18)。**双口径(r6)+ manifest 精确模式(r7)**:除 `import <fqn>` 外须并跑全限定引用扫描,但**不可用宽正则** `com\.orion\.core\.(event|lock|application|domain|outbox)\.` 直接判「零命中」——它会命中 §0.1 红线保留类型(`IntegrationEvent`/`EventData`/`OutboxEventEntity`)、非删除集正常类型(`EventStore` 等)、以及 JavaDoc/注释,无法作可重复验收基准。改为**由 §0.2 删除集 manifest 逐类型生成精确 FQN 模式**,四路分离输出:(a) 删除集**编译引用**——**三子口径**:(a1) FQN 形式(`import` / FQN `implements`·`extends`·`<T extends>` / `@FQN(...)` 注解 / `FQN.class`),(a2) 反射外的字符串常量,(a3) **同包简单名(r8)**——精确 FQN 模式抓不到 `class DomainEvent implements Event` / `class AggregateRoot<ID extends EntityId>` 这类同包非限定引用,须按 §0.2 manifest 的简单类名在**该类型同包目录**内扫 `extends/implements/<... extends 简单名>`(或用 Java AST 解析类型引用),这是 r4/r5/r6 人工发现同包边的系统化补口;(b) 删除集**反射/字符串引用**(`Class.forName`、JPQL、配置字符串);(c) **红线保留类型**引用(预期非零,仅核对边界/成员未误删);(d) **注释/文档命中**(JavaDoc/`//`/md,预期非零,忽略)。**仅 (a)(b) 要求归零**——这才是 SR-2 前置闭合条件。

> **M0 口径澄清（r14）**：本阶段的「归零」仅指 SR-1 范围的**非载体** (a)(b) 命中；兼容语义载体和仍待删除的类型按表内归属留 SR-3a/SR-3b 销账，不能把这些预期命中误报为 SR-2 阻塞。

| 删除集类型 | 引用 | 活跃调用方(须迁,归属任务) |
| --- | --- | --- |
| `core.application.mediator.PipelineBehavior` | 7 | `LoggingBehavior`、`CommandLockBehavior`(core)、`ValidationBehavior`(spring)、`EventBusConfig`、`PipelineBehaviorRegistry.addBehavior`、`MediatorFilterChainTest`、`StarterCoreAutoConfigurationTest` → 迁为新 `Filter<Exchange>`(**SR-3b**) |
| `core.domain.EntityId` | 8 import + 1 同包边界 | `DomainRepository`、`DomainEventEnvelope`(core)、`BaseRepository`、`BaseRepositoryFactoryBean`(jpa)+ example/fixture + `ProjectionFidelityIT`/`projection/TestAggregateId`（r14 M0 重扫）→ 迁 `api.domain.EntityId`;**外加 `AggregateRoot<ID extends EntityId>` 同包泛型边界(r6,非 import)**,所有 `<ID extends EntityId>` 类形参一并切(**SR-1** additive 先行) |
| `core.event.DomainEvent` | 19 | **非删除集(r9 更正:红线保留基类,无 `@Deprecated`、不在 §3.7)**——列于此因两点:① 其 `implements ..., Event` 子句受 Event 删除连锁(**SR-3a** 仅改声明);② 19 处引用迁 `api.event.DomainEvent` 属**可选统一**(SR-0 已裁决不纳入 SR-1(仅 SR-3a implements 连锁必需)) |
| `core.event.bus.IntegrationEventBus` | 14 | 见 SR-1/SR-3a(含兼容载体) |
| `core.event.bus.DomainEventBus` | 5 | 生产/测试引用迁新端口(**SR-1**);`Fake*EventBus` 载体留 SR-3a |
| `core.event.DomainEventHandler` | 4(r13 恢复) | `Order{Cancelled,Completed,Created,Paid}EventHandler`(orion-example) -> 迁 `com.orion.event.core.domain.DomainEventHandler`(**SR-1** followup;r12 误判 0 已撤销) |
| `core.event.bus.EventBus` | 3 | 迁 event-core(**SR-1**) |
| `core.application.Command` / `annotation.CommandHandler` / `annotation.Subscribe` | Command 3 / CommandHandler 3 / Subscribe 2 非载体 import(+1 载体) + `@Subscribe` 全限定引用(r13 恢复 r12 误判) | 迁 `api.*`(**SR-1**);**旧 `@Subscribe` 全限定注解引用(r6,import 抓不到)**:普通 IT `RedisStreamFidelityIT:188`/`KafkaObservationSurfaceIT:128` → 改 `@com.orion.api.annotation.Subscribe`(**SR-1**);载体反射 `IntegrationEvent:66`/`TopicRegistry:222` 随注解删除清理旧分支(**SR-3b**);`LegacyCoreSubscribeEvent` + `TopicResolverTest`/`RedisEventBusTopicResolver*IT` legacy 语义测试组 → SR-3b 处置(见下) |
| `core.event.Event` | 2 import + 3 同包依赖 | **删除集,但依赖链未闭合**:① `DomainEvent implements ..., Event`(r4);② `IntegrationEvent` L4 import + L24 `implements api.IntegrationEvent, Event`→改仅实现 `api.event.IntegrationEvent`(**SR-3a**);③ 红线保留的 `EventData` L10 `<T extends core.event.Event>`→边界改 `api.event.Event`(**SR-3a**,红线类但泛型边界须改);删旧 Event 前三边全改否则编译失败 |
| `core.event.EventProcessingStrategy` | 2 | `Async/DirectEventProcessingStrategy`(**SR-3a**) |
| `core.event.integration.{IntegrationEventConsumer,IntegrationEventTypeResolver}` | 各 2 | `IntegrationEventHandlerInvoker`/`TopicRegistry` 兼容载体(**SR-3a** 摘 implements) |
| `core.event.domain.EventHandlerInvoker` | 1 | `CoreEventConfig`(**SR-3a**) |
| `core.event.integration.IntegrationEventTopicProvider` | 1 | `TopicRegistry` 载体(**SR-3a**) |
| `core.lock.{DistributedLock,LockAdapter}`、`core.exception.OrionLockException`、`core.application.{Query,Request}`、`annotation.QueryHandler`、`core.event.EventProcessingMode`、`core.outbox.{WorkerIdGenerator,DefaultWorkerIdGenerator,OutboxRepository}` | 0 | 无活跃调用方,可直接删(SR-3a/3b) |

**兼容语义载体清单(随旧接口删除同步摘 implements/迁移,不在 SR-1 迁移)**:
- `RedisEventBus implements core.event.bus.IntegrationEventBus`(SR-3a)
- `TopicRegistry implements core.event.integration.{IntegrationEventTopicProvider,IntegrationEventTypeResolver}`(SR-3a)
- `IntegrationEventHandlerInvoker implements core.event.integration.IntegrationEventConsumer`(SR-3a)
- `FakeDomainEventBus` / `FakeIntegrationEventBus`(orion-test-support-core)实现旧 bus 接口(SR-3a,连带 `Fake*EventBusTest`)
- `IntegrationEvent` / `TopicRegistry` 反射读取旧 `@Subscribe`(SR-3b,随注解迁移)
- `StarterAllAggregationShellIT` 旧类型注入断言(SR-3a)
- `ExternalApiIntegrationEventIT`(orion-integration-test)L32 `@Autowired IntegrationEventBus` 旧接口注入 + L81 旧类型断言(GA-4 ②(c),SR-3a 改注入新接口或删旧兼容断言)

> **SR-2 前置门**:上表引用 > 0 的类型,其非载体调用方须在 SR-1 迁完、载体在 SR-3a/3b 销账;SR-0 冻结 manifest 前用本节脚本重跑一次,数字有变即更新本表。
>
> **r10 复核(ADR-0007 §2.2)**:SR-0 已重跑四路扫描,**无 2.1 C* 回归**(C0 rebase 到 K6 未新增删除集引用)。上表计数列为 **import-only**;9 类(`IntegrationEventBus`/`DomainEventBus`/`EventBus`/`CommandHandler`/`QueryHandler`/`IntegrationEventConsumer`/`IntegrationEventTypeResolver`/`EventHandlerInvoker`/`IntegrationEventTopicProvider`)另有 FQN 形式编译引用(`.class`/FQN `implements`,见 SR-1/SR-3a/SR-3b 影响文件),冻结口径=「import 计数 + FQN 引用归任务描述」。`ShimInterfaceCompatTest`(`orion-integration-test/.../arch/`,6 处 FQN 引用)SR-3a 删除(r11 前置,与 `EventTypeShimCompatTest` 同处置)。

---

## SR-0 · 退役裁决与外部消费者确认(非编码)

- **范围**:① 外部消费者调查——**同时覆盖旧坐标/旧包**(`orion-redis`、`orion-infrastructure` artifactId;`com.orion.redis.*`、`com.orion.infrastructure.*`、§0.2 别名包)**与仍供外部使用的新坐标**(`com.orion.query.jpa.{ReadDb,QueryDslHelper}` 等 P1-5 保留项);② 裁决退役承载版本(独立 2.2 破坏性版本 vs 并入 3.0)与基线分支;③ 裁决 §0.2 末条三项去留;④ 冻结 §0.2 删除集 manifest(逐项 grep 复核届时代码事实,2.1 C* 链可能新增引用)与 §0.1 保留 manifest(精确到类型/方法/构造器),**并逐项裁决 §0.4 成员级 `@Deprecated` 清单**(以 `grep -rn "@Deprecated" orion-*/src/main` 全量重盘补全);⑤ 修订 `migration/2.0-ga-upgrade.md` §3.7 中 `ReceivedEventRepository` 的错误口径;⑥ 结论以 ADR(Accepted)落档,`ReceivedEventRepository` SPI 迁移是否立项、归哪个窗口,在 ADR 中一并裁决(不裁决则永久留红线)。
- **影响文件**:`doc/project-refactor-plan/adr/000X-shim-retirement.md`(新增);本文件(回填裁决与 manifest 终版);`migration/2.0-ga-upgrade.md` §3.7。
- **验收标准**:① ADR Accepted,含消费者调查结论(新旧坐标双向)、版本窗口、三项去留裁决、ReceivedEventRepository 处置;② 删除/保留双 manifest 冻结且逐条附 grep 证据,**§0.4 成员级清单逐项标注删除/保留**;③ 本文件状态翻为「已裁决,SR-1 可启动;SR-2+ 受 2.1 GA 门禁」。
- **依赖**:无(与 SR-1、2.1 C* 均可并行)。
- **引用**:ADR-0005 §2.7 · `2.0-ga-upgrade.md` §3.7 · `project-architecture-review-2.1.md` §5-D2。

## SR-1 · 仓内旧 import 迁移(additive,零删除,排除兼容语义载体)

- **范围**:把仓内对 §0.2 别名的 import 切到新包,使后续删除接近纯删文件。当前盘点见 §0.5 逐类型表;**SR-1 迁移「非载体活跃调用方」**——重点批次:① `core.domain.EntityId`(8 import + `AggregateRoot<ID extends EntityId>` 同包泛型边界，r14 含 C 链 `ProjectionFidelityIT`/`projection/TestAggregateId`)→ `api.domain.EntityId`,须核对所有 `<ID extends EntityId>` 类形参不破裂;② `core.event.DomainEvent` 的 19 处引用 → `api.event.DomainEvent`(**r9 更正:该基类是红线保留类型,SR-0 已裁决不纳入 SR-1(仅 SR-3a implements 连锁必需)**;基类自身 implements 子句的连锁改动留 SR-3a);③ `core.event.bus.{EventBus,DomainEventBus,IntegrationEventBus}`、`core.event.DomainEventHandler`、`core.application.{Command,annotation.CommandHandler,annotation.Subscribe}` 的普通引用;④ **旧 `@Subscribe` 全限定注解引用(r6)**:普通 IT `RedisStreamFidelityIT:188`、`KafkaObservationSurfaceIT:128` 的 `@com.orion.core.application.annotation.Subscribe` 改 `@com.orion.api.annotation.Subscribe`。**排除以下兼容语义载体(见 §0.5 载体清单)——迁移即破坏运行时兼容,留 SR-3a/3b**:`RedisEventBus`/`TopicRegistry`/`IntegrationEventHandlerInvoker` 双接口实现与反射读取点、`Fake*EventBus`、`LegacyCoreSubscribeEvent` legacy 测试组、兼容 IT、shim 守卫测试、壳类自身。
- **影响文件**:含旧 import 的 Java 文件(以 §0.5 表清点结果为准,排除载体清单),分布于 `orion-core`(`DomainRepository`/`DomainEventEnvelope`/`AggregateRoot.java` 泛型边界)/ `orion-jpa`(`BaseRepository`/`BaseRepositoryFactoryBean`)/ `orion-spring` / `orion-spring-boot-starter-*` / `orion-outbox-jpa` / `orion-test-support-*` / `orion-integration-test`(含 `RedisStreamFidelityIT`/`KafkaObservationSurfaceIT` 的 `@Subscribe` 全限定注解)/ `orion-example`(含 fixture 与泛型边界处)。
- **验收标准**:① 迁移后,仓内旧 import **与旧 `@Subscribe` 全限定注解**仅剩「§0.5 兼容语义载体清单」内的文件(白名单随验收 md 落档,SR-3a/3b 按单销账);② `EntityId`(含 `AggregateRoot<ID extends EntityId>` 边界)/`DomainEvent` 迁移后泛型边界不破裂,`orion-core`/`orion-jpa` 编译通过;③ `ShimInterfaceCompatTest` / `EventTypeShimCompatTest` / `StarterAllAggregationShellIT` / `RedisStreamFidelityIT` / `KafkaObservationSurfaceIT` 全绿(前三兼容语义未动,后二注解迁移后回归);④ 全量 reactor `mvn clean install` 零红,无生产行为变更。
- **依赖**:无硬依赖(与 SR-0 并行;先于 SR-2)。
- **引用**:`2.0-ga-upgrade.md` §退役动作清单第 1 条 · `ga-4-release.md` ②(b) 设计偏差①。

## SR-2 · 退役 orion-redis / orion-infrastructure 壳模块  ✅ 已验收(`223b195` + review followup #1,见 [`acceptance/2x-sr2-shell-module-retirement.md`](./acceptance/2x-sr2-shell-module-retirement.md))

- **范围**:整模块删除 `orion-redis`(含 `AutoConfiguration.imports`)与 `orion-infrastructure`,及构建接线与守卫:① root `pom.xml` `<modules>` 摘除两行;② `orion-bom` 摘除两坐标;③ `orion-integration-test/pom.xml` 摘除两依赖(**r15 勘误**:`orion-lock-redis`/`orion-event-bus-redis`/`orion-event-bus-inmemory` 的 test 依赖 P1-6 时已直接声明,旧壳依赖纯冗余聚合,故只删不加,P0-6 锁 IT 的 Redisson 由既有 `orion-lock-redis` 承载);④ 清理 `ExampleBootstrapIT` / `EventE2EPublishChainIT` / `CommandToAfterCommitLatencyBenchmark` 中对 `OrionRedisAutoConfig` 的 exclude 项与「上下文无 `com.orion.redis.*` bean」反向断言;⑤ **测试拆分而非整删(r2 修订)**:`ShellModulesBoundaryTest` 整删(纯壳形态守卫);`InfrastructureSplitBoundaryTest` **只删** `infrastructureOnlyEventBusResidualDeps` / `infrastructureOnlyEventBusResidualClasses` 两个 infra 专属用例,其余用例(query-mongo/query-jpa/projection-jpa/inmemory/lock-redis/bus-redis/bus-kafka/spring 边界)是长期模块边界守卫,**保留**并把类名/DisplayName 更名为 `AdapterModulesBoundaryTest`(P1-4 split 语境已消失)。**r15 勘误**:成文时为 7 个,2.1-C2 新增 `projectionJpaOnlyAllowedDeps` 后为 **8 个**(口径 = 删 2 个 infra 专属、其余全留)。
- **影响文件**:`orion-redis/**`(删)、`orion-infrastructure/**`(删)、root `pom.xml`、`orion-bom/pom.xml`、`orion-integration-test/pom.xml`、3 个 IT/Benchmark、`ShellModulesBoundaryTest`(删)、`InfrastructureSplitBoundaryTest`(拆分更名)、**r15 补**:`ArchitectureRules.java`(删 `INFRASTRUCTURE_RESIDUAL_ALLOWED_PACKAGES` 与 `infrastructureOnlyEventBusResidual()`,唯一调用方随用例删)、`ShimImportMigrationGuardTest.java`(载体白名单摘 `SimpleEventBusManager.java`)、`OrionEventBusRedisAutoConfig.java`(`@Primary` javadoc 消歧对象已退役)、新增 `ShellModuleRetirementGuardTest.java`(源码/构建资源零命中守卫)。
- **验收标准**:① `orion-*/src/main` + 全部 `pom.xml` + `src/main/resources`(含 `AutoConfiguration.imports`)中 `com.orion.redis` / `com.orion.infrastructure` / 两 artifactId 零命中(**范围限代码与构建资源;doc/acceptance/migration 的历史记述不在扫描范围**,r2 修订);② 更名后的 `AdapterModulesBoundaryTest` 7 用例全绿;③ P0-6 锁 IT 在 `orion-lock-redis` 依赖下 Testcontainers 全绿;④ 全量 reactor `mvn clean install` 通过;⑤ `ExampleBootstrapIT` 无需 exclude 即绿。
- **依赖**:SR-0、SR-1。
- **引用**:`project-architecture-review-2.1.md` §2 壳行 · `2.0-ga-upgrade.md` §3.7 第 1 条。

## SR-3a · core event/bus 别名退役 + 活跃调用方迁移 + 双接口兼容路径摘除  ✅ 已验收（[`acceptance/2x-sr3a-event-bus-shim-retirement.md`](./acceptance/2x-sr3a-event-bus-shim-retirement.md)）

- **范围**:**非纯删除——删除旧类型前须先迁移活跃调用方 + 摘除全部兼容载体**。① **活跃调用方迁移**:`AsyncEventProcessingStrategy` / `DirectEventProcessingStrategy` 的 `import core.event.EventProcessingStrategy` 改新包;`CoreEventConfig` 的 `@Bean` 返回类型从 `core.event.domain.EventHandlerInvoker` 改新包;② **core.event.Event 依赖链连锁(r4+r5)**:删父接口 `core.event.Event` 前须同步改**三条边**——(a) `core.event.DomainEvent`(非壳真实基类)移除 `implements ..., Event` 的 `, Event` 子句;(b) `IntegrationEvent`(非壳真实基类)去掉 L4 `import core.event.Event` 并把 L24 `implements api.IntegrationEvent, Event` 改为**仅** `implements api.event.IntegrationEvent`;(c) 红线保留的 `EventData` L10 泛型边界 `<T extends core.event.Event>` 改为 `<T extends api.event.Event>`(该接口留存,仅改边界);连带核对 `DomainEventData`/`IntegrationEventData` 等数据包装类的 `<T extends Event>` 边界一并切 api;③ 删除 §0.2「core event/bus 别名」集群(`ReceivedEventRepository` 在红线,**不删**);④ **兼容载体摘 implements(r4 补全,不止 RedisEventBus)**:`RedisEventBus` 摘 `core.event.bus.IntegrationEventBus`、`TopicRegistry` 摘 `core.event.integration.{IntegrationEventTopicProvider,IntegrationEventTypeResolver}`、`IntegrationEventHandlerInvoker` 摘 `core.event.integration.IntegrationEventConsumer`、`FakeDomainEventBus`/`FakeIntegrationEventBus` 改实现新 bus 端口(连带 `Fake*EventBusTest`)——各类改指对应新端口;`StarterAllAggregationShellIT` 旧类型断言改新类型 + 破坏性版本回归说明;`ExternalApiIntegrationEventIT`(L32 `@Autowired IntegrationEventBus` 旧接口注入)改注入新接口或删旧兼容断言(r7);⑤ **EventTypeShimCompatTest 先拆后删**:第 91 行「P2-3 纯 api.DomainEvent 可经默认 invoker 派发」是行为回归测试,先迁独立 `DefaultInvokerDispatchIT` 保住 P2-3,其余 dual-extends 守卫用例随壳删;⑥ §0.5 四路扫描(三子口径编译引用含同包简单名 + 反射/字符串)。⑦ **SR-3a 编译闭合前置(r11)**:引用 SR-3a 删除集 event/bus 类型的测试须在本任务内迁移/删除,否则删旧接口后编译断链--`ShimInterfaceCompatTest` 整删;`RedisEventBusTopicResolver{Standalone,StarterCore,Stub}IT` 旧 `IntegrationEventBus` 注入前置处置(按 SR-0 裁决删或改纯新注解测试,旧 `@Subscribe` 语义部分留 SR-3b);`EventTypeShimCompatTest` 剩余 dual-extends 壳用例随壳删(SR-3a,非 SR-3b)。
- **影响文件**:`orion-core/.../event/**` manifest 壳类(删)、`core/event/DomainEvent.java`(改 implements 子句)、`core/event/integration/IntegrationEvent.java`(去 import + 改 implements)、`core/event/data/EventData.java`(改泛型边界,红线保留)、`core/event/data/{DomainEventData,IntegrationEventData}.java`(边界连带核对)、`AsyncEventProcessingStrategy.java` / `DirectEventProcessingStrategy.java`、`CoreEventConfig.java`、`RedisEventBus.java`、`orion-spring/.../TopicRegistry.java`、`orion-spring/.../IntegrationEventHandlerInvoker.java`、`orion-test-support-core/.../Fake{Domain,Integration}EventBus.java`(+ 对应 Test)、`StarterAllAggregationShellIT.java`、`ExternalApiIntegrationEventIT.java`(旧接口注入改造)、`EventTypeShimCompatTest.java`(拆分)、新增 `DefaultInvokerDispatchIT`;**r11 前置(引用 SR-3a 删除集类型的测试)**:`ShimInterfaceCompatTest.java`(删)、`RedisEventBusTopicResolver{Standalone,StarterCore,Stub}IT.java`(旧 `IntegrationEventBus` 注入前置处置)、`EventTypeShimCompatTest.java`(剩余壳用例随壳删)。
- **验收标准**:① manifest「event/bus 别名」逐项销账(文件不存在 + §0.5 四路扫描 (a)(b) 两路归零,(c) 红线保留类型核对边界未误删、(d) 注释命中忽略);② `core.event.Event` 三条依赖边(DomainEvent/IntegrationEvent implements + EventData 泛型边界)全改后 `orion-core` 编译通过,`EventData` 红线接口仍在但边界指 api;③ 活跃调用方与全部兼容载体改到新端口后 `orion-core`/`orion-spring`/`orion-test-support-core`/`starter-*` 编译通过;④ P2-3 默认 invoker 派发行为测试独立存在且绿;⑤ `RedisEventBus`/`TopicRegistry`/`Invoker`/`Fake*` 仅实现新端口,starter-redis 装配 IT + Fake 单测全绿;⑥ SR-1 载体白名单 event/bus 相关条目全销账 + 数据包装类回归绿;⑦ 全量 reactor 零红;⑧ **r11 编译闭合**:删旧 event/bus 别名后,引用删除集 event/bus 类型的测试(`ShimInterfaceCompatTest`/`RedisEventBusTopicResolver*IT`/`EventTypeShimCompatTest` 剩余)在本任务内迁移或删除,全量 reactor 编译通过(不留 SR-3b 断链)。
- **依赖**:SR-2。
- **引用**:`2.0-ga-upgrade.md` §3.7 第 2 条 · `ga-4-release.md` ②(b) · P2-3 行为回归。

## SR-3b · core lock/application/outbox 别名退役 + HandlerRegistry 注解迁移 + ArchUnit 收口  ✅ 已验收（[`acceptance/2x-sr3b-lock-application-outbox-shim-retirement.md`](./acceptance/2x-sr3b-lock-application-outbox-shim-retirement.md)）

- **完成事实（2026-07-28；2026-07-29 续记）**：14-file manifest 已由 `cea8268` 原子删除；直接 Filter/API handler/topic 迁移分别由 `c3bed17` / `ebd0775` 落地；SR-1 carrier 已归零，包循环已改为直接 ArchUnit 规则。真实 Redis/MySQL Testcontainers 与完整 reactor `clean install` 均为 exit=0。SR-4a 与 SR-4c 已验收；**历史快照（2026-07-29）**中仅 SR-4b 尚待执行。当前状态见 r23/r24：SR-4b-a、SR-4b-b 与 SR-4d 均已验收。

- **范围**:**含活跃调用方迁移**。① `HandlerRegistry` 通过 FQN 识别旧 `CommandHandler`/`QueryHandler` 注解(L34/L65 `isCommandHandler`/`isQueryHandler`)——删旧注解前先把识别逻辑切到新注解 FQN(旧路径识别分支同步移除),`OrionHandlerBeanDefinitionRegistrar` 旧路径分支(L51)一并清理;② **PipelineBehavior 活跃实现迁 Filter(r4 新增,7 引用)**:删 `core.application.mediator.PipelineBehavior` 前,先把仍直接实现旧接口的活跃生产类迁为新 `Filter<Exchange>`——`LoggingBehavior`、`CommandLockBehavior`(orion-core)、`ValidationBehavior`(orion-spring)、`EventBusConfig` 中的旧类型过滤逻辑(starter-core),并更新 `MediatorFilterChainTest` / `StarterCoreAutoConfigurationTest` 的 legacy 用例;③ 删除 §0.2「lock 别名」「application 别名」「outbox 别名」三集群(lock/outbox 外部 import 已为 0);④ `PipelineBehaviorRegistry` **仅删 `@Deprecated` 成员** `addBehavior`/`getBehaviors` 及 `PipelineBehavior` 兼容分支,**类保留**(`addFilter`/`getFilters`/`MediatorAutoConfig` 装配不动);⑤ **旧 `@Subscribe` 反射读取点与 legacy 测试组(r6)**:删旧注解时清理 `IntegrationEvent:66` 与 `TopicRegistry:222` 的 legacy `@Subscribe` 回退分支;`LegacyCoreSubscribeEvent`(专门验证旧 `core.@Subscribe` 语义的 fixture)及依赖它的 `TopicResolverTest`/`RedisEventBusTopicResolverStandaloneIT`/`RedisEventBusTopicResolverStarterCoreIT`——按 SR-0 裁决**删除**(旧语义随注解退役)或改造为纯新注解行为测试(保留 topic 解析回归);⑥ EventTypeShimCompatTest / ShimInterfaceCompatTest 已在 SR-3a 随壳删除(r11 前置,本任务不再处置);⑦ 解除 `core→outbox→core` frozen 循环,`PackageCycleTest` 无豁免全绿;⑧ enforcer / allow-list 收窄;⑨ §0.5 四路扫描(三子口径编译引用含同包简单名 + 反射/字符串)。
- **影响文件**:`orion-core/.../{lock,exception,application,domain,outbox}/**` manifest 壳类(删)、`orion-core/.../mediator/behavior/{LoggingBehavior,CommandLockBehavior}.java`、`orion-spring/.../mediator/behavior/ValidationBehavior.java`、`starter-core/.../EventBusConfig.java`(PipelineBehavior→Filter 迁移)、`PipelineBehaviorRegistry.java`(仅删 deprecated 成员)、`HandlerRegistry.java`(注解识别迁移)、`orion-spring/.../OrionHandlerBeanDefinitionRegistrar.java`、`core/event/integration/IntegrationEvent.java`(L66 反射读旧 `@Subscribe`)、`orion-spring/.../TopicRegistry.java`(L222 legacy `@Subscribe` 回退分支)、`orion-integration-test/.../event/LegacyCoreSubscribeEvent.java` + `TopicResolverTest`/`RedisEventBusTopicResolverStandaloneIT`/`RedisEventBusTopicResolverStarterCoreIT`(legacy @Subscribe 语义部分;旧 `IntegrationEventBus` 注入已 SR-3a 前置)、`Mediator`/`MediatorAutoConfig`(回归确认注入不变)、`MediatorFilterChainTest`/`StarterCoreAutoConfigurationTest`(legacy 用例更新)、`ShimInterfaceCompatTest`/`EventTypeShimCompatTest` 已移 SR-3a(r11)、`PackageCycleTest` frozen 配置、`ArchitectureRules.java`、相关 pom enforcer。
- **验收标准**:① manifest「lock/application/outbox 别名」逐项销账;② 三个 behavior 类 + EventBusConfig 迁 Filter 后,Mediator FilterChain 派发顺序/行为回归绿(`MediatorFilterChainTest` legacy 用例改写后仍覆盖锁/日志/校验横切);③ `PipelineBehaviorRegistry` 类仍在、`addFilter`/`getFilters` 及 Mediator 装配 IT 全绿(核心实现未误删);④ `HandlerRegistry` 仅识别新注解、命令/查询处理器注册回归绿;⑤ legacy `@Subscribe` 回退分支清理后 topic 解析回归绿(裁决保留则新注解版测试覆盖);⑥ §0.5 四路分离扫描的 (a) 删除集编译引用 + (b) 反射/字符串引用两路对旧 `@Subscribe`/lock/application/outbox 别名归零(红线保留类型与注释命中不计);⑦ `PackageCycleTest` 无 frozen 豁免全绿;⑧ allow-list/enforcer 收窄后全仓构建零红。
- **依赖**:SR-3a。
- **引用**:`2.0-ga-upgrade.md` §3.7 第 3~4 条、§194 frozen 循环注记。

## SR-4a · JPA shim 与 deprecated contract 退役  ✅ 已验收（[`acceptance/2x-sr4a-jpa-contract-retirement.md`](./acceptance/2x-sr4a-jpa-contract-retirement.md)）

- **历史范围（2026-07-28）**:① 删除 `orion-jpa` 的 `extension.{ReadDb,QueryDslHelper}` 转发壳及 `orion-query-jpa.{ReadDb,QueryDslHelper}` 实际 deprecated API；② 删除 `ReceivedEvent(IntegrationEventData)` 旧构造、两处 `OutboxEventEntity#getEventType()` 契约和 `OutboxEvent` 旧 override，使 `getEventKind()` 成为唯一抽象契约；③ 删除仅服务上述 API 的 `ReadDbJpaTest`、`Sample`、`persistence.xml`、外部实现兼容测试，以及 `orion-jpa → orion-query-jpa` shim-only 依赖、query-JPA 的 H2 测试依赖与 Enforcer allow-list；④ 当日不删除 `QuerydslWrapper`、`orion-query-jpa` 模块、`ReceivedEventRepository`、schema/Flyway 或 SR-4b 收口工作。
- **影响文件**:`orion-jpa/src/main/java/com/orion/jpa/extension/{ReadDb,QueryDslHelper}.java`、`orion-query-jpa/src/main/java/com/orion/query/jpa/{ReadDb,QueryDslHelper}.java`、其专属测试资源、`orion-jpa/.../entity/ReceivedEvent.java`、`orion-outbox-core`/`orion-core` 两处 `OutboxEventEntity`、`OutboxEvent`、`OutboxRowFixturesTest` 与两份 POM。
- **验收标准**:① 退役守卫先 RED 后 GREEN，精确 FQN 在活跃源码、资源和 POM 中归零；② `QuerydslWrapper` 回归与 `orion-query-jpa` 模块边界仍绿；③ received-event 持久化与 outbox mapper/test-support 回归绿；④ Testcontainers 目标集与全量 reactor 零红。
- **依赖**:SR-3b、SR-0(裁决项)。
- **引用**:`2.0-ga-upgrade.md` §3.6、§3.7 第 5 条。

## SR-4c · Query-JPA 模块退役  ✅ 已验收（[`acceptance/2x-sr4c-query-jpa-module-retirement.md`](./acceptance/2x-sr4c-query-jpa-module-retirement.md)）

- **完成范围**:① 已删除无内外部消费者的 `orion-query-jpa` artifact、`QuerydslWrapper` 及其专属测试，未新增替代查询抽象、兼容 jar 或迁移 shim；② 已同步删除根 reactor、BOM managed artifact/QueryDSL-only management、starter-JPA 与 integration-test 的模块依赖；③ `orion-projection-jpa` 已用直接 `spring-boot-starter-data-jpa` 取代原有传递依赖，并同步 Enforcer allow-list，保持 `JpaProjectionStore` / `OrionProjectionJpaAutoConfig` 的既有 JPA/Spring Boot 编译与运行边界；④ 已删除仅服务该模块的架构规则，API/core 对 `com.querydsl..` 的防回流禁带继续生效；⑤ 独立 retirement guard 已证明模块、POM 坐标、活跃 FQN 与 QueryDSL 管理项均不存在。
- **影响文件**:root `pom.xml`、`orion-bom/pom.xml`、`orion-query-jpa/{pom.xml,src/main/**,src/test/**}`、`orion-spring-boot-starter-jpa/pom.xml`、`orion-projection-jpa/pom.xml`、`orion-integration-test/pom.xml` 与 `arch/{ArchitectureRules,AdapterModulesBoundaryTest,ModuleBoundaryTest,JpaShimAndContractRetirementGuardTest,QueryJpaModuleRetirementGuardTest}.java`，以及 ADR/migration/acceptance 历史注记。
- **验收结果**:① 独立 module-retirement guard 已先 RED 后 GREEN，模块目录、三文件 manifest、root/BOM/consumer POM 边、活跃 `com.orion.query.jpa` FQN 和 QueryDSL-only management 均归零；② projection-JPA 已正向证明直接拥有 `spring-boot-starter-data-jpa`，projection store/auto-config 与 starter-JPA 回归绿；③ 更新后的 SR-4a guard 和 adapter/module boundary 守卫绿，API/core 防 QueryDSL 回流规则仍在；④ 真实 Testcontainers 目标集与完整 reactor `clean install` 零红；⑤ 历史 SR-4a 验收未改写，只追加 SR-4c supersession 注记。
- **依赖**:SR-4a、ADR-0007 §3.6.1（r20）。
- **引用**:[`../../docs/superpowers/specs/2026-07-29-sr-4c-query-jpa-module-retirement-design.md`](../../docs/superpowers/specs/2026-07-29-sr-4c-query-jpa-module-retirement-design.md) · `2.0-ga-upgrade.md` §3.7。

## SR-4b-a · 终态 API 删除 + 文档对账 + 一次全 Reactor 基线  ✅ 已验收

- **范围**:① 删除用户已确认无外部实现或引用的 `CheckpointedProjectionStore`，不保留 `storeAndCheckpoint` rename shim；异步投影以 `Projection#on(...)` 写读模型、`ProjectionCheckpointStore#checkpoint(...)` 持久化位点；② 删除 P0-3 遗留的 `OutboxRowFixtures.preparedRow(String)`，仅保留 `processingRow(String)`；③ 对 `orion-*/src/main` 建立七项精确 `@Deprecated` 源码 manifest guard，61 项历史盘点不再是终态阈值；④ 追加 migration、architecture review、ADR、导航与 acceptance 的终态对账，历史 2.0/2.1 快照及 SR-2~SR-4c 验收正文不改写；⑤ 用固定 JDK、Maven 本地仓库、Testcontainers 属性和全 Reactor 命令执行**一次**真实基线，记录 source SHA、Surefire XML 各模块/总数与测试删除账本。
- **影响文件**:`orion-projection-core/.../CheckpointedProjectionStore.java`、投影 SPI 叙述 Javadoc、`orion-test-support-jpa/.../OutboxRowFixtures.java`、`orion-integration-test/.../DeprecatedManifestRetirementGuardTest.java`、ADR-0006/0007、migration/architecture review/本清单/上级导航、`acceptance/2x-sr4b-a-terminal-manifest-baseline.md` 与 `acceptance/README.md`。
- **验收标准**:① 两项 API 不存在且不引入兼容别名；② 源码 AST 扫描与 §0.4.1 七项 manifest 双向相等，`ReceivedEventRepository#save(IntegrationEventData<?>)` / `#exists(String)` 仍在永久红线；③ 终态文档与当前源码一致、历史证据保持历史层；④ 精确全 Reactor Testcontainers 命令一次 exit=0，测试数、失败/错误/跳过数、环境和候选 SHA 落档。**一次基线不宣称 5x 稳定性。**
- **依赖**:SR-4c。
- **引用**:[`../../docs/superpowers/specs/2026-07-29-sr-4b-terminal-manifest-baseline-design.md`](../../docs/superpowers/specs/2026-07-29-sr-4b-terminal-manifest-baseline-design.md) · ADR-0007 §3.9 / §4.1。

## SR-4b-b · 冻结 SR-4b-a 候选的 5x 稳定性门禁  ✅ 已验收（5/5）

- **范围**:只在 SR-4b-a 验收记录冻结的 source SHA 上，使用同一 JDK、Maven 本地仓库、Testcontainers 属性和全 Reactor Maven 参数连续运行五次；逐次记录 SHA、总测试数、failures、errors、skipped、持续时间与结果。任何 source/POM/test/manifest 变更都会使候选失效，必须回到 SR-4b-a 重建一次基线；本任务不再做 API 删除、文档终态对账或基线重定。
- **验收结果**:冻结 `f3d3277e8689fd348749c3f779846d805fce30bc` 上 5/5 均 exit=0；每轮 Surefire/Failsafe XML 聚合为 140 份报告、全 Reactor `541 / 0 / 0 / 0`，候选内容未变化。
- **影响文件**:`acceptance/2x-sr4b-a-terminal-manifest-baseline.md` 的后续 5x 证据续记与 `acceptance/README.md` 状态；不修改候选源码、POM、测试或 manifest。
- **验收标准**:五次均为同一冻结 SHA、总测试数相同、failures/errors/skipped 全为 0，且 5/5 exit=0；任一次失败、计数漂移或候选内容变化即不通过，不能以单次或部分成功关闭 SR-4b。
- **依赖**:SR-4b-a 的已记录一次基线、冻结 commit 和环境证据。
- **引用**:`acceptance/README.md` 2.1-K6 行（258 tests 历史基线）· SR-4b-a 验收记录。

---

## 依赖图

```mermaid
flowchart LR
    SR0[SR-0 裁决/ADR<br/>可与 SR-1 并行]
    SR1[SR-1 import 迁移<br/>additive · 排除兼容载体]
    SR0 --> SR2[SR-2 壳模块退役<br/>+ 边界测试拆分]
    SR1 --> SR2
    SR2 --> SR3a[SR-3a event/bus 别名<br/>+ 双接口摘除]
    SR3a --> SR3b[SR-3b lock/app/outbox 别名<br/>+ ArchUnit 收口]
    SR3b --> SR4a[SR-4a jpa 壳<br/>+ 裁决项落地]
    SR4a --> SR4c[SR-4c query-JPA 模块退役<br/>+ projection 直接 JPA 依赖]
    SR4c --> SR4ba[SR-4b-a 终态删除<br/>+ 文档对账 + 一次基线]
    SR4ba --> SR4bb[SR-4b-b 冻结候选<br/>+ 5x 稳定性门禁]
    SR0 -.裁决项.-> SR4a
```

> SR-0 与 SR-1 并行、互不依赖;SR-1 是唯一可在 2.1 窗口内先行落库的任务(零破坏)。SR-2 起必须落在 SR-0 裁决的破坏性版本窗口。

---

## SR-4d · 最终 Deprecated 契约退役 ✅ 已验收（2026-07-29）

### 当前状态覆盖

SR-4b-a 的七项精确 manifest、ReceivedEventRepository 两个旧单参 default 方法的永久红线，以及 converter
兼容窗口，均已被 SR-4d 的用户确认零消费者裁决覆盖。七项表和 SR-4b-a 的一次基线继续作为 631f97a
候选的历史事实；当前生产 Deprecated 预算为零。SR-4b-b 仍只适用于该冻结候选，并已在 `f3d3277` 上独立完成
5× `541 / 0 / 0 / 0` 稳定性门禁；SR-4d 的 `9ea44c9` 一次 `544 / 0 / 0 / 0` 结果不替代该证据。

### 范围

删除三项 core event-data 包装契约、IntegrationEventConverter、IntegrationEventConversionManager 与
ReceivedEventRepository 的两个旧单参 default 方法。所有活跃包装使用点迁至 api.event.data；
DomainEventBatchProcessor 收敛为只写领域 Outbox 并发布领域事务事件。不提供 ExternalContractFilter、
converter rename shim、空 Bean 或 schema 改造。

### 影响文件

涉及 core/JPA/Spring/Outbox 的 event-data 使用点、ReceivedEventRepository、CoreEventConfig、
OrionJpaStarterAutoConfig、DomainEventBatchProcessor 及其 starter/E2E/架构守卫测试；当前状态文档见
ADR-0007、ADR-0002、ADR-0004、迁移/配置/架构评审和 SR-4d acceptance。

### 验收标准

1. 活跃生产源码 AST 不含任何 Deprecated；五个已删类型的源码/FQN 与两个旧仓储签名均缺席。
2. API 数据包装路由、领域 Outbox/事务发布、consumer-aware 幂等和 starter 装配均有 GREEN 回归。
3. 自动 domain-to-integration 转换不再存在；直接集成事件路径、数据库 schema 与 consumer-id 语义不变。
4. SR-4b-a 历史证据不改写；SR-4b-b 的完成状态仅由其 `f3d3277` 冻结候选上的独立 5× 记录证明，SR-4d 结果不替代该记录。

### 依赖

以 SR-4b-a 的 631f97a 冻结基线为历史前置；SR-4d 是后续独立破坏性任务，不复用也不改变 SR-4b-b 的
5× 候选；该候选已在 `f3d3277` 上由其独立验收记录关闭。

### 引用

[SR-4d 设计](../../docs/superpowers/specs/2026-07-29-sr-4d-final-deprecation-retirement-design.md) ·
[SR-4d 计划](../../docs/superpowers/plans/2026-07-29-sr-4d-final-deprecation-retirement.md) ·
[ADR-0007](./adr/0007-shim-retirement.md) §8 ·
[SR-4b-a 历史基线](./acceptance/2x-sr4b-a-terminal-manifest-baseline.md)。
