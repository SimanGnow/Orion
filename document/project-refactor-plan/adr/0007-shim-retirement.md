# ADR-0007 · @Deprecated 兼容壳整批退役（2.x 破坏性窗口裁决）

> 状态：**已接受（Accepted）** · 起草日期：2026-07-18 · 阶段：2.x 破坏性版本（与 2.1 additive 主线隔离）
> 前置 ADR：[ADR-0002](./0002-unified-event-bus-design.md)（起草时 Proposed，现由 ADR-0008 替代）· [ADR-0004](./0004-event-type-hierarchy-merge.md)（受控类型合并）· [ADR-0005](./0005-kafka-event-bus-adapter.md)（Kafka adapter）· [ADR-0006](./0006-cqrs-projection-abstraction.md)（CQRS 投影）
> 驱动任务：[`../09-execution-plan-2.x-shim-retirement.md`](../09-execution-plan-2.x-shim-retirement.md) SR-0 ~ SR-4b-a / SR-4b-b（含 SR-4c 前置任务）
> 驱动文档：[`../migration/2.0-ga-upgrade.md`](../migration/2.0-ga-upgrade.md) §3.7（退役动作清单）· [`../../project-architecture-review-2.1.md`](../../project-architecture-review-2.1.md) §5

> **2026-07-31 后续覆盖**：[ADR-0008](./0008-unified-event-model-and-bus.md) 继承零
> `@Deprecated` 终态，并在独立 2.3 破坏性窗口打开消费类型边界。owner 已确认无外部
> `ReceivedEventRepository` 实现者；U4 将 `save(IntegrationEventData<?>, consumerId)` 改为中性
> `save(EventData<? extends DomainEvent>, consumerId)`，U5 删除 Integration 数据/消费契约，不留 shim。
> 本 ADR 的 SR 扫描与退役历史不倒写；其中“repository 宿主签名永久红线”仅由 ADR-0008 明确覆盖。

本 ADR 是 **SR-0 非编码任务**，目的：把 2.x 壳退役的**承载版本窗口、SR 链基线、外部消费者确认、删除/保留双 manifest 冻结、§0.4 成员级 `@Deprecated` 逐项裁决、`ReceivedEventRepository` SPI 处置**写死，作为 SR-1 ~ SR-4b-a / SR-4b-b（含 SR-4c）编码任务的范围基线。一旦接受，后续任务不得在未另起 ADR 的情况下扩大到「SPI 收敛迁移」「破坏性总线合并」「读侧另造查询抽象」--这三项分别归 `ReceivedEventRepository` 未来 SPI ADR、[ADR-0002](./0002-unified-event-bus-design.md) §4 阶段三/四、既有 `Query`/`QueryHandler` 面。

> 本 ADR 是 2.x 计划的 brainstorming 门输出。计划文件（r11 任务拆解）本身**不是已批准设计**；经本 ADR 裁决冻结后，状态翻为「已裁决，SR-1 可启动；SR-2+ 受 2.1 GA 门禁」。

---

## 1. 背景（Context）

退役 P1-3/P1-4/P1-5/P1-6/P2-4 遗留的全部 `@Deprecated` 兼容壳：两个壳模块（`orion-redis` 9 类、`orion-infrastructure` 3 类）+ `orion-core` 别名集群（event/bus/lock/application/domain/outbox）+ jpa 转发壳，并消除 `core -> outbox -> core` ArchUnit frozen 包循环。**这是破坏性变更**，不得混入 2.1 additive 主线（Kafka K*、CQRS C*），须在独立的 2.x 破坏性版本窗口执行。

## 2. 现状实证（2026-07-18 SR-0 复核，HEAD `ed75b14`）

### 2.1 外部消费者调查

- 根 `pom.xml` **无 `distributionManagement`**（无外部发布仓库），`maven-deploy-plugin` 仅默认 pluginManagement 配置；**未发现 CI 发布流水线**（`.github/workflows` 无 deploy/publish）。
- 框架定位为内部技术验证（ADR-0005 §2.2 / ADR-0006 §1.1「当前无业务使用框架」）。
- [`migration/2.0-ga-upgrade.md`](../migration/2.0-ga-upgrade.md) §3 明确「`@Deprecated` 兼容壳退役 ❌ 不必须（2.x 删除）；2.0-GA 期间全部保留；2.x 升级时清理」。
- **结论：无外部消费者。2.2 破坏性窗口安全**--仅仓内 example/test 代码须随 SR-1 迁移，无外部下游破坏面。

