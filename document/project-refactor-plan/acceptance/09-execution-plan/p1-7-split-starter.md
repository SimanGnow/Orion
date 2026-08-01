# P1-7 Starter 拆分：starter-core / starter-jpa / starter-redis + starter-all 兼容壳

> 分支：`refactor/p1-7-split-starter` · 状态：✅ 已验收（review 已 followup ×1）
> 计划章节：[`../09-execution-plan.md`](../../09-execution-plan.md) §P1-7
> 架构规约：[`../02-architecture.md`](../../02-architecture.md) §4 · 问题来源：[`../06-issue-mapping.md`](../../06-issue-mapping.md) 4.2
> 前置：P1-6（`orion-redis` → event-bus-redis + lock-redis + event-bus-inmemory）

## 任务摘要

旧 `orion-spring-boot-starter`（全家桶）把 core / jpa / redis 三类技术栈耦合在一个 starter，业务方即便只用内存总线也被迫拉入 MySQL + Redis 全套依赖。P1-7 按技术栈拆为三个按需 starter（`starter-core` / `starter-jpa` / `starter-redis`），旧 starter 退化为纯聚合 jar（`starter-all`），仅依赖三者、与 1.x 全家桶等价。`starter-redis` 依赖 P1-6 的 `orion-event-bus-redis` + `orion-lock-redis`，**不再**依赖整体 `orion-redis`。

**依赖取舍（沿用 P1-6 Pragmatic）**：本轮不动 P1-6 遗留的「新 redis/inmemory 模块临时依赖 `orion-core`」——深度 `*-core` 解耦留待 P1-9 收口（见 README §跨任务通用遗留 #7）。

## 实现摘要

| Step | commit | 内容 |
| --- | --- | --- |
| 1 | `29f301a` | 抽出 `orion-spring-boot-starter-core`（`OrionAutoConfig` + Mediator/EventBus/properties；依赖 orion-core + orion-spring + event-bus-inmemory，**不含** orion-infrastructure） |
| 2 | `85d3e5a` | 抽出 `orion-spring-boot-starter-jpa`（`OrionJpaStarterAutoConfig`；叠加 outbox/JPA 持久化事件链） |
| 3 | `50ee786` | 抽出 `orion-spring-boot-starter-redis`（无 src/main，委托 event-bus-redis + lock-redis 模块自带 imports） |
| 3a | `920146d` | event-bus-redis：`RedisStreamConsumerAutoConfig` 升为顶层 `@AutoConfiguration`（见「设计偏差记录」） |
| 4 | `f66ec81` | 旧 `orion-spring-boot-starter` 退化为 starter-all 聚合壳 |

### 1. AutoConfiguration.imports 按模块自带（无重复导入）

旧全家桶 starter 在 1.x（`1dd710a`）的 imports 仅声明 `OrionAutoConfig`，jpa/redis/lock 经各依赖模块自带 imports 传递激活。P1-7 保持同一机制，把激活集分散到各 starter / 模块，聚合壳**不再**持有任何 imports：

| 来源 | imports 条目 |
| --- | --- |
| `starter-core` | `com.orion.starter.autoconfigure.OrionAutoConfig` |
| `starter-jpa` | `com.orion.starter.jpa.OrionJpaStarterAutoConfig` |
| `orion-event-bus-redis`（starter-redis 传递） | `OrionEventBusRedisAutoConfig` + `RedisStreamConsumerAutoConfig` |
| `orion-lock-redis`（starter-redis 传递） | `OrionLockRedisAutoConfig` |
| `orion-spring-boot-starter`（聚合壳） | **无**（无 src/main，仅 pom 聚合三 starter） |

并集 = 1.x 经旧壳激活的全部 autoconfig，故旧依赖路径行为不变。

### 2. starter-all 聚合壳（Step 4）

