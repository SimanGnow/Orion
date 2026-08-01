# 2.x-SR-3a · 退役 core event/bus 兼容别名

> 分支：`refactor/2x-sr3a-event-bus-shim-retirement` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-2.x-shim-retirement.md`](../../09-execution-plan-2.x-shim-retirement.md) §SR-3a
> ADR：[`../adr/0007-shim-retirement.md`](../../adr/0007-shim-retirement.md)（2.2 破坏性窗口）
> 类型：refactor（**破坏性**——11 个 `com.orion.core.event` / `.bus` 旧类型已移除）

## 任务摘要

删除 ADR-0007 冻结的 11 个 core event/bus 转发 shim，并把所有活跃生产实现、Spring 装配、测试支撑和 IT 迁到 `orion-api`、`orion-event-core`、`orion-event-bus` 的正式端口。该任务不触及 SR-3b 的旧 `core.@Subscribe` 语义。

## 实现摘要

主 commit：`f527568 refactor(2x-SR-3a): retire core event/bus shims`

### 1. 退役清单与红线

删除以下 11 个 shim 源文件：

- `core.event.{Event, EventProcessingStrategy, EventProcessingMode, DomainEventHandler}`
- `core.event.bus.{EventBus, DomainEventBus, IntegrationEventBus}`
- `core.event.integration.{IntegrationEventConsumer, IntegrationEventTopicProvider, IntegrationEventTypeResolver}`
- `core.event.domain.EventHandlerInvoker`

红线保留：`core.event.DomainEvent`、`core.event.integration.IntegrationEvent`、`core.event.data.{EventData,DomainEventData,IntegrationEventData}`、`ReceivedEventRepository` 与现有转换契约。两个事件基类仅移除了对旧 `core.event.Event` 的 implements 边；`EventData<T>` 改以 `api.event.Event` 为泛型边界，旧数据包装层级继续存在。

### 2. 活跃调用方与兼容载体

- 两个 core 处理策略、`CoreEventConfig`、Redis EventBus、TopicRegistry、IntegrationEventHandlerInvoker 与 FakeEventBus 全部直接依赖新端口。
- Redis listener / PEL recovery 删除旧构造器，测试改为显式传入 `IntegrationEventDeserializer`；consumer 测试显式提供 `consumerId`。
- Starter/Redis Topic Resolver/外部 API IT 的旧总线注入全部改为 `com.orion.event.bus.IntegrationEventBus`。
- 删除只验证旧 shim 双接口行为的 `EventTypeShimCompatTest` 与 `ShimInterfaceCompatTest`；保留的 P2-3 默认 invoker 行为、数据包装契约改由独立测试承载。

### 3. 长期防回归

- 新增 `EventBusShimRetirementGuardTest`：逐项检查 11 个源文件不存在、Java 源中的精确删除集 FQN/字符串为零、各 manifest 同包内的简单名 extends/implements/泛型边界为零，并显式核对 `Event` 的三条历史依赖边。
- `ShimImportMigrationGuardTest` 白名单仅剩 SR-3b 负责的 `LegacyCoreSubscribeEvent`。
- `ArchitectureRules` 移除 event-bus-redis 对 `core.event.bus` 的允许项；`PackageCycleTest` 通过 ArchUnit 官方 refreeze 更新既有 frozen cycle 的摘要计数（58→56），没有新增 baseline。

## 验收清单（来自 09-2.x §SR-3a）

| 验收项 | 状态 | 证据 |
| --- | --- | --- |
| ① 11 个 manifest 别名文件不存在；删除集编译引用与反射/字符串引用归零 | ✅ | `EventBusShimRetirementGuardTest#manifestSourceFilesAreGone` / `#noRetiredTypeReferencesInJavaSources`；独立 Java 与 pom/resource 精确 FQN 扫描均无输出 |
| ② `core.event.Event` 的 DomainEvent、IntegrationEvent、EventData 三条边全部切为 API 契约 | ✅ | `EventBusShimRetirementGuardTest#retainedEventTypesNoLongerDependOnRetiredEvent` + `EventRedlineContractTest` |
| ③ core / spring / test-support / starter 编译闭合 | ✅ | 相关模块编译、focused starter/fake 回归与全量 reactor 均绿 |
| ④ P2-3 默认 invoker 对纯 API DomainEvent 的行为覆盖独立存在 | ✅ | `DefaultInvokerDispatchIT` |
| ⑤ RedisEventBus / TopicRegistry / Invoker / Fake* 仅用新端口，Redis starter 装配回归绿 | ✅ | 选定 Redis/MySQL Testcontainers IT、starter-redis IT、Fake 单测均绿 |
| ⑥ SR-1 载体白名单 event/bus 条目全销账，数据包装类未误删 | ✅ | `ShimImportMigrationGuardTest` + `EventRedlineContractTest` |
| ⑦ 全量 reactor 零红 | ✅ | `mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository clean install` → exit=0 |
| ⑧ 删除集测试编译闭合，不将断链遗留给 SR-3b | ✅ | 删除 `ShimInterfaceCompatTest` / shim 部分 `EventTypeShimCompatTest`，迁移所有 Topic Resolver/Starter IT 注入；全量 reactor 通过 |

## 测试结果