### 2.2 §0.5 四路引用扫描重跑

- **无 2.1 C* 回归**：C0 rebase 到 K6（`ed75b14`）未对任何删除集类型新增引用，manifest 稳定。
- §0.5 计数列此前的口径是 **import-only**；9 类（`IntegrationEventBus`/`DomainEventBus`/`EventBus`/`CommandHandler`/`QueryHandler`/`IntegrationEventConsumer`/`IntegrationEventTypeResolver`/`EventHandlerInvoker`/`IntegrationEventTopicProvider`）另有 FQN 形式编译引用（`.class` / FQN `implements`），已分别归 SR-1/SR-3a/SR-3b 任务描述，计数列冻结时改标「import 计数」并附注。
- 新增 `ShimInterfaceCompatTest`（`orion-integration-test/.../arch/`，6 处 FQN 引用）补入 shim 测试删除清单，前置于 SR-3a 处置以保证删除旧 event/bus 类型后的编译闭合；与 `EventTypeShimCompatTest` 同处置。
- 5 个红线类型（`IntegrationEvent`/`EventData`/`DomainEvent`/`OutboxEventEntity`/`ReceivedEventRepository`）确认不在删除集，边界/成员未误触。

### 2.3 §0.4 全量 `@Deprecated` 重盘

`grep -rn '@Deprecated' orion-*/src/main` 共 **61** 个真实注解（精确过滤：`grep -rn '@Deprecated' orion-*/src/main | grep -E ':[0-9]+:\s*@Deprecated(\(|$|[[:space:]])'`；原始 81 行含 18 行注释/JavaDoc 假阳 + 2 行 `@SuppressWarnings("deprecation")` 注释提及 `@Deprecated` 的假阳）。§0.4 表经 r10 冻结 14 行（9 原始 + 5 新发现），原始 9 行中 **8 行为真注解**；第 9 行（`OrionHandlerBeanDefinitionRegistrar` L51）实为 JavaDoc 注释标记的旧 `CommandHandler` FQN 识别分支，**非 `@Deprecated` 注解**，归 SR-3b 代码分支清理。**5 项新发现**未在原 §0.4 表（见 §3.8）。

## 3. 裁决（Decision）

### 3.1 版本窗口与 SR 链基线

- **承载版本：2.2 破坏性 minor**。
- **SR-0 + SR-1 现行**于当前 2.1 tip（`refactor/2.1-c0-adr-0006-cqrs-projection` @ `ed75b14`，= K6 收口 + C0）：SR-0 为本 ADR（非编码），SR-1 为 additive import 迁移（零删除、2.1 窗口允许）。
- **SR-2 ~ SR-4a、SR-4c、SR-4b-a / SR-4b-b 破坏性变更**等 **2.1 GA**（CQRS C1~C6b 完成）后在**最终 2.1 tip** 上执行，落在 2.2 破坏性窗口。
- 与 C* 链并行不交织：2.x 分支基线含 2.1 祖先（必然），但破坏性变更不入 2.1 发行。

### 3.2 外部消费者

无（见 §2.1）。2.2 破坏性窗口无外部下游破坏面。

### 3.3 `ReceivedEventRepository` 处置

**永久留红线，2.x 不动；不立项 SPI 迁移 ADR。**

`core.event.integration.ReceivedEventRepository` 非壳（无类级 `@Deprecated`，`orion-event-core` 无对应新接口，属 SPI 收敛非壳退役）。宿主接口及其两个旧单参 default 方法（`save(IntegrationEventData)` L35、`exists(String)` L54，均 P2-7 `__default__` consumer 委托）一并留红线。未来如有真实需求再另起独立 SPI 迁移 ADR；不裁决则永久留红线。**最小化 2.x 范围，聚焦壳退役。**

