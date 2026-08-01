# P2-2 命令/查询统一同步 Filter 链

> 分支：`refactor/p2-2-command-query-filter-chain` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-p2.md`](../../09-execution-plan-p2.md) §P2-2
> 抽象规约：[`../03-abstractions.md`](../../03-abstractions.md) §2
> 前置裁决：[`../adr/0001-event-bus-topology.md`](../../adr/0001-event-bus-topology.md)

## 任务摘要

P2-2 把命令专属的 `PipelineBehavior` 升级为通用同步 `Filter` 抽象，并先覆盖命令/查询两类进程内派发。现有 `PipelineBehavior` 保留为 `@Deprecated` 兼容 shim；starter-core 自动收集业务 `Filter` bean，`Mediator` 按 `ExchangeType` 选择独立链路并执行终结派发。

## 实现摘要

主 commit：`e729f54 feat(core): P2-2 命令查询统一 Filter 链`

### 1. API 契约

| 文件 | 变更 |
| --- | --- |
| `orion-api/.../filter/Filter.java` | 新增同步 Filter 契约，明确短路时必须自行写入 `Exchange#setResult` |
| `orion-api/.../filter/FilterChain.java` | 新增同步链路推进接口 |
| `orion-api/.../filter/Exchange.java` / `ExchangeType.java` | 新增命令/查询/事件交换上下文与类型枚举 |
| `orion-api/.../filter/FilterType.java` | 新增适用域注解；javadoc 记录 lambda/generic 使用红线 |
| `orion-api/.../annotation/QueryHandler.java` | 新增纯业务查询处理器注解，并说明由 registrar 扫描注册 |

### 2. Core 实现

| 文件 | 变更 |
| --- | --- |
| `PipelineBehavior.java` | 降级为 `Filter<Exchange<T>>` 兼容 shim，保留旧 `handle` 语义 |
| `CommandExchange` / `QueryExchange` / `AbstractRequestExchange` | 新增命令/查询交换上下文实现 |
| `DefaultFilterChain` / `FilterChainBuilder` | 新增同步链构建与执行 |
| `PipelineBehaviorRegistry` | 支持 `Filter` 注册、`@FilterType` 过滤、order 排序，并按 `ExchangeType` 缓存链路；新增 filter 时失效缓存 |
| `Mediator` | 命令/查询统一走 Filter 链，终结 lambda 调用 handler 并写入 result |
| `LoggingBehavior` / `ValidationBehavior` / `CommandLockBehavior` | 迁移到 Filter 链，分别固定 order 100 / 150 / 200 |

### 3. Spring / Starter 装配

| 文件 | 变更 |
| --- | --- |
| `OrionHandlerBeanDefinitionRegistrar` | 扫描新旧 `CommandHandler` / `QueryHandler` 双路径 |
| `MediatorAutoConfig` | 自动收集 `Filter` bean 并注册到 `PipelineBehaviorRegistry` |
| `StarterCoreAutoConfigurationTest` | 覆盖 Filter bean 自动注册与 `QueryHandler` 扫描/派发 |

### 4. ArchUnit refreeze

| 文件 | 变更 |
| --- | --- |
| `archunit.properties` | 补齐 `freeze.refreeze=false`，与 sanctioned refreeze 注释一致 |
| `arch-violations-store/512495d3-...` | 按 ArchUnit refreeze 自动更新 PackageCycle baseline：旧路径 `QueryHandler` 兼容扫描导致 omitted 计数 37→39 |

## 验收清单

