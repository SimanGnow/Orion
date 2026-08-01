# 2.x-SR-3b · 退役 core lock/application/outbox 兼容别名

> 分支：`refactor/2x-sr3b-lock-application-outbox-shim-retirement` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-2.x-shim-retirement.md`](../../09-execution-plan-2.x-shim-retirement.md) §SR-3b
> ADR：[`../adr/0007-shim-retirement.md`](../../adr/0007-shim-retirement.md)（2.2 破坏性窗口）
> 类型：refactor（**破坏性**——14 个 `com.orion.core` lock/application/outbox 旧类型已移除）

## 任务摘要

删除 ADR-0007 冻结的 14 个 core 兼容 shim，并将活跃 Filter、Handler 扫描和集成事件 topic 解析收口到保留 API。删除唯一的 `core → outbox` shim 依赖后，包循环从 ArchUnit frozen baseline 升级为直接硬规则。

## 实现摘要

实现 commit：

- `c3bed17 refactor(2x-SR-3b): migrate mediator filters and handler annotations`（2026-07-28）
- `ebd0775 refactor(2x-SR-3b): retire legacy Subscribe resolution`（2026-07-28）
- `cea8268 refactor(2x-SR-3b): retire lock application outbox shims`（2026-07-28）

### 1. 精确删除集与红线

以下 14 个源文件已原子删除：

- `core.lock.{DistributedLock,LockAdapter}`、`core.exception.OrionLockException`
- `core.application.{Command,Query,Request}`、`core.application.annotation.{CommandHandler,QueryHandler,Subscribe}`、`core.application.mediator.PipelineBehavior`
- `core.domain.EntityId`
- `core.outbox.{WorkerIdGenerator,DefaultWorkerIdGenerator,OutboxRepository}`

红线保留：`core.event.integration.IntegrationEvent`、`ReceivedEventRepository`、event-data 包装家族、`core.outbox.OutboxEventEntity`、`OutboxEventFactory`、`RequestHandler`、`IMediator`、`CommandLock`、`LockConfig`、`PipelineBehaviorRegistry` 与真实 query-JPA 类型。前述 query-JPA / `OutboxEventEntity#getEventType()` 表述是 SR-3b 验收当日的范围快照：`getEventType()` 当时按 ADR 保留至 3.0，`ReadDb` / `QueryDslHelper` 当时不在 SR-3b 删除集；该两项结论已被 ADR-0007 于 2026-07-28 作出的 SR-4a 扩展裁决取代。SR-4a 实际删除了旧方法与四个 JPA/query-JPA API，而 `QuerydslWrapper` 和 `orion-query-jpa` 模块仍保留。

新增 `LockApplicationOutboxShimRetirementGuardTest`，持续检查 14 个源文件、精确 FQN/反射或资源/POM 引用、同包简单名继承边，以及 `PipelineBehaviorRegistry` / legacy `@Subscribe` 运行时分支均不存在。守卫自身是精确 FQN 扫描的唯一排除项；Java 注释会先剥离，文档历史命中不被误判为活跃引用。

### 2. Filter 与 handler 收口

- `LoggingBehavior`、`ValidationBehavior`、`CommandLockBehavior` 已直接实现 `Filter<Exchange<Request>>`，顺序仍为 100 / 150 / 200。
- 直接 Filter 保持原有异常语义：下游运行时异常透传、下游 checked exception 包为 `RuntimeException`；锁获取和 `LockAdapter.close()` 的 checked exception 不被该适配层二次包装。
- `EventBusConfig` 直接交给 `InMemoryEventBus` 所有 Filter；事件筛选唯一由 `@FilterType(EVENT)` 负责。
- `PipelineBehaviorRegistry` 保留 `addFilter` / `getFilters`、缓存与顺序逻辑，已删除 `addBehavior` / `getBehaviors` 和 `PipelineBehavior` 兼容分支。
- `HandlerRegistry` 和 `OrionHandlerBeanDefinitionRegistrar` 仅识别 API 的 `@CommandHandler` / `@QueryHandler`。API 两个 handler 注解没有 `value` 成员，因此没有引入不存在的自定义 bean-name 契约。

### 3. Topic 解析收口

- `IntegrationEvent` 只读取 API `@Subscribe`；没有注解时维持类名 topic fallback。
- `TopicRegistry` 移除了 core `@Subscribe` 回退；`LegacyCoreSubscribeEvent` 与旧语义断言已删除，保留 API 注解、默认类名、`@Published` 与自定义 resolver 的回归。
- Redis 与 Kafka 保持冻结谓词 `resolved != null && !resolved.isEmpty()`：非空自定义 resolver 可覆盖空 `@Published.topic`；`null` / `""` 进入既有 fail-fast/LOCAL 分支；空白字符串仍被原样视为有效自定义 topic。
- SR-1 最后的 `LegacyCoreSubscribeEvent` carrier exception 已从 `ShimImportMigrationGuardTest` 移除。