### 3.4 `OutboxEventEntity.getEventType()` 兼容锚点

**SR-4a 删除。** 用户已确认不存在外部 `OutboxEventEntity` 实现；因此删除 `orion-outbox-core` 与 `orion-core` 两处 `getEventType()` 声明，以及 `OutboxEvent` 的旧 override。`getEventKind()` 变为两处接口唯一的抽象事件种类契约。该变更在 2.2 对旧方法调用方和外部实现均构成有意的源码/二进制不兼容；确认范围内无下游消费者，仓内测试改为验证 `getEventKind()`。

### 3.5 `core.event.DomainEvent` 19 处引用

**不纳入 SR-1。** `DomainEvent` 是 §0.1 红线保留基类（包 `com.orion.core.event` 不变），19 处调用方留在旧包无碍（类型不删）。SR-1 聚焦删除集别名迁移，红线类型调用方不动。**仅 SR-3a 的 `implements ..., Event` 子句连锁为必需**（随 `core.event.Event` 删除）。可选统一（迁 `api.event.DomainEvent`）日后另起 additive 任务。

### 3.6 §0.2 末三项裁决

| 项 | 裁决 | 落地任务 | 依据 |
| --- | --- | --- | --- |
| ① `ReceivedEvent(IntegrationEventData)` 旧构造 | **删** | SR-4a | 零仓内调用（`JpaReceivedEventRepository:25` 用 2 参新构造） |
| ② `OutboxEventEntity.getEventType()` 锚点 | **删** | SR-4a | 用户确认无外部实现；`getEventKind()` 成为唯一正式抽象 API，见 §3.4 |
| ③ `orion-query-jpa` 旧 API 与模块 | **SR-4a 已删旧 API；SR-4c 已删模块** | SR-4a / SR-4c | 用户确认无内外部消费者；SR-4a 已连同 `orion-jpa/extension` 转发壳删除 `ReadDb`/`QueryDslHelper`，SR-4c 已删除 `QuerydslWrapper` 与整个 artifact |

> 勘误：§0.2 尾③原措辞「deprecated 成员」不准确，实为**类级** `@Deprecated`（`ReadDb.java:30`、`QueryDslHelper.java:16`）。本 ADR 一并修订。

### 3.6.1 SR-4c Query-JPA 模块扩展裁决（2026-07-29，r20 历史裁决）

**裁决时（r20）：SR-4c 将删除。** 用户已确认 `QuerydslWrapper` 和 `com.orion:orion-query-jpa` 均无仓内或外部消费者；SR-4c 因而将删除整个 artifact，而不提供兼容 jar、替代查询抽象或迁移 shim。`orion-projection-jpa` 不使用 QueryDSL，但此前经该 artifact 偶然获得 JPA/Spring Boot 编译类路径；它将改为直接声明 `spring-boot-starter-data-jpa`，以保持既有投影 JPA 自动配置与持久化语义。删除 Maven 坐标和 `com.orion.query.jpa.*` FQN 是有意的 2.2 源码/二进制破坏；确认的零消费者范围覆盖该风险。

### 3.6.2 SR-4c 完成续记（2026-07-29）

SR-4c 已完成：整个 artifact、`QuerydslWrapper` 和专属测试已删除；root reactor、BOM、starter-JPA、projection-JPA 与 integration-test 的专属 Maven 边已销账，projection-JPA 已直接拥有 `spring-boot-starter-data-jpa`。独立 retirement guard 已先 RED 后 GREEN，真实 projection Testcontainers 与一次完整 reactor `clean install` 均 exit=0。该完成续记不改变 `ReceivedEventRepository` 及其两个旧单参 default 方法的永久红线，也不把一次全量结果提升为 SR-4b 的测试基线或 5x 门禁。见 [`acceptance/2x-sr4c-query-jpa-module-retirement.md`](../acceptance/2x-sr4c-query-jpa-module-retirement.md)。

### 3.7 §0.4 成员级 `@Deprecated` 逐项裁决

