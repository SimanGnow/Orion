# P1-6 拆分 orion-redis → event-bus-redis + lock-redis + event-bus-inmemory

> 分支：`refactor/p1-6-split-redis` · 状态：✅ 已验收（review 已 followup）
> 计划章节：[`../09-execution-plan.md`](../../09-execution-plan.md) §P1-6
> 架构规约：[`../02-architecture.md`](../../02-architecture.md) §1
> 镜像：P1-4/P1-5 的 `@Deprecated extends` shim + ArchUnit allow-list 套路

## 任务摘要

`orion-redis` 同时承载「Redis Stream 集成事件总线」与「Redisson 分布式锁」两类技术职责（违反 SRP），`orion-infrastructure` 还残留 P0-8 的内存总线实现。P1-6 按职责拆为三个独立模块，`orion-redis` 退化为 `@Deprecated` 聚合壳，并清空 `orion-infrastructure` 残留。分四步落地，每步独立 checkpoint。

**依赖取舍（Pragmatic，已与用户确认）**：目标 `*-core` 模块仅有接口，redis/inmemory 代码用到的抽象（integration consumer/topic-provider/type-resolver/deserializer、`GsonKit`、`EventProcessingStrategy`、`EventHandlerInvoker`、`OrionLockException`）仍在 `orion-core`。本轮新模块**暂依赖 `orion-core`**、行为不变；ArchUnit 在代码层守卫 bus∌lock、lock∌event。深度 `*-core` 解耦留待 P1-9 收口（见 README §跨任务通用遗留）。

## 实现摘要

| Step | commit | 内容 |
| --- | --- | --- |
| 1 | `ae74883` | 抽出 `orion-event-bus-inmemory`（`com.orion.eventbus.inmemory`） |
| 2 | `1b5d1e1` | 抽出 `orion-lock-redis`（`com.orion.lock.redis`） |
| 3 | `83ef659` | 抽出 `orion-event-bus-redis`（`com.orion.eventbus.redis`） |
| 4 | `4217bc9` | `orion-redis` 退化为 `@Deprecated` 聚合壳 + aliases |
| fix | `4adee11` | lock-core ArchUnit 规则排除 `com.orion.lock.redis` 子包 |

### 1. orion-event-bus-inmemory
`InMemoryEventBus` / `NoOpIntegrationEventBus` / `SimpleEventBusManager`（+ 单测）迁至 `com.orion.eventbus.inmemory`；`orion-infrastructure` 三类改为 `@Deprecated extends` 转发壳；starter `EventBusConfig` / `DomainEventAutoConfig` import 改新包。deps：`orion-core` + `spring-context`(provided，供 `EventHandlerInvoker→ClassKit` 的 `AopUtils`)。

### 2. orion-lock-redis
`RedisDistributedLock` 迁至 `com.orion.lock.redis`；锁 autoconfig 摘出为 `OrionLockRedisAutoConfig`。deps：`orion-lock-core` + `orion-core`(`OrionLockException`) + `redisson-spring-boot-starter`；**不引** `spring-boot-starter-data-redis`。

### 3. orion-event-bus-redis
`bus/*`（5 类）+ `RedisStreamConsumerAutoConfig` + `RedisStreamProperties` 迁至 `com.orion.eventbus.redis(.config[.properties])`；总线 autoconfig 摘出为 `OrionEventBusRedisAutoConfig`（6 bean + `@Import` consumer + `@EnableScheduling`）。deps：`orion-event-core` + `orion-core` + `orion-api` + `spring-boot-starter-data-redis`；**不引** redisson。3 个 redis/lock IT import 迁新包（Fidelity 改用 `OrionEventBusRedisAutoConfig`）。

### 4. orion-redis 聚合壳
pom 仅依赖 `orion-event-bus-redis` + `orion-lock-redis`；`com.orion.redis.*` 9 类全为 `@Deprecated extends` 转发壳；`OrionRedisAutoConfig` 退化为 `@Import` 两新 autoconfig + 启动 deprecation WARN（无 `@Bean`，避免与新模块重复注册）。删除 orion-redis 旧测试（SUT 迁出，覆盖转移）。

### ArchUnit
新增 `eventBusInmemoryOnlyAllowedDeps` / `lockRedisOnlyAllowedDeps` / `eventBusRedisOnlyAllowedDeps`；`lockCoreOnlyAllowedDeps` 排除 `com.orion.lock.redis..` 子包；放宽 infra-residual allow-list 容纳转发壳。`orion-integration-test` 增三新模块 test 依赖使规则非空。

## 验收清单（来自 09-execution-plan.md §P1-6）

