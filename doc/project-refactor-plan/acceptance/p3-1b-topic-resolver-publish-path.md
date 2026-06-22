# P3-1b topic 迁出构造函数 → `TopicResolver`（接生产调用点）

> 分支：`refactor/p3-1b-topic-resolver` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-p3.md`](../09-execution-plan-p3.md) §P3-1b
> 抽象规约：[`../03-abstractions.md`](../03-abstractions.md) §1 · [`../adr/0003-event-metadata-window.md`](../adr/0003-event-metadata-window.md) §2.2 裁决二
> 问题来源：[`../06-issue-mapping.md`](../06-issue-mapping.md) §窗口期 additive

## 任务摘要
把集成事件 topic 推断从 `core.IntegrationEvent` 构造函数内 `generateTopic()` 迁出为独立 `TopicResolver`
（接口 + 纯 Java 默认实现落 `orion-event-core`，仅依赖 `orion-api`），并把发布路径的 topic 消费点从
`RedisEventBus.publish` 的 `payload.getTopic()` 切到 resolver 优先、`getTopic()` 降级为 legacy fallback。
spring/starter-core 通过 `TopicRegistry implements TopicResolver` 作为 Spring 适配装饰器补 legacy
`core.application.annotation.@Subscribe`。`@Published.topic` 最高优先级由 P3-2a 扩展本 resolver 接入，不在 P3-1b。

## 实现摘要
主 commit：`ec16733 feat(event): P3-1b topic 迁出 → TopicResolver + 发布路径消费点切换`

### 1. event-core：接口 + 默认实现
| 文件 | 变更 |
| --- | --- |
| `orion-event-core/.../integration/TopicResolver.java`（新） | `Class<? extends api.IntegrationEvent> → String` 解析接口，javadoc 注明 P3-1b 仅 legacy 支、`@Published.topic` 由 P3-2a 接入 |
| `orion-event-core/.../integration/DefaultTopicResolver.java`（新） | 仅读 `api.annotation.Subscribe`；未命中返回 `null`（让 `RedisEventBus` 回退 `payload.getTopic()`，类名兜底保留在 `core.IntegrationEvent` 以维持 enforcer 纯度——event-core 不允许 guava/commons-lang3） |

### 2. event-bus-redis：发布路径消费点切换 + 装配
| 文件 | 变更 |
| --- | --- |
| `orion-event-bus-redis/.../RedisEventBus.java` | 新增 4 参构造器（`ObjectProvider<TopicResolver>`）；保留旧 3 参构造器 public 签名零破坏（内部委托 null provider）；`publish` 增 `resolveTopic`：`ObjectProvider.getIfAvailable()` 命中 bean 优先，否则惰性 `new DefaultTopicResolver()`；resolver 返回空再回退 `payload.getTopic()`（legacy api → core → 类名） |
| `orion-event-bus-redis/.../config/OrionEventBusRedisAutoConfig.java` | `redisEventBus` 新增 `ObjectProvider<TopicResolver>` 入参并传 4 参构造器；**不在 auto-config 注册 fallback bean**（避免 `@AutoConfigureBefore(OrionAutoConfig)` 抢先 starter-core 装饰 resolver，验收⑦⑧） |

### 3. orion-spring：`TopicRegistry` 适配装饰 `TopicResolver`
| 文件 | 变更 |
| --- | --- |
| `orion-spring/.../event/integration/TopicRegistry.java` | `implements TopicResolver`；`resolveTopic(...)` 先委托 `DefaultTopicResolver` 取 `api.@Subscribe`，再读 legacy `core.application.annotation.@Subscribe`，皆未命中返回 `null`（类名兜底交 `RedisEventBus` 回退 `payload.getTopic()`）；/shared static inner-default-resolver 避免构造期注入循环 |

### 4. orion-core：legacy 路径降级
| 文件 | 变更 |
| --- | --- |
| `orion-core/.../event/integration/IntegrationEvent.java` | 类 javadoc 注明 P3-1b topic 解析迁出、`getTopic()` 降级为 fallback；`generateTopic()` 私有方法标 `@Deprecated`（可被编译警告感知，且 javadoc 表明随类型合并退役） |

### 5. IT：发布路径回归 + 解析规则对拍
| 文件 | 变更 |
| --- | --- |
| `orion-integration-test/.../it/event/TopicResolverTest.java`（新） | `DefaultTopicResolver` 单测：api.@Subscribe 命中 / 无 @Subscribe 返回 null / 不读 legacy core.@Subscribe / api 命中即返回 / null 入参（① ③ 单测支撑） |
| `orion-integration-test/.../it/event/ApiSubscribeEvent.java`（新） | api `@Subscribe("api.subscribe.topic")` fixture |
| `orion-integration-test/.../it/event/DefaultTopicEvent.java`（新） | 无 @Subscribe fixture（类名兜底交 getTopic） |
| `orion-integration-test/.../it/event/DualAnnotationEvent.java`（新） | api `@Subscribe("dual.api.first")` + 类名 `IntegrationEvent` 后缀 fixture（验证 api 先于类名） |
| `orion-integration-test/.../it/event/LegacyCoreSubscribeEvent.java`（新） | legacy `core.application.annotation.@Subscribe("legacy.core.subscribe.topic")` fixture |
| `orion-integration-test/.../it/event/RedisEventBusTopicResolverStandaloneIT.java`（新） | 验收 ①⑨：standalone redis（无 TopicResolver bean、无 starter-core）+ 真 Redis 容器，published stream key 断言（api @Subscribe → `api.subscribe.topic`；legacy core @Subscribe → `legacy.core.subscribe.topic`，不回退类名） |
| `orion-integration-test/.../it/event/RedisEventBusTopicResolverStubIT.java`（新） | 验收 ②⑧：注入 stub `TopicResolver` bean → publish stream key 落 stub 值，event 自带 api @Subscribe 值不被采用 → 证明 resolver 非死代码、且任何容器注册 TopicResolver bean 抢占 Default 的对象级兜底 |
| `orion-integration-test/.../it/redis/RedisStreamFidelityIT.java` | 既有 fidelity IT 回归（legacy `core.@Subscribe` 事件 + 真容器）通过，行为不变 |

## 验收清单（来自 09-execution-plan-p3.md §P3-1b）

| 验收项 | 状态 | 验证测试 |
| --- | --- | --- |
| ① `@Subscribe` 自定义 topic / 默认类名推断在 `TopicResolver` 下与旧构造函数等价 | ✅ | `TopicResolverTest#resolveApiSubscribeTopic / #apiSubscribeBeatsClassName`；`RedisEventBusTopicResolverStandaloneIT#apiSubscribeTopicResolvedByDefaultResolver` |
| ② `RedisEventBus` 发布 stream key 实际来自 `TopicResolver`（非死代码） | ✅ | `RedisEventBusTopicResolverStubIT#stubTopicResolverOverridesEventInherentTopic` |
| ③ 旧子类不接 resolver 时 `getTopic()` fallback 仍解析正确 | ✅ | `RedisStreamFidelityIT` 回归（无 stub，event 自身 legacy `core.@Subscribe` → stream key 正确）；`RedisEventBusTopicResolverStandaloneIT#legacyCoreSubscribeTopicNotOverriddenByClassNameFallback` |
| ④ 新旧 `@Subscribe`（api 走默认 resolver / core 走 spring 适配装饰器）均命中 | ✅ | api：`RedisEventBusTopicResolverStandaloneIT#apiSubscribeTopicResolvedByDefaultResolver`；core：`TopicRegistry#resolveTopic`（orion-spring）+ `RedisEventBusTopicResolverStandaloneIT#legacyCoreSubscribeTopicNotOverriddenByClassNameFallback`（standalone 下经 `payload.getTopic()` fallback 兜 legacy，与 starter-redis 下 starter-core 装饰 resolver 解析等价）；`ExampleBootstrapIT` 全链路 starter-redis+core 回归 |
| ⑤ 同步签名、不引入 Reactor 依赖 | ✅ | 全模块编译；`orion-event-core/pom.xml` 依赖未变；无新 Reactor 依赖 |
| ⑥ `orion-event-core` 的 `TopicResolver` 默认实现 enforcer / ArchUnit 通过 | ✅ | `orion-integration-test/.../arch/CoreModulesBoundaryTest#eventCoreOnlyAllowedDeps` 通过；`maven-enforcer:enforce-event-core-deps` 通过（仅 `orion-api`+slf4j+lombok） |
| ⑦ 仅加载 `OrionEventBusRedisAutoConfig`（无 starter-core）也能启动并发布——对象级兜底、无 bean 缺失 | ✅ | `RedisEventBusTopicResolverStandaloneIT`（仅 `RedisAutoConfiguration + OrionEventBusRedisAutoConfig`，无 TopicResolver bean，publish 成功）|
| ⑧ starter-redis 场景 publish 实际用 starter-core 装饰 resolver（含 legacy core @Subscribe），不被 redis 默认抢占 | ✅ | `RedisEventBusTopicResolverStubIT#stubTopicResolverOverridesEventInherentTopic`（任何注册 TopicResolver bean 都接管 Default 对象级兜底）；`ExampleBootstrapIT` 全链路 starter-core+starter-redis publish 回归 |
| ⑨ standalone redis（无 starter-core）+ legacy `core.@Subscribe` 自定义 topic → 解析为自定义 topic、不回退类名 | ✅ | `RedisEventBusTopicResolverStandaloneIT#legacyCoreSubscribeTopicNotOverriddenByClassNameFallback` |

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `TopicResolverTest`（`DefaultTopicResolver` 对拍单测） | JUnit5 单测 | 5 | ✅ |
| `RedisEventBusTopicResolverStandaloneIT` | Testcontainers Redis IT | 2 | ✅ |
| `RedisEventBusTopicResolverStubIT` | Testcontainers Redis IT | 1 | ✅ |
| `RedisStreamFidelityIT`（回归） | Testcontainers Redis IT | 2 | ✅ |
| `RedisStreamRecoveryIT` / `RedisVersionedUpgradeIT` / `RedisReplayIdempotencyIT`（回归） | Testcontainers Redis+MySQL IT | 13 | ✅ |
| `CoreModulesBoundaryTest`（event-core 纯度 ArchUnit） | ArchUnit | 3 | ✅ |
| `ShimInterfaceCompatTest`（`TopicRegistryCompat` 等） | ArchUnit | 9 | ✅ |
| `ExampleBootstrapIT`（全链路 starter-core+redis） | Testcontainers IT | 2 | ✅ |