| 成员 | 裁决 | 落地任务 | 依据 |
| --- | --- | --- | --- |
| `PipelineBehaviorRegistry.addBehavior`/`getBehaviors` | 删（宿主类保留） | SR-3b | P2-2 -> `Filter`；`addFilter`/`getFilters` 为现行活跃实现 |
| `RedisStreamListener` 旧 4 参构造 | 删 | SR-3a | 参数类型 `IntegrationEventConsumer`/`IntegrationEventTypeResolver` 为删除集 |
| `RedisStreamPendingRecoveryScheduler` 旧 6 参构造 | 删 | SR-3a | 含 `IntegrationEventTopicProvider` 等删除集类型 |
| `IntegrationEventHandlerInvoker` 旧单参构造 | 删 | SR-3a | SR-3a 摘 `implements IntegrationEventConsumer` 时一并清 |
| `IntegrationEvent.generateTopic()` | 删（宿主红线保留） | SR-3b | 随旧 `@Subscribe` 注解删除，清 `IntegrationEvent:66` 反射回退分支 |
| `ReceivedEventRepository` 旧单参 default 方法（`save` L35 / `exists` L54） | 留红线 | - | 随 §3.3 宿主永久红线 |
| `ReceivedEvent(IntegrationEventData)` 旧构造 | 删 | SR-4a | 见 §3.6 ① |
| `OutboxEventEntity.getEventType()` 锚点 | 删 | SR-4a | 用户确认无外部实现；见 §3.4 |
| `OrionHandlerBeanDefinitionRegistrar` L51 旧 `CommandHandler` 分支 | 代码分支清理（非注解） | SR-3b | L51 是 JavaDoc 注释标记的 FQN 识别分支，非 `@Deprecated` |

### 3.8 §0.4 新发现（SR-0 全量重盘补入）

| 新发现 | 裁决 | 落地任务 | 依据 |
| --- | --- | --- | --- |
| `ReceivedEventRepository.exists(String)` L54 | 留红线 | - | 随 §3.3（第二个旧单参 default 方法，原 §0.4 仅列 `save`） |
| `DomainEventBus.publish(oldMode, …)` L18 | 随类删 | SR-3a | 宿主 `DomainEventBus` 在删除集，旧 `EventProcessingMode` 兼容重载随类消失 |
| `OutboxRowFixtures.preparedRow(String)` L28 | **已删** | SR-4b-a | `@Deprecated(forRemoval=true)`；P0-3 `PREPARED->PROCESSING` 重命名遗留已完成清理，`processingRow(String)` 为唯一现行 fixture API |
| `orion-query-jpa.ReadDb` 类级 L30 | 删 | SR-4a | 用户确认无内外部消费者；见 §3.6 ③ |
| `orion-query-jpa.QueryDslHelper` 类级 L16 | 删 | SR-4a | 用户确认无内外部消费者；见 §3.6 ③ |

### 3.9 SR-4b-a 两项终态 API 删除（2026-07-29）

**已裁决，由 SR-4b-a 删除。** 用户确认不存在 `CheckpointedProjectionStore` 的外部实现或引用；SR-4b-a 删除 `orion-projection-core` 的该类型，不保留 rename shim 或兼容别名。旧的 `storeAndCheckpoint(T, ProjectionCheckpoint)` 组合 SPI 退出：`Projection#on(...)` 负责读模型写入，`ProjectionCheckpointStore#checkpoint(...)` 负责位点持久化。该 2.2 契约删除不改变既有 JPA 同资源路径的事务闭合，也不改变 Mongo 等异构读模型的幂等 upsert / 重投收敛语义。

同一任务已删除 `OutboxRowFixtures.preparedRow(String)`；它是 P0-3 `PREPARED → PROCESSING` 重命名留下的 `@Deprecated(forRemoval = true)` 转发方法，仓内无调用。`processingRow(String)` 是唯一现行 fixture API。两项删除都不提供替代兼容入口。

## 4. manifest 冻结

§0.1 保留 manifest、§0.2 删除集 manifest、§0.4 成员级 manifest 经 SR-0 逐项 grep 复核冻结（证据见 §2 + 各任务验收时重扫）。**SR-2 前置门**：§0.5 四路扫描对删除集的 (a) 编译引用 + (b) 反射/字符串引用两路归零（红线保留类型 (c) 与注释 (d) 不计）；SR-2 freeze 前若 C* 链（C1~C6b）新增删除集引用，须重跑 §0.5 并更新本表。