| 验收项 | 状态 | 验证 |
| --- | --- | --- |
| 仅引 `orion-event-bus-redis`（不引 lock）→ 无 Redisson Bean | ✅ | bus pom 无 redisson 依赖；`eventBusRedisOnlyAllowedDeps` 守卫 ∌ `org.redisson`；Redisson 仅 lock 模块引入 |
| 仅引 `orion-lock-redis`（不引 bus）→ 无 Redis Stream container | ✅ | lock pom 无 `spring-boot-starter-data-redis`；`OrionLockRedisAutoConfig` 仅注册锁 bean，无 `StreamMessageListenerContainer` |
| 仅引 `orion-event-bus-inmemory` → 无需 Redis / Redisson | ✅ | inmemory pom 仅 `orion-core` + spring-context(provided)，无 redis/redisson |
| 旧 `orion-redis` 依赖路径仍能编译运行 + 启动 deprecation warning | ✅ | 全 24 模块 install 成功；`com.orion.redis.*` `@Deprecated` 壳；`OrionRedisAutoConfig` 壳 `@Import` 新 autoconfig + 启动 WARN；P0-9 经 starter→orion-redis 链路全绿。**review followup [P1]**：旧类型 `RedisStreamProperties` 补兼容 bean（见下「review followup 修复对照」） |
| P0-9 测试套件全部通过 | ✅ | `orion-integration-test verify` **60 tests, 0 failures**（含迁移后 RedisStreamRecoveryIT 8 / RedisStreamFidelityIT 2 / RedisLockReleaseIT 5） |

## 测试结果

| 测试/检查 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `mvn clean install -DskipTests`（全 24 模块）| compile + enforcer | — | ✅ |
| `orion-event-bus-inmemory` `InMemoryEventBusTest` | H2-free 单测 | 6 | ✅ |
| `CoreModulesBoundaryTest` / `InfrastructureSplitBoundaryTest` / `ModuleBoundaryTest` | ArchUnit | 3 / 8 / 1 | ✅ |
| `orion-integration-test`（P0-9 全量）| Testcontainers MySQL/Redis + H2 + ArchUnit | 60 | ✅ 0 failures |

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| 新模块仅依赖 `*-core` + JDK | 暂依赖 `orion-core`（Pragmatic） | 抽象仍在 orion-core；P1-9 前另开收口任务搬迁后收窄（README §跨任务通用遗留） |
| `orion-event-bus-inmemory` 仅 `orion-event-core` + JDK | + `orion-core` + `spring-context`(provided) | `InMemoryEventBus` 用 `EventProcessingStrategy`/`EventHandlerInvoker`（core）；`EventHandlerInvoker→ClassKit` 运行期需 `AopUtils`(spring-aop) |
| `com.orion.lock.redis` 包 | 同（计划指定） | 但落在 lock-core 命名空间子包，需 `lockCoreOnlyAllowedDeps` 排除该子包（fix `4adee11`） |
| orion-redis 旧测试 | 删除 | SUT 迁出，覆盖转移到新模块 + Testcontainers IT；连带清除既有失败测试（README §1a/§1b） |

## P1 / P2 review followup 修复对照

commit：`5d12032` fix(eventbus): P1-6 review followup [P1] — orion-redis 旧类型 RedisStreamProperties 兼容 bean

### P1 旧类型 `RedisStreamProperties` 作为 Spring bean 不可注入
**根因**：Step 4 把旧 `com.orion.redis.config.properties.RedisStreamProperties` 做成仅 `extends` 新类型的别名（**无 bean 注册**）；新 `OrionEventBusRedisAutoConfig` 只经 `@EnableConfigurationProperties` 注册**新类型** bean。存量业务方仍 `@Autowired com.orion.redis.config.properties.RedisStreamProperties` 时启动报「no bean of that type」，与「旧依赖路径可运行」承诺不符。
**修复**：`OrionEventBusRedisAutoConfig` 改为显式 `@Bean @Primary @ConfigurationProperties("orion.redis.stream")` 注册新类型；`OrionRedisAutoConfig` 聚合壳新增 `legacyRedisStreamProperties` bean——旧类型实例，从新 primary bean `BeanUtils.copyProperties`（同一份配置）。旧类型注入命中兼容 bean；新类型注入有两候选（新 + 旧 is-a 新）但经 `@Primary` 解析、无 `NoUniqueBeanDefinitionException`。新增 `RedisStreamPropertiesCompatTest`（`ApplicationContextRunner`）覆盖两路注入。

**followup 验证（JDK21）**：全 24 模块 install；`RedisStreamPropertiesCompatTest` 绿；P0-9 全量 60 tests 0 failures（`RedisStreamFidelityIT` 仍绿，确认 `@Primary` 不影响真总线装配）。

## Refs
- Step commits：`ae74883`（inmemory）/ `1b5d1e1`（lock-redis）/ `83ef659`（event-bus-redis）/ `4217bc9`（shell）/ `4adee11`（arch fix）
- review followup：`5d12032`（[P1] 旧类型 RedisStreamProperties 兼容 bean）
- 前置任务：P1-3（*-core）+ P0-7 + P0-8
- 下游：P1-7 starter 拆分（`starter-redis` 依赖两新模块，不再依赖 orion-redis）；P1-9 Clean 收口搬迁抽象
