# P2-3 事件分发并入 Filter 链 + EventHandlerInvoker 迁出 core

> 分支：`refactor/p2-3-event-filter-chain` · 状态：✅ 已验收（review 已 followup）
> 计划章节：[`../09-execution-plan-p2.md`](../../09-execution-plan-p2.md) §P2-3
> 抽象规约：[`../03-abstractions.md`](../../03-abstractions.md) §2
> 前置裁决：[`../adr/0001-event-bus-topology.md`](../../adr/0001-event-bus-topology.md)

## 任务摘要

P2-3 将 DomainEvent 的进程内分发接入 P2-2 的同步 Filter 抽象：`InMemoryEventBus` 仍先按 `EventProcessingMode` 选择 SYNC/ASYNC/AUTO 策略，再在策略内部执行 EVENT filter 链，最后由 `EventDispatcherFilter` 终结派发到 handler。IntegrationEvent 的 Outbox→Redis 发布路径保持不进链。

## 实现摘要

主 commit：`6369446 feat(event): P2-3 DomainEvent 分发接入 Filter 链`
review followup commit：`f83c27c fix(event): P2-3 review followup — legacy PipelineBehavior 不进事件链`

### 1. event-core domain 分发能力

| 文件 | 变更 |
| --- | --- |
| `orion-event-core/.../domain/DomainEventHandler.java` | 新增纯 event-core handler 契约，bound 指向 `api.event.DomainEvent` |
| `EventHandlerInvoker.java` | 从 core 迁入 event-core，支持纯 api DomainEvent 派发 |
| `EventExchange.java` | 新增 EVENT 链交换上下文，携带 `EventProcessingMode` + `DomainEventData<?>` |
| `EventDispatcherFilter.java` | 新增 order 300 终结 Filter，调用 `EventHandlerInvoker` |
| `OrderResolver.java` / `DomainEventHandlerTypeResolver.java` | 以反射方式保留 order/generic 解析，不引入 Spring 编译依赖 |

### 2. core shim 与 Spring 装配

| 文件 | 变更 |
| --- | --- |
| `core.event.DomainEventHandler` | 降级为 `@Deprecated` shim，extends event-core 新契约 |
| `core.event.domain.EventHandlerInvoker` | 降级为 `@Deprecated` shim，extends event-core 新实现 |
| `CoreEventConfig` / `DomainProjectionRegistrar` | 注入与注册边界切到 event-core 类型；默认 bean 仍实例化 core shim 以兼容旧类型运行期注入 |
| `EventBusConfig` | `InMemoryEventBus` 接收 EVENT filters；默认 channel 组合改用 event-core 新端口，取消新→旧下转型 |

### 3. inmemory 总线收口

| 文件 | 变更 |
| --- | --- |
| `InMemoryEventBus` | 引入 EVENT filter 链；保留 SYNC/ASYNC/AUTO strategy 入口语义 |
| `SimpleEventBusManager` / `NoOpIntegrationEventBus` | 实现 event-core 新端口 |
| `orion-event-bus-inmemory/pom.xml` | 生产依赖从 `orion-core + spring-context` 收窄为 `orion-api + orion-event-core + slf4j` |
| `ArchitectureRules` | `EVENT_BUS_INMEMORY_ALLOWED_PACKAGES` 删除 `com.orion.core.event.*` |

## 验收清单