**SR-4c 补充删除 manifest（2026-07-29，已完成）**：`orion-query-jpa/pom.xml`、`QuerydslWrapper.java` 与其专属测试，以及根 reactor、BOM、starter-JPA、projection-JPA、integration-test 中仅为该 artifact 存在的 Maven 边均已删除；`orion-projection-jpa` 已直接拥有 `spring-boot-starter-data-jpa`。该补充不改变 `ReceivedEventRepository` 及其两个旧单参 default 方法的永久红线。

### 4.1 SR-4b-a 历史 `@Deprecated` manifest（2026-07-29；已由 SR-4d 覆盖）

`§2.3` 的 **61** 是 `ed75b14` 上 2026-07-18 的 SR-0 历史盘点证据，保留该快照但**不再作为终态验收计数**。
下表是 SR-4b-a 冻结候选当时允许的七项真实注解；SR-4d 后，现行源码 AST 期望为空集：

| 源码相对路径 | 声明 | 保留理由 |
| --- | --- | --- |
| `orion-core/src/main/java/com/orion/core/event/data/DomainEventData.java` | `DomainEventData` | 同上 |
| `orion-core/src/main/java/com/orion/core/event/data/EventData.java` | `EventData` | API 数据包装兼容窗口仍有效 |
| `orion-core/src/main/java/com/orion/core/event/data/IntegrationEventData.java` | `IntegrationEventData` | 同上 |
| `orion-core/src/main/java/com/orion/core/event/integration/IntegrationEventConversionManager.java` | `IntegrationEventConversionManager` | starter 的 no-op 兼容装配仍须保留 |
| `orion-core/src/main/java/com/orion/core/event/integration/IntegrationEventConverter.java` | `IntegrationEventConverter` | 等待 ADR-0002 阶段三的 `ExternalContractFilter` |
| `orion-core/src/main/java/com/orion/core/event/integration/ReceivedEventRepository.java` | `ReceivedEventRepository#exists(String)` | 同上 |
| `orion-core/src/main/java/com/orion/core/event/integration/ReceivedEventRepository.java` | `ReceivedEventRepository#save(IntegrationEventData<?>)` | 永久红线 SPI 的旧单参 default 委托 |

该七项是 SR-4b-a 的唯一可执行 deprecation authority；`ReceivedEventRepository` 宿主接口及上述两个旧单参 default 方法继续遵守 §3.3 的永久红线，不能借由本 manifest 扩展为 SPI 收敛工作。

## 5. 后果（Consequences）

> **历史层说明**：本节中关于七项 manifest、converter 兼容期和两个旧单参 repository 方法永久红线的
> 表述，记录的是 SR-4d 之前的裁决。当前契约以 §8 为准。

- **2.2 破坏性版本**承载退役；SR-1 additive 先行（2.1 窗口），SR-2 ~ SR-4a、SR-4c、SR-4b-a / SR-4b-b 破坏性（2.1 GA 后）。
- `ReceivedEventRepository` 及其两个旧单参 default 方法仍是永久红线。SR-4a 已使 `getEventType()` 与两项 query-JPA 旧类退出删除例外；SR-4c 已使 `QuerydslWrapper` 与整个 `orion-query-jpa` artifact 退出构建图，并把 projection-JPA 的 JPA/Spring Boot 依赖显式化为直接 `spring-boot-starter-data-jpa`。
- SR-4b-a 删除 `CheckpointedProjectionStore` 并已完成 `OutboxRowFixtures.preparedRow(String)` 的删除；§4.1 的精确七项取代历史的 61 项扫描口径，多一即失败。
- [`migration/2.0-ga-upgrade.md`](../migration/2.0-ga-upgrade.md) §3.7 中 `ReceivedEventRepository` 的口径已修订：移出「别名集群」清单，标注为红线 SPI 类型（非壳退役对象）。
- SR-4b-a 负责终态文档对账与一次真实 Testcontainers 全 Reactor 基线；SR-4b-b 只能在冻结的 SR-4b-a commit 上以同一环境和命令执行 5x 门禁，不能把单次基线误称为稳定性结论。