### 4. 架构收口

- `orion-core` 已删除对 `orion-outbox-core` 的 shim-only 依赖；Worker ID 行为测试迁到 integration-test 并直接使用 `com.orion.outbox.core.port.DefaultWorkerIdGenerator`。
- 在 `freeze.refreeze=true` 的一次官方 ArchUnit refreeze 中，旧 UUID violation 文件由 ArchUnit 写为空；随后恢复 `freeze.refreeze=false`。
- `PackageCycleTest` 现在直接执行 `slices().matching("com.orion.(*)..").should().beFreeOfCycles()`，不再使用 frozen wrapper。保留的 `stored.rules` 映射和空 UUID 文件仅作可审计历史，已不参与该直接规则。

## 验收清单（来自 09-2.x §SR-3b）

| 验收项 | 状态 | 证据 |
| --- | --- | --- |
| ① 14 个 lock/application/outbox manifest 别名逐项销账 | ✅ | `LockApplicationOutboxShimRetirementGuardTest#manifestSourceFilesAreGone`，全量 reactor 编译通过 |
| ② 三个 behavior 和 EventBusConfig 迁为直接 Filter，顺序及异常/锁语义不变 | ✅ | `LoggingBehaviorTest`、`ValidationBehaviorTest`、`CommandLockBehaviorTest`、`MediatorFilterChainTest`、`StarterCoreAutoConfigurationTest` |
| ③ `PipelineBehaviorRegistry` 保留 Filter 核心实现，Mediator 装配未误删 | ✅ | 守卫的 runtime-branch 检查与 mediator/starter 回归均绿 |
| ④ handler discovery 仅识别 API 注解 | ✅ | `HandlerRegistry` / registrar API-only 实现与 starter 扫描回归 |
| ⑤ legacy `core.@Subscribe` 回退清理后 topic 解析行为不变 | ✅ | `TopicResolverTest`、Kafka publish 单测、三组 Redis resolver IT、`PublishedMissingTopicFailFastIT` |
| ⑥ 删除集 FQN/反射/资源/POM 与同包简单名边归零 | ✅ | 退役守卫四个用例 GREEN；`ShimImportMigrationGuardTest` 无 carrier whitelist |
| ⑦ `PackageCycleTest` 无 frozen 豁免，直接规则全绿 | ✅ | 官方 refreeze 后恢复 `false` 复验；直接 `PackageCycleTest` + `MavenReactorCycleTest` GREEN |
| ⑧ 依赖和架构规则收窄后全仓构建零红 | ✅ | 架构组合回归、Redis/MySQL Testcontainers 套件与完整 `clean install` 均 exit=0 |

## 测试结果

| 测试套件 | 类型 | 状态 |
| --- | --- | --- |
| `LockApplicationOutboxShimRetirementGuardTest` 初次运行 | TDD 退役 guard RED | ✅ 预期 RED：4 个用例分别发现 manifest、FQN、同包边与 legacy 分支 |
| `LoggingBehaviorTest` / `CommandLockBehaviorTest` / `ValidationBehaviorTest` / `MediatorFilterChainTest` / `StarterCoreAutoConfigurationTest` | Filter、handler 与 starter 迁移 | ✅ |
| `TopicResolverTest` / `KafkaEventBusPublishTest` / `RedisEventBusTopicResolver{Standalone,StarterCore,Stub}IT` / `PublishedMissingTopicFailFastIT` | API topic 与 resolver 语义 | ✅ |
| `LockApplicationOutboxShimRetirementGuardTest` / `ShimImportMigrationGuardTest` / `DefaultWorkerIdGeneratorTest` / `PackageCycleTest` / `CoreModulesBoundaryTest` / `MavenReactorCycleTest` | 源码退役、端口、架构 | ✅ |
| `RedisEventBusTopicResolver{Standalone,StarterCore,Stub}IT`、`RedisStreamRecoveryIT`、`RedisReplayIdempotencyIT`、`RedisStreamFidelityIT`、`RedisLockReleaseIT`、Outbox 状态/并发/租约/启动 IT | 真实 Redis/MySQL Testcontainers | ✅ |
| 全量 reactor `mvn clean install` | 编译 + 单测 + IT（含 Testcontainers） | ✅（exit=0） |

关键命令与结果：