| 验收项 | 状态 | 验证测试 |
| --- | --- | --- |
| 命令链行为与 1.x `PipelineBehavior` 等价 | ✅ | `MediatorFilterChainTest#commandFiltersRunInOrderAroundHandler` / `legacyPipelineBehaviorDefaultsToCommandOnly` |
| 查询走同一抽象且不挂命令专属 filter | ✅ | `MediatorFilterChainTest#queryChainSkipsCommandOnlyFilters` |
| `@FilterType` 适用域生效 | ✅ | `MediatorFilterChainTest#queryChainSkipsCommandOnlyFilters` |
| order 排序确定 | ✅ | `MediatorFilterChainTest#commandFiltersRunInOrderAroundHandler`；内置 behavior order 固定 100/150/200 |
| 旧 `PipelineBehavior` 仍可用 | ✅ | `MediatorFilterChainTest#legacyPipelineBehaviorDefaultsToCommandOnly` |
| starter-core 自动收集用户 Filter | ✅ | `StarterCoreAutoConfigurationTest#filterBeansRegistered` |
| `QueryHandler` 可扫描并经 Mediator 派发 | ✅ | `StarterCoreAutoConfigurationTest#queryHandlersScannedAndDispatched` |
| PackageCycleTest 在 refreeze 后日常配置通过 | ✅ | `PackageCycleTest#noPackageLevelCyclesAcrossOrionTopLevelPackages` |

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `MediatorFilterChainTest` | 单测 | 5 | ✅ |
| `StarterCoreAutoConfigurationTest` | Spring Boot slice | 3 | ✅ |
| `PackageCycleTest` | ArchUnit | 1 | ✅ |
| `mvn -pl orion-spring-boot-starter-core -am test` | 模块回归 | 多模块 | ✅ |
| `mvn -DskipTests install` | 全量编译 | reactor | ✅ |

## 预提交 review 反馈修复对照

### P1 PackageCycleTest frozen baseline

**根因**：`OrionHandlerBeanDefinitionRegistrar` 新增旧路径 `com.orion.core.application.annotation.QueryHandler` 扫描，属于 P1 兼容壳窗口，但使 frozen 包循环文本中的 omitted 计数 37→39。

**修复**：按 `archunit.properties` 注释的 sanctioned 流程临时打开 `allowStoreCreation/refreeze`，运行 `PackageCycleTest` 由 ArchUnit 自动刷新 store，再关闭开关；未手工编辑 store。

### P2 内置 filter 顺序与热路径缓存

**根因**：存量 behavior 初版没有声明矩阵 order，`PipelineBehaviorRegistry#getFilters` 也会在每次 `send` 时重新过滤、排序和反射解析。

**修复**：`LoggingBehavior` / `ValidationBehavior` / `CommandLockBehavior` 分别声明 100/150/200；`PipelineBehaviorRegistry` 增加 `EnumMap<ExchangeType, List<Filter<?>>>` 缓存，并在 `addFilter` 时清空。

### P2 短路与泛型使用约束

**根因**：native Filter 可不调用 `next`，但若未写 result，`send` 会返回空；lambda Filter 无法携带 `@FilterType`，窄泛型也不是运行期路由条件。

**修复**：补 `Filter` / `Exchange` / `FilterType` javadoc，并新增 `shortCircuitFilterReturnsExchangeResultWithoutCallingHandler` 覆盖短路语义。

## 已知遗留

1. **旧路径 `QueryHandler` 兼容扫描扩大 PackageCycle baseline** — 与 P1 兼容壳同类窗口，下一大版本删除 `com.orion.core.application.annotation.QueryHandler` 时随兼容壳一起 refreeze 收窄。
2. **`Filter#order()` 的 0 值语义** — 当前把 `order()==0` 视作未显式声明，允许 Spring `@Order` / `jakarta.annotation.Priority` 接管；因此无法表达“显式 order 0 且忽略注解”。保持现状，必要时另起 API 调整。
3. **旧 `PipelineBehavior` checked exception 包装** — shim 跨 `FilterChain` 时 checked exception 会被包装为 `RuntimeException`，与 1.x 直接 `handle` 调用有轻微差异；旧接口已 deprecated，暂不扩大改动面。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| `TracingFilter` order 100 | `LoggingBehavior` 暂占 100 槽位 | 当前无 OpenTelemetry/MDC 契约；真实 Tracing 随事件链和观测规范独立落地 |
| `CommandIdempotencyFilter` order 250 | P2-2 未实现 | 当前 `Command` 契约无 `commandId`；命令幂等键需先设计，且不同于 P2-7 消费端幂等 |
| `DispatcherFilter` order 300 | 命令/查询由 `Mediator` 终结 lambda 表达 | 保持 P2-2 范围聚焦；具名 `EventDispatcherFilter` 随 P2-3 事件链落地 |
| EventExchange | P2-2 未实现 | P2-1 已裁决事件链进入 P2-3，本任务只覆盖命令/查询 |

## Refs

- 主 commit：`e729f54 feat(core): P2-2 命令查询统一 Filter 链`