## 6. 风险（Risks）

- **C* 链交织**：C1~C6b 在建，可能新增对删除集类型的引用 -> SR-2 freeze 前必须重跑 §0.5 四路扫描；2.x 分支基线为 `ed75b14`，2.1 GA 后 SR-2+ 须 rebase 到最终 2.1 tip。
- **有意契约破坏**：SR-4a 已在 2.2 删除 `getEventType()`，旧调用方和外部实现会源码/二进制失败。SR-4c 已删除 `com.orion:orion-query-jpa` 坐标与 `com.orion.query.jpa.QuerydslWrapper` FQN，旧依赖方同样会源码/二进制失败；用户确认无内外部消费者，且 projection-JPA 已改为直接 JPA starter 以维持原有运行边界。`ReceivedEventRepository` 仍为永久红线，不随本次变更收敛。
- **测试基线下降**：退役删除兼容测试，全量测试数从 K6 基线 258 下降 -> SR-4b-a 以一次真实全 Reactor 运行重定基线；随后只有 SR-4b-b 可在冻结候选上跑 5x 门禁并要求 5/5 零 flaky。

## 7. Refs

- 任务清单：[`../09-execution-plan-2.x-shim-retirement.md`](../09-execution-plan-2.x-shim-retirement.md)（SR-0 ~ SR-4b-a / SR-4b-b，含 SR-4c 前置任务）
- 迁移指南：[`../migration/2.0-ga-upgrade.md`](../migration/2.0-ga-upgrade.md) §3.6 / §3.7
- 架构评审：[`../../project-architecture-review-2.1.md`](../../project-architecture-review-2.1.md) §2 壳行 / §5-D2
- 相关 ADR：[ADR-0002](./0002-unified-event-bus-design.md) · [ADR-0004](./0004-event-type-hierarchy-merge.md) · [ADR-0005](./0005-kafka-event-bus-adapter.md) · [ADR-0006](./0006-cqrs-projection-abstraction.md)

## 8. SR-4d 最终零弃用覆盖裁决（2026-07-29）

本节是对 §3.3、§3.7、§4.1 与 SR-4b-a 当前结论的后续覆盖，不倒写 SR-0 盘点或 SR-4b-a 的
冻结候选证据。用户已确认下游不存在下列契约的调用方或实现，并接受 2.2 的源码与二进制不兼容：

- 删除 core 事件数据包装契约 EventData、DomainEventData、IntegrationEventData；活跃调用方直接使用
  api.event.data 的同名契约。
- 删除 IntegrationEventConverter 与 IntegrationEventConversionManager，以及领域事件到集成事件的自动转换
  分支和 starter 兼容装配。
- 删除 ReceivedEventRepository 的旧单参 save(IntegrationEventData<?>) 与 exists(String) default 方法。

当前生产源码的 Deprecated manifest 为**空集**。DeprecatedManifestRetirementGuardTest 除了 AST 零注解断言，
还验证上述五个类型的源码与类均不存在，并验证两个旧仓储签名不存在。SR-4b-a §4.1 的七项表仍是
631f97a 冻结候选上的历史测量，不再是当前保留或验收指令。

ReceivedEventRepository 宿主接口仍保留；正式 SPI 仅为
save(IntegrationEventData<?>, String consumerId) 与 exists(String consumerId, String eventId)。消费端的
(consumer_id, event_id) 幂等语义、consumer-id 配置解析与默认值没有改变；被移除的只是遗漏 consumerId 时
隐式委托到默认消费者的旧入口。

未来若外部 schema 与内部事件模型需要映射，须在 P3-3 以独立 ADR/设计引入发布边界能力；不得复活 converter
SPI、空 Bean、反射 fallback 或领域事件自动转换链。SR-4b-b 对 631f97a 的 5× 稳定性门禁仍是独立历史候选，
不因 SR-4d 的后续删除而完成、替代或重测。
