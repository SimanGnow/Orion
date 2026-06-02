# P1-4 拆解 orion-infrastructure：query-mongo / core event / spring TX 适配迁移

> 分支：`refactor/p1-4-extract-event-core` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan.md`](../09-execution-plan.md) §P1-4
> 架构规约：[`../02-architecture.md`](../02-architecture.md) §1 / §3.1
> 问题来源：[`../06-issue-mapping.md`](../06-issue-mapping.md) 4.1 / 5.1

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
| `orion-spring/pom.xml` | 补全依赖：`orion-core` / `orion-event-core` / `orion-outbox-core` / `orion-outbox-jpa` / `spring-context` / `spring-tx` / `jakarta-validation` |
| `orion-spring/.../event/EventPublisherListener.java` | 从 infra 迁入，保留 `@TransactionalEventListener` + `@Transactional(REQUIRES_NEW)` |
| `orion-spring/.../event/DefaultDomainEventCollector.java` | 从 infra 迁入，保留 Spring TX 同步逻辑 |
| `orion-spring/.../event/process/DomainEventBatchProcessor.java` | 从 infra 迁入，保留 Outbox JPA 持久化 + Spring `ApplicationEventPublisher` |
| `orion-spring/.../event/process/AsyncEventBusProperties.java` | 从 infra event/bus 迁入（配置对象归 Spring 层） |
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
| Spring 事务监听适配迁入 `orion-spring` | ✅ | `EventPublisherListener` / `DomainEventBatchProcessor` 等迁入 `orion-spring` |
| `orion-infrastructure` 除 `event/bus/*` 外其他子包清空 | ✅ | `find orion-infrastructure/src/main/java -type f` 仅剩 3 个 bus 文件 |
| Starter AutoConfig 业务路径保持可用 | ✅ | 全量 reactor compile 成功 |
| P0-9 / 全量 IT 套件通过 | ✅ | `orion-integration-test` 52 tests, 0 failures |

## 测试结果

| 测试/检查 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `mvn clean install -DskipTests`（全量 reactor）| 19 modules compile + enforcer | — | ✅ BUILD SUCCESS |
| `orion-integration-test`（全量）| Testcontainers MySQL 8.4 / Redis 7.2 + H2 + ArchUnit | 52 | ✅（0 skipped） |
| `orion-infrastructure` 单测编译 | H2 / JUnit | — | ✅ |

## 已知遗留

1. **`orion-infrastructure/event/bus/*` 仍在原模块** — `InMemoryEventBus` / `NoOpIntegrationEventBus` / `SimpleEventBusManager` 按计划留给 P1-6（拆 `orion-event-bus-inmemory`）接管。
2. **旧路径源码不再保留 shim** — 本轮选择直接迁移包路径，并同步仓库内所有引用；业务侧若仍 import `com.orion.infrastructure.event.*` 非 bus 类，需要按新路径迁移。触发清理：P1-9 发布迁移指南 / 删除旧路径说明。
3. **`DomainEventBatchProcessor` 仍依赖 `orion-outbox-jpa` repository** — 因事务内持久化 Outbox 当前仍为 JPA 具体实现，先留在 `orion-spring`。触发清理：P1-7 starter 拆分时由 `starter-jpa` 装配该 Bean。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| `orion-infrastructure` 保留 `@Deprecated` 类型转发壳 | 未保留大多数旧路径 shim；仅保留 event/bus 实现 | 多数迁移类无无参构造、final/package-private/record/enum/interface 混杂，强行 shim 会产生大量脆弱代码；仓库内引用已全部同步到新路径 |
| `DomainEventBatchProcessor` 算法部分入 `orion-core` | 仍入 `orion-spring` | 该类直接依赖 `OutboxEventRepository` + `ApplicationEventPublisher` + `@Transactional`，不是纯算法；拆算法需要新增端口，超出本轮最小拆解 |
| `AsyncEventProcessingStrategy` 作为纯逻辑迁 core | 是，但去掉 Spring 生命周期接口 | 避免把 Spring 依赖拖入 `orion-core`；由 Spring AutoConfig 创建时传入配置并交给容器管理 |

## Refs

- 主 commit：`8adb40c`
- 前置任务：P1-4 event-core 抽取、P1-4 outbox-core 摘 orion-core
- 下游任务：P1-6 拆 `orion-event-bus-inmemory` / P1-7 starter 拆分 / P1-9 删除旧路径与迁移指南