`orion-spring-boot-starter/pom.xml` 仅依赖 `starter-core` + `starter-jpa` + `starter-redis`（传递闭包与原全家桶一致）；保留 `spring-boot-starter-web` 为 `optional`（维持 1.x：不向业务方传递）；删除直接依赖（orion-core/infrastructure/event-bus-inmemory/redis/jpa/outbox-*）与无源码模块用不到的 `spring-boot-starter` / `configuration-processor` / lombok / test / compiler-plugin。

## 验收清单（来自 09-execution-plan.md §P1-7）

| 验收项 | 状态 | 验证 |
| --- | --- | --- |
| 仅依赖旧 `orion-spring-boot-starter` → 启动行为与 1.x 一致 | ✅ | 壳聚合三 starter，imports 并集 = 1.x 激活集（见实现摘要 §1）；`orion-example`（依赖本壳）全量 reactor 编译通过；P0-9 全量 60 tests 全绿 |
| 仅依赖 `starter-core` → 无需 MySQL / Redis（仅 inmemory bus） | ✅ | `StarterCoreAutoConfigurationTest`：装配 `IMediator`/`EventBus`/`EventHandlerInvoker`，不出现 `eventPublisherListener`/`domainEventCollector`/`domainEventBatchProcessor`/`integrationEventHandlerInvoker`；core pom 无 orion-infrastructure/jpa/redis |
| 仅依赖 `starter-jpa` → 需 H2/MySQL 不需 Redis | ✅ | `StarterJpaAutoConfigurationTest`×2：JPA 替身就绪时装配 outbox 链 + 集成 invoker，无 `ReceivedEventRepository` 时 invoker 退让；jpa pom 无 redis；真库端到端由 P0-9 outbox IT 覆盖 |
| 仅依赖 `starter-redis` → 需 Redis 不需 MySQL | ✅ | `StarterRedisAutoConfigurationTest`：无 `IntegrationEventConsumer` 时 `RedisEventBus` 在、`RedisStreamListener`/`StreamMessageListenerContainer` 退让、上下文起；redis pom 依赖 event-bus-redis + lock-redis（**不**依赖 orion-redis）；真容器由 `RedisStreamFidelityIT`/`RedisLockReleaseIT` 覆盖 |
| P0-9 测试套件全部通过 | ✅ | `orion-integration-test` **60 tests, 0 failures** |

## 测试结果

| 测试/检查 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `mvn -DskipTests clean install`（全量 reactor）| compile + enforcer | 26 项 SUCCESS | ✅ |
| `StarterCoreAutoConfigurationTest` + `EventBusExtensionPointTest` | H2-free 单测 | 1 + 5 | ✅ |
| `StarterJpaAutoConfigurationTest` | mock 替身单测 | 2 | ✅ |
| `StarterRedisAutoConfigurationTest` | mock 连接工厂单测 | 1 | ✅ |
| `orion-integration-test`（P0-9 全量）| Testcontainers MySQL/Redis + H2 + ArchUnit | 60 | ✅ 0 failures |

其中 `RedisStreamFidelityIT` 2 / `RedisStreamRecoveryIT` 8 / `RedisLockReleaseIT` 5 真容器端到端绿，确认 Step 3a 的 autoconfig 升级未破坏真总线/PEL 恢复装配。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| `starter-redis` 增各自 `*AutoConfigurationTest` | 同（断言「无消费者退让、可独立启动」路径）+ 顺带把 `RedisStreamConsumerAutoConfig` 升为顶层 `@AutoConfiguration`（`920146d`） | starter-redis 无 src/main，autoconfig 委托 event-bus-redis 模块 imports；原 consumer 是被 `@Import` 的 `@Configuration`，其 `listenerContainer` 用 `@ConditionalOnBean(RedisStreamListener)` 引用同组 autoconfig 内 bean——命中 Spring 同组 `@ConditionalOnBean` 反模式。改为独立 `@AutoConfiguration(after=…)` + 门控 `@ConditionalOnBean(IntegrationEventConsumer)`（用户侧 bean，求值可靠） |
| 新模块仅依赖 `*-core` | 沿用 P1-6 Pragmatic：暂依赖 `orion-core` | 抽象仍在 orion-core；本任务**不**清理，留 P1-9 收口（README §7） |