| 验收项 | 状态 | 验证测试 |
| --- | --- | --- |
| P0-8 的 SYNC/ASYNC/AUTO 在 Filter 链下回归等价 | ✅ | `InMemoryEventBusTest#syncModeRunsHandlerOnCallerThread` / `asyncModeRunsHandlerOnExecutorThreadAndPublishReturnsImmediately` / `autoModeDispatchesViaAutoStrategyEntry` |
| EVENT filter 链可包裹 dispatcher，且 command-only filter 不进入事件链 | ✅ | `InMemoryEventBusTest#eventFiltersRunAroundDispatcher` |
| EVENT filter 可短路，不调用 handler | ✅ | `InMemoryEventBusTest#eventFilterCanShortCircuitDispatcher` |
| IntegrationEvent 发布路径不进链且不受影响 | ✅ | `RedisStreamFidelityIT` / `OutboxStartupAutoConfigIT` |
| `EventHandlerInvoker` 在 event-core，core 仅留 shim | ✅ | `EventTypeShimCompatTest#eventHandlerInvokerShimHierarchyPreserved` |
| 纯 api DomainEvent 可经默认 invoker 派发 | ✅ | `EventTypeShimCompatTest#pureApiDomainEventSupportedByDefaultInvoker` |
| 边界守卫收窄后通过 | ✅ | `InfrastructureSplitBoundaryTest#eventBusInmemoryOnlyAllowedDeps` / `PackageCycleTest#noPackageLevelCyclesAcrossOrionTopLevelPackages` |
| 旧依赖路径编译可用 | ✅ | `core.event.DomainEventHandler` / `core.event.domain.EventHandlerInvoker` shim 保留 |

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `mvn -pl orion-event-bus-inmemory -am test` | 单测 | 8 | ✅ |
| `mvn -pl orion-event-bus-inmemory -am verify` | 单测 + enforcer | 模块链 | ✅ |
| `mvn -pl orion-spring-boot-starter-core -am test` | Spring Boot slice | starter-core | ✅ |
| `mvn -pl orion-spring-boot-starter-core -am -Dtest=StarterCoreAutoConfigurationTest -Dsurefire.failIfNoSpecifiedTests=false test` | Spring Boot slice | 1 类 | ✅ |
| `mvn -pl orion-integration-test -am -Dtest=InfrastructureSplitBoundaryTest,EventTypeShimCompatTest,StarterModulesBoundaryTest,PackageCycleTest test` | ArchUnit + shim | 18 | ✅ |
| `mvn -pl orion-integration-test -am -Dtest=StarterModulesBoundaryTest,InfrastructureSplitBoundaryTest,PackageCycleTest -Dsurefire.failIfNoSpecifiedTests=false test` | ArchUnit | 3 类 | ✅ |
| `mvn -pl orion-integration-test -am -Dtest=RedisStreamFidelityIT,OutboxStartupAutoConfigIT test` | Testcontainers IT | 2 类 | ✅ |
| `mvn -DskipTests install` | 全量编译 + enforcer | reactor | ✅ |

## P1 review followup 修复对照

### P1 无 `@FilterType` 的 legacy `PipelineBehavior` 会漏进 EVENT 链

**反馈**：1.x 用户自定义的 `PipelineBehavior` 通常没有 `@FilterType`。P2-2 的 `PipelineBehaviorRegistry` 已把 legacy behavior 限定为 COMMAND，但 `InMemoryEventBus` 只按 `@FilterType` 判断，无注解会被视为全适用；默认 starter 装配会把这些 bean 传入事件链，事件发布时可能把 `DomainEventData` 误传给命令侧 behavior。

**根因**：`orion-event-bus-inmemory` 已摘除 `orion-core`，不能直接引用旧 `PipelineBehavior` 做兼容判定；兼容过滤缺失在 `EventBusConfig` 这个同时认识 starter 和 legacy 类型的装配边界。

**修复**：`EventBusConfig` 在构造 `InMemoryEventBus` 前剔除 `PipelineBehavior<?, ?>` bean，保持 legacy behavior 继续进入命令链，但不进入默认领域事件链；新增 `StarterCoreAutoConfigurationTest#legacyPipelineBehaviorBeanSkippedByEventChain` 覆盖用户旧 behavior bean 的默认自动配置路径。

## 已知遗留

1. **真实 `TracingFilter` 仍未落地** — P2-3 只接入 EVENT 链和 `EventDispatcherFilter`；观测侧 OpenTelemetry/MDC filter 仍按 P2-2 v7 口径后续独立落地。
2. **IntegrationEvent 发布路径不进 Filter 链** — 这是 ADR-0001 裁决 A 的有意边界，不属于缺口。
3. **core→outbox→spring→core 包循环仍有 frozen baseline** — P2-3 已通过 refreeze 收窄 spring→core 依赖计数（39→32），剩余项来自 Outbox/Spring/core 兼容窗口，后续随持久化抽离和 shim 删除继续收窄。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| 事件链默认挂 `TracingFilter + EventDispatcherFilter` | 本任务仅默认挂 `EventDispatcherFilter`，业务 EVENT filter 可插入 | `TracingFilter` 需要观测规范，P2-2 v7 已明确不在当前任务硬塞 |
| `EventProcessingStrategy` 退化为 dispatcher 内部细节 | 保持 `InMemoryEventBus` 先选 strategy，再在 processorChain 中执行 EVENT filter 链 | 保留 P0-8 已验收的 mode 语义与异步分片入口，改动面更小 |
| 只做 P2-3 事件链 | 顺手修复 channel 级 EventBus 替换扩展点 | `SimpleEventBusManager` 去 core 化后自然可以组合新端口，消除 P1-4 已记录的 CCE 边界 |

## Refs

- 主 commit：`6369446 feat(event): P2-3 DomainEvent 分发接入 Filter 链`
- review followup commit：`f83c27c fix(event): P2-3 review followup — legacy PipelineBehavior 不进事件链`