`mvn -DskipTests -pl module -am install` 全模块 reactor 编译 OK；`orion-event-core` enforcer 规则 `Rule 0: bannedDependencies passed`。

## 已知遗留
1. **`@Published.topic` 最高优先级** — 由 P3-2a 扩展同一 `TopicResolver` 接入（不在 P3-1b）。当前 `TopicResolver` 链已留 join 位（`TopicRegistry.resolveTopic` + `DefaultTopicResolver.resolveTopic` 均返回非空即短路，P3-2a 可在两条实现前置 `@Published` 读取）。**触发清理**：P3-2a。
2. **`@Deprecated` 在 `generateTopic()` 私有方法上的可见性** — `@Deprecated` 作用于私有方法对 javadoc/反射有意义，但 IDE 警告实际不会在调用点触发（私有路径无除本类外的调用点）。语义降级表达：类 javadoc + 方法 javadoc 双重说明已迁出。**触发清理**：受控步骤 §7.1（类型合并时连同 method 一起删）。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| starter-core 装配 `TopicResolver` 链 bean | `CoreEventConfig` 新增 `@Bean @ConditionalOnMissingBean(TopicResolver.class) TopicResolver topicResolver(TopicRegistry)` adapter（method reference 委托 `TopicRegistry::resolveTopic`），`TopicRegistry` 不直接 `implements TopicResolver` | review followup P1：`TopicRegistry implements TopicResolver` 会让业务自定义 `TopicResolver` bean 与 `TopicRegistry` 形成多候选，`ObjectProvider.getIfAvailable()` 抛 `NoUniqueBeanDefinitionException`。adapter 用 `@ConditionalOnMissingBean` 退让，业务 resolver 存在时只有业务 resolver 作为候选 |
| IT fixture 默认类名兜底对拍单测（验收①对拍片段） | 未单独写「类名兜底 vs 旧构造函数」精确字符串对拍单测 | `TopicResolverTest#noSubscribeReturnsNull` + `RedisStreamFidelityIT`（legacy 整路径）已覆盖；本期 `DefaultTopicResolver` 不做类名兜底，类名兜底留在 `core.IntegrationEvent.generateDefaultTopic()`，对拍无意义。**记入已知遗留 1 相邻**：P3-2a 收获 `@Published` 后整链路对拍更合理 |