## 已知遗留

1. **P1-6 Pragmatic：新 redis/inmemory 模块临时依赖 `orion-core`** — 本任务沿用、不清理。**触发清理**：P1-9 Clean 收口（README §跨任务通用遗留 #7）。
2. **`orion-example/pom.xml` 未提交的 2 行清理**（`mysql.version` 局部覆盖）— 与本任务无关，持续 dirty。**触发清理**：P1-8 example 拆分（README §3）。
3. **`.graphify_*.json` / `graphify-out/` 噪声未入 `.gitignore`** — 持续出现在 `git status`（README §5）。

## P1 / P2 review followup 修复对照

followup commit：`47072a5` fix(eventbus): P1-7 review followup [P1] — RedisEventBus 显式排在 core NoOp fallback 之前

### P1 仅引 starter-redis 可能装配到 NoOpIntegrationEventBus 而非 RedisEventBus

**反馈**：starter-redis 依赖 starter-core，故业务方仅引 starter-redis 时 core 的 `OrionAutoConfig`→`EventBusConfig` 也在场。core 在缺 `IntegrationEventBus` 时注册 `NoOpIntegrationEventBus`（`@ConditionalOnMissingBean(IntegrationEventBus)`），redis 的 `RedisEventBus` 同条件；二者无明确 ordering，core fallback 先注册时 RedisEventBus 退让——业务方拿到 NoOp（静默不发 Redis），违反验收项「仅依赖 starter-redis → 使用 Redis」。原 `StarterRedisAutoConfigurationTest` 只加载 redis autoconfig、不含 core starter，覆盖不到该组合。

**根因**：跨 autoconfig 的 `@ConditionalOnMissingBean` 竞争，结果取决于 autoconfig 处理顺序。修复前「RedisEventBus 胜出」**仅靠** autoconfig 排序的 FQN 字母序巧合（`com.orion.eventbus.redis…OrionEventBusRedisAutoConfig` < `com.orion.starter…OrionAutoConfig`，redis 恰先注册）——属潜在缺陷而非已发作，但重命名/换包即可静默翻转。

**修复**：
1. `OrionEventBusRedisAutoConfig` 加 `@AutoConfigureBefore(name = "com.orion.starter.autoconfigure.OrionAutoConfig")`，把隐式字母序改为显式拓扑约束（redis bus 先于 core fallback 装配）。`name` 形式避免 event-bus-redis 对 starter-core 的反向编译依赖；starter-core 缺席（裸用 event-bus-redis）时约束自动忽略，RedisEventBus 照常注册。
2. 新增 `StarterRedisCoreCompositionTest`：加载真实组合 `OrionAutoConfig` + `OrionEventBusRedisAutoConfig` + `RedisStreamConsumerAutoConfig`，断言 `IntegrationEventBus` 装配为 `RedisEventBus`、无 `NoOpIntegrationEventBus`，钉死跨 starter 组合契约。

**followup 验证（JDK 21）**：全量 reactor install 26 项 SUCCESS；`StarterRedisCoreCompositionTest` + `StarterRedisAutoConfigurationTest` 2 tests 绿；`orion-integration-test` 60 tests 0 failures（`RedisStreamFidelityIT` 真容器仍绿，确认 ordering 注解不破坏真总线装配）。

## Refs

- Step commits：`29f301a`（core）/ `85d3e5a`（jpa）/ `50ee786`（redis）/ `920146d`（eventbus consumer autoconfig 升级）/ `f66ec81`（starter-all 壳）
- review followup：`47072a5`（[P1] RedisEventBus 排序先于 core NoOp fallback + 组合回归测试）
- 前置任务：P1-2 ~ P1-6
- 下游：P1-8 拆分 `orion-example`；P1-9 Clean 收口（新模块摘 `orion-core`）