| 测试套件 | 类型 | 状态 |
| --- | --- | --- |
| `DefaultInvokerDispatchIT` + `EventRedlineContractTest` | P2-3 / 红线契约迁移 | ✅ |
| `EventBusShimRetirementGuardTest` + `ShimImportMigrationGuardTest` | 源码退役与 SR-1 回归守卫 | ✅ |
| `FakeDomainEventBusTest` + `FakeIntegrationEventBusTest` | test-support 端口回归 | ✅ |
| `StarterCoreAutoConfigurationTest` / `TopicResolverWiringTest` / `EventBusExtensionPointTest` | core starter focused | ✅ |
| SR-3a Redis/MySQL Testcontainers IT（starter、外部 API、topic resolver、stream/replay/fidelity） | 真实适配器与装配回归 | ✅ |
| `StarterRedisAutoConfigurationTest` / `StarterRedisCoreCompositionTest` / `StarterRedisBootIT` | Redis starter Testcontainers | ✅ |
| `PackageCycleTest`（refreeze 后关闭 refreeze 复验） | ArchUnit frozen baseline | ✅ |
| 全量 reactor `mvn clean install` | 编译 + 单测 + IT | ✅（exit=0） |

## TDD 证据

| 验收项 | RED | GREEN |
| --- | --- | --- |
| ①②（退役 manifest、FQN/字符串、同包简单名、三条 Event 边） | 新增守卫后运行 `mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository -pl orion-integration-test -am -Dtest=EventBusShimRetirementGuardTest -Dsurefire.failIfNoSpecifiedTests=false test`；4 个用例全部预期失败，分别列出 11 个文件、活跃 FQN、同包简单名和三条依赖边 | 删除/迁移后用同命令及 `DefaultInvokerDispatchIT,EventRedlineContractTest,ShimImportMigrationGuardTest` 组合回归，9 个测试全绿 |
| ④⑥（可观察行为与红线） | —（从被删 shim 测试迁出的既有覆盖） | `DefaultInvokerDispatchIT` + `EventRedlineContractTest` 先于删除执行 GREEN，随后全量回归仍绿 |
| ⑦（ArchUnit baseline） | 首次全量构建暴露 frozen cycle 的摘要从 58 变为 56，`PackageCycleTest` 因旧精确记录失效而红；未将 store 清空或手改扩大 | 临时启用 `freeze.refreeze=true` 由 ArchUnit 重生成记录、恢复 `false` 后单测 GREEN；最终全量 `clean install` exit=0 |

## Review followup closure（2026-07-28）

本次按 `57b4568..908a3d8` 复核 SR-3a。可追溯的上游 P0 是 SR-0 r11 的「SR-3a 不得把删除集测试编译断链留给 SR-3b」；本次同时修复了复核发现的验收追溯问题。三个原子事项均已关闭，未使用例外。

| Finding | 处置 | 关闭证据 |
| --- | --- | --- |
| SR3A-P0-01（SR-3a→SR-3b 测试编译闭合） | ✅ CLOSED | `f527568` 已删除 `ShimInterfaceCompatTest` / shim 部分 `EventTypeShimCompatTest`，并把三个 `RedisEventBusTopicResolver*IT` 的总线注入迁到新端口；`EventBusShimRetirementGuardTest`、`ShimImportMigrationGuardTest` 及包含三条 Topic Resolver IT 的 Redis/MySQL 回归均绿。 |
| SR3A-P1-02（执行/验收追溯一致性） | ✅ CLOSED | 实施计划 26 个已执行步骤均已回填；本记录与验收索引同时列出实现 commit `f527568` 和验收记录 commit `908a3d8`。 |
| SR3A-P2-03（执行日期） | ✅ CLOSED | r17 与验收索引均改为提交事实日期 2026-07-28（`f527568` / `908a3d8` 的 author timestamp）。 |

复核命令与结果：

- `mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository -pl orion-integration-test -am -Dtest=DefaultInvokerDispatchIT,EventRedlineContractTest,EventBusShimRetirementGuardTest,ShimImportMigrationGuardTest -Dsurefire.failIfNoSpecifiedTests=false test` → exit=0。
- 含 `StarterAllAggregationShellIT`、`ExternalApiIntegrationEventIT`、三个 `RedisEventBusTopicResolver*IT`、`RedisStreamRecoveryIT`、`RedisReplayIdempotencyIT` 与 `RedisStreamFidelityIT` 的 Testcontainers 回归 → exit=0。
- `StarterRedisAutoConfigurationTest`、`StarterRedisCoreCompositionTest`、`StarterRedisBootIT` 的 Redis/MySQL Testcontainers 装配回归 → exit=0。
- `PackageCycleTest` → exit=0；删除集精确 FQN 的 Java（排除退役守卫自身）与 pom/resource 扫描均无输出。
- `python3 .claude/skills/review-followup-closure/scripts/consistency_sweep.py --root /Users/simanone/Developer/Java/Orion --config /private/tmp/sr3a-consistency-sweep.json` → 15/15 PASS。

## 已知遗留

1. **SR-3b 语义仍保留** — `core.@Subscribe` 的反射读取与 `LegacyCoreSubscribeEvent` 不属于本任务，白名单只为这一条保留，待 SR-3b 处理。
2. **历史文档命中不阻塞本次退役** — 精确 FQN 在实施计划、历史验收和本任务守卫本身仍会出现；它们不是可编译/资源引用。migration 的终态收口仍由 SR-4b 负责。
3. **测试总数不在本任务重定** — 本任务删除了兼容测试并新增守卫/行为测试，按既定约定只以零红验证；统一基线与 5x 门禁由 SR-4b 重定。

## Refs

- 实现 commit：`f527568`
- 验收记录 commit：`908a3d8`
- 上游：SR-0（ADR-0007）、SR-1（import 迁移）、SR-2（壳模块退役）
- 下游：SR-3b（lock/application/outbox 别名与 legacy `@Subscribe`）；SR-4b（migration 收口与基线重定）