```bash
# 先于生产代码迁移的预期 RED
mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=LockApplicationOutboxShimRetirementGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
# 结果：预期失败；四个守卫用例均给出待退役证据。

# 直接 Filter 与 handler/starter focused GREEN
mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-core,orion-spring,orion-spring-boot-starter-core -am \
  -Dtest=LoggingBehaviorTest,CommandLockBehaviorTest,ValidationBehaviorTest,MediatorFilterChainTest,StarterCoreAutoConfigurationTest \
  -Dsurefire.failIfNoSpecifiedTests=false test

# 删除后的 guard、端口和直接包循环 GREEN
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-core,orion-integration-test -am \
  -Dtest=LockApplicationOutboxShimRetirementGuardTest,DefaultWorkerIdGeneratorTest,ShimImportMigrationGuardTest,PackageCycleTest,CoreModulesBoundaryTest,MavenReactorCycleTest \
  -Dsurefire.failIfNoSpecifiedTests=false test

# 真实 Redis/MySQL 适配器回归 GREEN
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am -Dskip.testcontainers=false \
  -Dtest=RedisEventBusTopicResolverStandaloneIT,RedisEventBusTopicResolverStarterCoreIT,RedisEventBusTopicResolverStubIT,PublishedMissingTopicFailFastIT,RedisStreamRecoveryIT,RedisReplayIdempotencyIT,RedisStreamFidelityIT,RedisLockReleaseIT,OutboxStateMachineIT,OutboxConcurrencyIT,OutboxLeaseRecoveryIT,OutboxStartupAutoConfigIT \
  -Dsurefire.failIfNoSpecifiedTests=false test

# 最终全量 reactor GREEN
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -Dskip.testcontainers=false clean install
# 结果：exit=0。
```

## TDD 证据

| 验收面 | RED | GREEN |
| --- | --- | --- |
| 14-file 退役与活跃引用 | 初次 guard 运行的四个方法全失败，分别暴露文件、精确引用、同包边和 runtime compatibility branch | 原子删除后同一 guard 四项全绿，并由全量 reactor 再验证 |
| Filter 行为 | 删除集 guard 充当结构性 RED；行为测试先钉死既有顺序、短路与 checked-exception 语义 | 三个 direct Filter 测试和 mediator/starter slice 全绿 |
| `@Subscribe` / resolver | legacy fixture 仍可证明旧分支存在；测试改写前不会允许 API-only 结果替代 | API 注解、默认类名、blank `@Published`、custom empty/whitespace 与 Redis/Kafka 回归全绿 |
| 包循环 | 旧 frozen 记录仍有 core→outbox→core 违规 | 官方 refreeze 写出空 UUID 文件，恢复配置后转直接规则仍绿 |

## Review followup closure（2026-07-28）

SR3B-P0-01、SR3B-P1-02、SR3B-P1-03、SR3B-P1-04 与 SR3B-P2-05 均已关闭：没有例外、waiver 或手工 ArchUnit store 修改。二轴复核（标准与规格）均为 PASS。

```bash
python3 .claude/skills/review-followup-closure/scripts/consistency_sweep.py \
  --root /Users/simanone/Developer/Java/Orion \
  --config /private/tmp/sr3b-consistency-sweep.json
# 结果：SUMMARY pass=25 fail=0。
```

## 已知遗留

1. `ReceivedEventRepository` 是 ADR-0007 的永久红线；不属于 SR-3b 删除集。
2. （历史快照）`OutboxEventEntity#getEventType()` 在 SR-3b 当时是外部实现兼容锚点，并按 ADR 登记至 3.0；该项已被 ADR-0007 于 2026-07-28 作出的 SR-4a 扩展裁决取代，SR-4a 已删除两份声明及 `OutboxEvent` 的兼容覆盖。
3. （历史快照）jpa 转发壳当时仍属于 SR-4a 后续范围；SR-4a 已完成 JPA/query-JPA API 退役，最终 migration 指南收口、测试基线重定和 5x 门禁仍属于 SR-4b，本任务未宣称完成。

## Refs

- 实现 commits：`c3bed17`、`ebd0775`、`cea8268`
- 上游：SR-0（ADR-0007）、SR-1（import 迁移）、SR-3a（event/bus shim 退役）
- 下游：SR-4a（jpa 壳与已裁决项）、SR-4b（migration、基线与 5x 门禁）

## 2026-07-29 SR-4c 取代说明

本记录中「SR-4a 后仍保留 `QuerydslWrapper` 与 `orion-query-jpa`」描述是 2026-07-28 的历史范围快照，原始 commits、测试证据和 SR-3b 结论均不改写。2026-07-29 用户批准且实际完成的 SR-4c 已取代该保留状态：模块、artifact 与 `QuerydslWrapper` 均已删除，projection-JPA 改为直接拥有 JPA starter。详见 [SR-4c 验收记录](./2x-sr4c-query-jpa-module-retirement.md)。