## P1 review followup 修复对照

### P1 自定义 TopicResolver + starter-core 多候选 publish 炸 NoUniqueBean

**反馈**：`RedisEventBus` 用 `topicResolverProvider.getIfAvailable()` 取单个 `TopicResolver`。但 starter-core 会注册 `TopicRegistry`，而 `TopicRegistry` 实现了 `TopicResolver`。业务方一旦在 starter-core 场景下自定义一个 `TopicResolver` bean，就会同时存在 `TopicRegistry` + 自定义 resolver。`ObjectProvider#getIfAvailable()` 在多候选且无 `@Primary` 时抛 `NoUniqueBeanDefinitionException`，发布路径运行期失败。

**根因**：`TopicRegistry implements TopicResolver`（P3-1b 主 commit 加）使 `TopicRegistry` bean 自动成为 `TopicResolver` 候选；`CoreEventConfig.topicRegistry(...)` 的 `@ConditionalOnMissingBean` 按返回类型 `TopicRegistry` 判断，业务自定义 `TopicResolver` 不会阻止 `TopicRegistry` 注册 → 两个 `TopicResolver` 候选共存。

**修复**：
- `TopicRegistry` 移除 `implements TopicResolver` + `@Override`（`resolveTopic` 方法保留为 public，供 adapter 调用）；
- `CoreEventConfig` 新增 `@Bean @ConditionalOnMissingBean(TopicResolver.class) TopicResolver topicResolver(TopicRegistry)` adapter（method reference `topicRegistry::resolveTopic`）——业务自定义 resolver 存在时 adapter 退让（auto-config 排序下用户 config 先于 auto-config 处理，`@ConditionalOnMissingBean` 正确感知用户 bean），只有业务 resolver 作为 `TopicResolver` 候选；`TopicRegistry` 仍注册（供消费侧 `IntegrationEventTopicProvider` / `IntegrationEventTypeResolver` 注入），不参与 publish 路径 bean 候选。

