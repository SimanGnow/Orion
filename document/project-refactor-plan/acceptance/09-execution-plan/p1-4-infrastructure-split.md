# P1-4 拆解 orion-infrastructure：query-mongo / core event / spring TX 适配迁移

> 分支：`refactor/p1-4-extract-event-core` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan.md`](../../09-execution-plan.md) §P1-4
> 架构规约：[`../02-architecture.md`](../../02-architecture.md) §1 / §3.1
> 问题来源：[`../06-issue-mapping.md`](../../06-issue-mapping.md) 4.1 / 5.1

## 任务摘要

把 `orion-infrastructure` 从“大杂烩实现模块”收缩为仅承载暂未迁走的 event bus 实现（`event/bus/*`，后续 P1-6 接管）。本轮优先拆出三类清晰职责：Mongo 查询工具 → `orion-query-mongo`；纯事件数据/处理逻辑与部分 Mediator behavior → `orion-core`；Spring 事务事件适配与 Spring-bound behavior → `orion-spring`。拆分过程中避免把 Spring/JPA 间接拖入纯逻辑类，Spring 事务边界保留在 `orion-spring`。

## 实现摘要

主 commit：`8adb40c` feat(core): P1-4 拆解 orion-infrastructure — query-mongo / core event / spring TX 适配迁移

### 1. 新建 `orion-query-mongo`

| 文件 | 变更 |
| --- | --- |
| `pom.xml` | 注册 `orion-query-mongo` 模块 |
| `orion-bom/pom.xml` | 增加 `orion-query-mongo` 版本管理 |
| `orion-query-mongo/pom.xml` | 新建模块，直接依赖 `orion-api` + `spring-boot-starter-data-mongodb` + `lombok`，并配置 `enforce-query-mongo-deps` |
| `orion-query-mongo/.../MongoProjection.java` | 从 `orion-infrastructure/extension/query` 迁入，包名改为 `com.orion.query.mongo` |
| `orion-query-mongo/.../MongoQueryBuilder.java` | 同上 |
| `orion-query-mongo/.../PropertyRef.java` | 同上 |
| `orion-query-mongo/.../MongoQueryExecutor.java` | 同上；移除 `@Component` / `@Resource`，改构造函数注入 `MongoTemplate` |

### 2. 纯事件数据/处理类迁入 `orion-core`

| 文件 | 变更 |
| --- | --- |
| `orion-core/.../event/data/GenericDomainEventData.java` | 从 infra 迁入 |
| `orion-core/.../event/data/GenericIntegrationEventData.java` | 从 infra 迁入 |
| `orion-core/.../event/domain/DomainEventEnvelope.java` | 从 infra 迁入 |
| `orion-core/.../event/domain/EventHandlerInvoker.java` | 从 infra 迁入；去掉 `@Transactional`，事务边界交给 `orion-spring` |
| `orion-core/.../event/domain/OrderResolver.java` | 新增：反射解析 Spring `OrderUtils` / Jakarta `@Priority`，避免 core 直接依赖 Spring |
| `orion-core/.../event/integration/IntegrationEventConversionManager.java` | 从 infra 迁入；去掉 `@PostConstruct`，改显式 `init()` |
| `orion-core/.../event/process/{DirectEventProcessingStrategy,AsyncEventProcessingStrategy,AggregateShardScheduler,ShardWorker}.java` | 从 infra 迁入；`AsyncEventProcessingStrategy` 去掉 Spring `DisposableBean`，改 `AutoCloseable` + 显式构造参数 |

### 3. Mediator behaviors 拆分

| 文件 | 变更 |
| --- | --- |
| `orion-core/.../mediator/behavior/LoggingBehavior.java` | 从 infra 迁入（纯逻辑） |
| `orion-core/.../mediator/behavior/CommandLockBehavior.java` | 从 infra 迁入（仅依赖 `orion-lock-core` 抽象） |
| `orion-spring/.../mediator/behavior/ValidationBehavior.java` | 从 infra 迁入（依赖 Spring `@Validated`，留在 Spring 适配层） |

### 4. Spring 事务事件适配迁入 `orion-spring`

| 文件 | 变更 |
| --- | --- |
| `orion-spring/pom.xml` | 补全依赖：`orion-core` / `orion-event-core` / `orion-outbox-core` / `spring-context` / `spring-tx` / `jakarta-validation` / `jakarta-annotation`；不依赖 Boot / JPA / Redis 具体实现 |
| `orion-spring/.../event/EventPublisherListener.java` | 从 infra 迁入，保留 `@TransactionalEventListener` + `@Transactional(REQUIRES_NEW)` |
| `orion-spring/.../event/DefaultDomainEventCollector.java` | 从 infra 迁入，保留 Spring TX 同步逻辑 |
| `orion-outbox-jpa/.../event/process/DomainEventBatchProcessor.java` | 从 infra 迁入，保留 Outbox JPA 持久化 + Spring `ApplicationEventPublisher`，实现 `DomainEventBatchPublisher` 端口 |
| `orion-spring-boot-starter/.../properties/AsyncEventBusProperties.java` | 从 infra event/bus 迁入（Boot 配置对象归 starter 层） |
| `orion-spring/.../event/domain/DomainEventTransactionCommittedEvent.java` | 从 infra 迁入 |
| `orion-spring/.../event/domain/DomainProjectionRegistrar.java` | 从 infra 迁入 |
| `orion-spring/.../event/integration/{IntegrationEventTransactionCommittedEvent,IntegrationEventHandlerInvoker,TopicRegistry}.java` | 从 infra 迁入 |

### 5. `orion-infrastructure` 收缩

| 文件 | 变更 |
| --- | --- |
| `orion-infrastructure/pom.xml` | 移除 Mongo 依赖；描述改为过渡壳；保留 core/spring-context/spring-tx/lombok/test 依赖 |
| `orion-infrastructure/src/main/java/com/orion/infrastructure/event/bus/*` | 仅剩 `InMemoryEventBus` / `NoOpIntegrationEventBus` / `SimpleEventBusManager`（P1-6 接管） |
| `InMemoryEventBus.java` | `EventHandlerInvoker` import 改到 `com.orion.core.event.domain` |
| `InMemoryEventBusTest.java` | import 改到新路径；`AsyncEventProcessingStrategy` 使用新构造函数；关闭改 `close()` |

### 6. Starter / IT 引用同步

| 文件 | 变更 |
| --- | --- |
| `DomainEventAutoConfig.java` | import 改到 `orion-core` / `orion-spring` 新路径；`IntegrationEventConversionManager` 显式 `init()` |
| `EventHandlerConfig.java` | import 改到 `orion-core` / `orion-spring` 新路径 |
| `EventBusConfig.java` | import 改到 `orion-core` / `orion-spring` 新路径；`AsyncEventProcessingStrategy` 用新构造参数创建 |
| `orion-integration-test/pom.xml` | 增加 test scope `orion-spring` 依赖 |
| `RedisStreamFidelityIT.java` / `EventTypeShimCompatTest.java` | import 改到新路径 |

## 验收清单（来自 09-execution-plan.md §P1-4）

| 验收项 | 状态 | 验证 |
| --- | --- | --- |
| `orion-query-mongo` 独立，不引入 JPA / Redis / Mediator 依赖 | ✅ | `enforce-query-mongo-deps` + 全量 reactor 编译 |
| `orion-core` 纯事件处理类不直接 import Spring TX / Spring Data / JPA | ✅ | `mvn clean install -DskipTests` + 源码迁移检查 |
| Spring 事务监听适配迁入 `orion-spring` 且不耦合 Boot/JPA 具体实现 | ✅ | `EventPublisherListener` 迁入 `orion-spring`；JPA 版 `DomainEventBatchProcessor` 下沉 `orion-outbox-jpa`；`InfrastructureSplitBoundaryTest#springAdapterNoConcreteInfraDeps` |
| `orion-infrastructure` 除 `event/bus/*` 外其他子包清空 | ✅ | `find orion-infrastructure/src/main/java -type f` 仅剩 3 个 bus 文件 |
| Starter AutoConfig 业务路径保持可用 | ✅ | 全量 reactor compile 成功 |
| P0-9 / 全量 IT 套件通过 | ✅ | `orion-integration-test` 56 tests, 0 failures |

## 测试结果

| 测试/检查 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `mvn clean install -DskipTests`（全量 reactor）| 19 modules compile + enforcer | — | ✅ BUILD SUCCESS |
| `orion-integration-test`（全量）| Testcontainers MySQL 8.4 / Redis 7.2 + H2 + ArchUnit | 56 | ✅（0 skipped） |
| `orion-query-mongo` | JUnit + Spring Data Mongo Query object 单测 | 5 | ✅ |
| `orion-infrastructure` 单测编译 | H2 / JUnit | — | ✅ |

## 已知遗留

1. **`orion-infrastructure/event/bus/*` 仍在原模块** — `InMemoryEventBus` / `NoOpIntegrationEventBus` / `SimpleEventBusManager` 按计划留给 P1-6（拆 `orion-event-bus-inmemory`）接管。
2. **旧路径源码不再保留 shim** — 本轮选择直接迁移包路径，并同步仓库内所有引用；业务侧若仍 import `com.orion.infrastructure.event.*` 非 bus 类，需要按新路径迁移。触发清理：P1-9 发布迁移指南 / 删除旧路径说明。
3. ✅ **`DomainEventBatchProcessor` 仍依赖 `orion-outbox-jpa` repository** — 已由 review followup 解决：JPA 版 processor 下沉 `orion-outbox-jpa`，`orion-spring` 仅依赖 `DomainEventBatchPublisher` 端口。P1-7 starter 拆分时可继续把该 Bean 挪入 `starter-jpa` 装配层。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| `orion-infrastructure` 保留 `@Deprecated` 类型转发壳 | 未保留大多数旧路径 shim；仅保留 event/bus 实现 | 多数迁移类无无参构造、final/package-private/record/enum/interface 混杂，强行 shim 会产生大量脆弱代码；仓库内引用已全部同步到新路径 |
| `DomainEventBatchProcessor` 算法部分入 `orion-core` | 落 `orion-outbox-jpa`；`orion-spring` 仅依赖 `DomainEventBatchPublisher` 端口 | 该类直接依赖 `OutboxEventRepository` + `ApplicationEventPublisher` + `@Transactional`，不是纯算法；首轮误置 `orion-spring`，review followup（`a8dd10e`）抽 `DomainEventBatchPublisher` 端口后下沉 `orion-outbox-jpa` |
| `AsyncEventProcessingStrategy` 作为纯逻辑迁 core | 是，但去掉 Spring 生命周期接口 | 避免把 Spring 依赖拖入 `orion-core`；由 Spring AutoConfig 创建时传入配置并交给容器管理 |

## P1 / P2 review followup 修复对照

commit：`a8dd10e` fix(core): P1-4 review followup — query-mongo auto-config + spring 边界解耦 + ArchUnit 守卫

### P2 MongoQueryExecutor Bean 注册入口缺失
**根因**：迁出 `orion-query-mongo` 后移除了旧实现的 `@Component + @Resource MongoTemplate`，但未提供新的自动配置入口；业务侧直接注入 `MongoQueryExecutor` 会断。
**修复**：在 `orion-query-mongo` 新增 `OrionQueryMongoAutoConfiguration` + `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`，当上下文存在 `MongoTemplate` 时注册 `MongoQueryExecutor`。

### P2 orion-spring 重新耦合 JPA / Boot
**根因**：首轮把 `DomainEventBatchProcessor` 放到 `orion-spring`，导致 `orion-spring` 直接依赖 `orion-outbox-jpa`；同时 `AsyncEventBusProperties` 带 Boot `@ConfigurationProperties` 也在 `orion-spring`。
**修复**：新增 `DomainEventBatchPublisher` 端口，`DefaultDomainEventCollector` 仅依赖端口；`DomainEventBatchProcessor` 下沉到 `orion-outbox-jpa`；`AsyncEventBusProperties` 移入 `orion-spring-boot-starter`。`orion-spring` 保持 Spring Framework adapter，不依赖 Boot / JPA / Redis 具体实现。

### P2 P1-4 新边界缺少 ArchUnit 守卫
**根因**：原 `CoreModulesBoundaryTest` 只覆盖 lock/event/outbox 三个 *-core 模块，query-mongo / orion-spring / 收缩后的 orion-infrastructure 违规不会被 CI 抓住。
**修复**：新增 `InfrastructureSplitBoundaryTest`，覆盖 `queryMongoOnlyAllowedDeps` / `springAdapterNoConcreteInfraDeps` / `infrastructureOnlyEventBusResidual` / `infrastructureOnlyEventBusResidualClasses` 四项规则。

### P3 orion-query-mongo 缺少单测
**根因**：首轮只靠 enforcer + compile 验证，没有覆盖 `MongoQueryBuilder` 行为。
**修复**：新增 `MongoQueryBuilderTest` 5 个用例，覆盖 `_id` 映射、空值跳过、projection include/exclude、raw Document 合并、orGroup + sort。

### P3 旧实现路径文档残留
**根因**：`DomainEventCollector` Javadoc 仍指向 `com.orion.infrastructure.event.DefaultDomainEventCollector`。
**修复**：改为 `com.orion.spring.event.DefaultDomainEventCollector`。

## P1 / P2 review followup 修复对照 #2

commit：`ed6924e` fix(core): P1-4 review followup #2 — query-mongo auto-config 注册顺序修复 + ApplicationContextRunner 覆盖

### P2 OrionQueryMongoAutoConfiguration 注册顺序缺失，executor 可能静默漏注册
**根因**：首轮 followup 新增的 `OrionQueryMongoAutoConfiguration` 用裸 `@AutoConfiguration`（无顺序声明）+ `@ConditionalOnBean(MongoTemplate.class)`。`@ConditionalOnBean` 只看**已处理过**的 bean 定义；当本配置先于 Boot `MongoDataAutoConfiguration` 评估时，`MongoTemplate` 尚未注册，`MongoQueryExecutor` 被静默跳过——业务侧注入即断，且不抛错难察觉。
**修复**：改为 `@AutoConfiguration(after = MongoDataAutoConfiguration.class)`，强制在 Boot Mongo 自动配置之后评估。新增 `OrionQueryMongoAutoConfigurationTest`（`ApplicationContextRunner`）三例：真 Boot `MongoAutoConfiguration` + `MongoDataAutoConfiguration` 链路下 executor 注册（**去掉 `after` 即红，已实测验证**）、无 `MongoTemplate` 退让、已存在自定义 executor 时 `@ConditionalOnMissingBean` 退让。测试依赖加 `spring-boot-starter-test`（test scope）并入 `enforce-query-mongo-deps` 白名单。

### P3 设计偏差记录口径过期
**根因**：本文档「设计偏差记录」表仍写 `DomainEventBatchProcessor`「仍入 `orion-spring`」，与首轮 followup 已将其下沉 `orion-outbox-jpa`（见「已知遗留」§3、「实现摘要」§4）相矛盾。
**修复**：更正该行「实际实现」为「落 `orion-outbox-jpa`；`orion-spring` 仅依赖 `DomainEventBatchPublisher` 端口」，并在「原因」补「首轮误置 → followup 抽端口下沉」的演进说明。

## Refs

- 主 commit：`8adb40c`
- review followup commit：`a8dd10e`（#1）、`ed6924e`（#2，本轮：query-mongo auto-config 注册顺序 + ApplicationContextRunner 覆盖）
- 前置任务：P1-4 event-core 抽取、P1-4 outbox-core 摘 orion-core
- 下游任务：P1-6 拆 `orion-event-bus-inmemory` / P1-7 starter 拆分 / P1-9 删除旧路径与迁移指南