**验证**：`TopicResolverWiringTest`（`AutoConfigurations.of(OrionAutoConfig.class)` 装配，确保 auto-config 排序正确）两场景：
- ① 默认：无自定义 resolver → adapter 注册为唯一 `TopicResolver`，`TopicRegistry` 仍存在，adapter 非 `TopicRegistry` 实例（method reference 代理）；
- ② 自定义：业务 `@Bean TopicResolver customTopicResolver()` → adapter back off，只有业务 resolver 作为 `TopicResolver` 候选，`TopicRegistry` 仍存在。

回归：starter-core 现有 slice（`StarterCoreAutoConfigurationTest` / `EventBusExtensionPointTest`）+ IT（`RedisEventBusTopicResolverStandaloneIT` / `RedisEventBusTopicResolverStubIT` / `RedisStreamFidelityIT` / `CoreModulesBoundaryTest` / `ShimInterfaceCompatTest` / `ExampleBootstrapIT`）全绿。

## Refs
- 主 commit：`ec16733 feat(event): P3-1b topic 迁出 → TopicResolver + 发布路径消费点切换`
- review followup commit：`0fb404c fix(event): P3-1b review followup — TopicRegistry 不实现 TopicResolver，adapter @ConditionalOnMissingBean 退让`
- 下游任务：P3-2a（`@Published.topic` 经同一 `TopicResolver` 接入、metadata header 载体）；ADR-0003 §2.2 裁决二；[`09-execution-plan-p3.md`](../09-execution-plan-p3.md) §P3-2a