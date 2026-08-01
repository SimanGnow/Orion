# 2.x-SR-4b-a · 终态 API 删除、精确 manifest 与一次 Reactor 基线

> 分支：`refactor/2x-sr4b-terminal-manifest-baseline` · 状态：✅ 已验收（SR-4b-a + SR-4b-b 冻结候选 5× 稳定性门禁）
> 设计：[SR-4b terminal manifest baseline design](../../../../docs/superpowers/specs/2026-07-29-sr-4b-terminal-manifest-baseline-design.md)（`621af67`）
> 实施计划：[SR-4b-a terminal manifest baseline](../../../../docs/superpowers/plans/2026-07-29-sr-4b-a-terminal-manifest-baseline.md)（`55f9af7`，collision follow-up `4dab586`）
> ADR：[ADR-0006 §7](../../adr/0006-cqrs-projection-abstraction.md) · [ADR-0007 §§3.9 / 4.1](../../adr/0007-shim-retirement.md)
> 类型：refactor（2.2 破坏性删除）+ 一次可复核的真实 Testcontainers 全 Reactor 基线；后续 SR-4b-b 已在同一冻结候选上完成 5× 稳定性门禁。

## 任务摘要

SR-4b-a 完成两项已裁决的终态 API 删除、将生产源码的 `@Deprecated` 预算收敛为精确七项，并在冻结的
候选上执行一次真实容器全 Reactor 基线。历史 SR-0 的 **61** 项扫描仅保留为 2026-07-18 快照证据，
不再是当前验收阈值。

测量前的候选为 `f3d3277e8689fd348749c3f779846d805fce30bc`；测量前的用户自有 porcelain 状态已经写入
外部证据目录，未被暂存、修改、重置或清理。

SR-4b-b 随后只在该冻结 SHA、相同的 JDK/Maven/本地仓库/Docker 环境及同一条 Reactor 命令上连续运行五次；
五次的 XML 总计均为 **541 / 0 / 0 / 0**，因此一次基线之外的稳定性门禁也已关闭。

## 实现摘要

### 两项终态删除

| 删除项 | 结果 | 唯一现行职责 / API |
| --- | --- | --- |
| `com.orion.projection.CheckpointedProjectionStore` 与 `storeAndCheckpoint(...)` | 已删除；无 rename shim 或兼容别名 | `Projection#on(...)` 写入读模型，`ProjectionCheckpointStore#checkpoint(ProjectionCheckpoint)` 持久化位点。JPA 同资源事务闭合、Mongo 等异构读模型幂等 upsert / 重投收敛语义不变。 |
| `OutboxRowFixtures#preparedRow(String)` | 已删除；无测试支持兼容入口 | `OutboxRowFixtures#processingRow(String)` 是唯一现行 fixture API。 |

实现 commits：

- `a18c834 test(2x-SR-4b): add terminal deprecated manifest guard`
- `08a6542 refactor(2x-SR-4b): retire terminal deprecated APIs`

### 精确七项生产 `@Deprecated` manifest

`DeprecatedManifestRetirementGuardTest` 用 JDK AST 扫描全部 `orion-*/src/main/java`；扫描范围包括类型、方法/构造器、
变量（字段/形参/局部）、包和模块。结果须按出现次数、路径和 owner-qualified 声明严格等于下表，任何第八项
注解都会失败。

| 源文件 | 声明 |
| --- | --- |
| `orion-core/src/main/java/com/orion/core/event/data/EventData.java` | `EventData` |
| `orion-core/src/main/java/com/orion/core/event/data/DomainEventData.java` | `DomainEventData` |
| `orion-core/src/main/java/com/orion/core/event/data/IntegrationEventData.java` | `IntegrationEventData` |
| `orion-core/src/main/java/com/orion/core/event/integration/IntegrationEventConverter.java` | `IntegrationEventConverter` |
| `orion-core/src/main/java/com/orion/core/event/integration/IntegrationEventConversionManager.java` | `IntegrationEventConversionManager` |
| `orion-core/src/main/java/com/orion/core/event/integration/ReceivedEventRepository.java` | `ReceivedEventRepository#save(IntegrationEventData<?>)` |
| `orion-core/src/main/java/com/orion/core/event/integration/ReceivedEventRepository.java` | `ReceivedEventRepository#exists(String)` |

`ReceivedEventRepository` 宿主接口及上述两个旧单参 default 方法继续是 ADR-0007 的永久红线；本任务没有把它们
扩展为 SPI 收敛工作。

### 文档对账

以下终态文档均已独立 Standards/Spec 复审，并保持 2.0/2.1 历史快照不被倒写：

- `9b0977d`：ADR-0007、2.x 执行计划与导航改为 SR-4b-a（一次基线）/ SR-4b-b（冻结候选 5×）的明确分工；终态 manifest 取代历史 61 项阈值。
- `d32ab53`：migration 与配置参考补齐旧 FQN/artifact 终态映射、五步业务迁移、17 个 `*Test.java` 与 15 个启用的模块 Enforcer 配置；根 POM 证据链接已解析验证。
- `f3d3277`：architecture review 与 `02-architecture.md` 追加 dated terminal reconciliation；两张新增 Mermaid 图已在本地 Markdown preview 实际渲染，且终态图不含已退役壳或 query-JPA 节点。

复审跟进闭环：AST guard 的同签名嵌套方法不再会被集合去重吞掉；文档准确列出 AST 扫描的全部类别；根 POM
链接已修正；D2 终态说明拆分为 Redis/Kafka 的 ADR-0005 + guard 约束，以及不虚称同一 ADR/guard 覆盖的
Outbox-JPA 保留实体契约直接边。

## 验收清单

| 验收项 | 状态 | 证据 |
| --- | --- | --- |
| `CheckpointedProjectionStore` 与 `preparedRow(String)` 均不存在且不留兼容入口 | ✅ | `DeprecatedManifestRetirementGuardTest` 的两个缺席断言；源码删除 `08a6542`。 |
| 生产 `@Deprecated` 与七项 manifest 双向精确一致，且保留重复出现次数 | ✅ | 5-case AST guard GREEN；同签名 collision fixture 验证 owner-qualified occurrence 不会被去重。 |
| 历史 61 项不再作为终态计数 | ✅ | ADR-0007 §4.1 与 2.x 计划 §0.4.1 明确把它标为历史快照。 |
| migration、configuration、architecture、ADR 和导航为当前事实，历史快照保持可审计 | ✅ | 三笔文档提交 + 两个 Markdown preview + 独立复审。 |
| 冻结候选上的一次完整 Reactor/Testcontainers 基线成功 | ✅ | 下文命令 exit=0；Surefire XML 合计 541 / 0 / 0 / 0。 |
| SR-4b-b 5× 稳定性门禁 | ✅ 已验收 | 下文五次均在冻结 SHA 上以同一命令成功完成；每次 Surefire/Failsafe XML 均为 541 / 0 / 0 / 0。 |

## RED → GREEN 与 focused 回归

### 退役 guard 的 TDD 证据

| 面 | RED | GREEN |
| --- | --- | --- |
| 终态 manifest + 两项缺席 API | guard 初次运行：**5 tests / 3 failures / 0 errors**；失败严格对应九项旧注解、仍存在的 `preparedRow(String)`、仍存在的 `CheckpointedProjectionStore.java` | 删除后同一 guard：**5 / 0 / 0**。 |
| occurrence cardinality | 同 simple-signature 的嵌套方法 fixture 在 `TreeSet` 版本：**1 / 1 / 0**（只留下一个 record） | 改为 owner-qualified `ArrayList` + deterministic sort 后，focused fixture GREEN；全 guard 保持上述预期 RED 再到 GREEN 的顺序。 |

初始/删除后都使用以下 guard 命令（删除前失败为预期）：

```bash
mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=DeprecatedManifestRetirementGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

同签名 collision GREEN 使用：

```bash
mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=DeprecatedManifestRetirementGuardTest#parserRetainsTwoNestedMethodsWithTheSameSimpleSignature \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

### 删除后的 focused 回归

下列 deletion-adjacent 回归均 exit=0，合计 **27 tests**：

| 目标 | 数量 |
| --- | --- |
| `OutboxRowFixturesTest` | 5 |
| `DeprecatedManifestRetirementGuardTest` | 5 |
| `AdapterModulesBoundaryTest` | 7 |
| `ProjectionFidelityIT` | 10 |

## 一次冻结的真实全 Reactor 基线

### 候选、环境与命令

| 项目 | 实测值 |
| --- | --- |
| 测量 SHA | `f3d3277e8689fd348749c3f779846d805fce30bc` |
| JDK | Amazon Corretto `21.0.9`（`/Users/simanone/.sdkman/candidates/java/21.0.9-amzn`） |
| Maven | `3.9.12` |
| Docker server | `28.5.2` |
| Maven local repository | `/Users/simanone/Developer/Java/EAAS/.m2/repository` |
| 运行结果 | `exit=0`，`BUILD SUCCESS`，总耗时 `06:24 min` |

执行的冻结命令（没有 `-q`；最终重定向只保存外部证据，不改变 Maven 参数或退出语义）：

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -Dskip.testcontainers=false clean install
```

### 外部证据

本记录只引用一次冻结运行；下列路径位于仓库外的临时证据目录，保留命令、环境、原始日志和派生 XML 账本：

| 证据 | 路径 |
| --- | --- |
| 候选 SHA | `/private/tmp/orion-sr4b-a-baseline.o8KIUN/source-sha.txt` |
| 测量前 porcelain（仅预先存在的用户自有路径） | `/private/tmp/orion-sr4b-a-baseline.o8KIUN/status-before.txt` |
| Java / Maven / Docker 版本 | `/private/tmp/orion-sr4b-a-baseline.o8KIUN/{java-version,maven-version,docker-version}.txt` |
| 完整 Maven 日志 | `/private/tmp/orion-sr4b-a-baseline.o8KIUN/reactor.log` |
| Maven `Tests run:` 摘要 | `/private/tmp/orion-sr4b-a-baseline.o8KIUN/maven-test-summary.txt` |
| 直接 Reactor POM 子模块递归的 Surefire XML 账本 | `/private/tmp/orion-sr4b-a-baseline.o8KIUN/surefire-totals.tsv` |
| class-level `Tests run: … -- in …` 的和 | `/private/tmp/orion-sr4b-a-baseline.o8KIUN/maven-class-test-total.txt` |

Maven 日志的最后一个 `Tests run: 330` 是 `orion-integration-test` 单模块结果，不能误作 Reactor 总数。
Surefire XML `TOTAL=541/0/0/0`，并且所有 class-level `Tests run: … -- in …` 行的和也是 **541**。

### Surefire XML 逐模块账本

| 模块 | Tests | Failures | Errors | Skipped |
| --- | ---: | ---: | ---: | ---: |
| `orion-api` | 0 | 0 | 0 | 0 |
| `orion-bom` | 0 | 0 | 0 | 0 |
| `orion-core` | 12 | 0 | 0 | 0 |
| `orion-event-bus-inmemory` | 8 | 0 | 0 | 0 |
| `orion-event-bus-kafka` | 46 | 0 | 0 | 0 |
| `orion-event-bus-redis` | 0 | 0 | 0 | 0 |
| `orion-event-core` | 0 | 0 | 0 | 0 |
| `orion-example` | 0 | 0 | 0 | 0 |
| `orion-example/example-api` | 0 | 0 | 0 | 0 |
| `orion-example/example-application` | 0 | 0 | 0 | 0 |
| `orion-example/example-bootstrap` | 0 | 0 | 0 | 0 |
| `orion-example/example-domain` | 0 | 0 | 0 | 0 |
| `orion-integration-test` | 330 | 0 | 0 | 0 |
| `orion-jpa` | 16 | 0 | 0 | 0 |
| `orion-lock-core` | 0 | 0 | 0 | 0 |
| `orion-lock-redis` | 0 | 0 | 0 | 0 |
| `orion-outbox` | 0 | 0 | 0 | 0 |
| `orion-outbox-core` | 0 | 0 | 0 | 0 |
| `orion-outbox/orion-outbox-jpa` | 34 | 0 | 0 | 0 |
| `orion-projection-core` | 0 | 0 | 0 | 0 |
| `orion-projection-jpa` | 5 | 0 | 0 | 0 |
| `orion-query-mongo` | 8 | 0 | 0 | 0 |
| `orion-spring` | 10 | 0 | 0 | 0 |
| `orion-spring-boot-starter` | 0 | 0 | 0 | 0 |
| `orion-spring-boot-starter-core` | 15 | 0 | 0 | 0 |
| `orion-spring-boot-starter-jpa` | 21 | 0 | 0 | 0 |
| `orion-spring-boot-starter-kafka` | 11 | 0 | 0 | 0 |
| `orion-spring-boot-starter-redis` | 4 | 0 | 0 | 0 |
| `orion-test-support-core` | 12 | 0 | 0 | 0 |
| `orion-test-support-jpa` | 9 | 0 | 0 | 0 |
| **TOTAL** | **541** | **0** | **0** | **0** |

## 兼容测试变更账本

账本来自下列精确范围的 `git diff --name-status`，并对每个范围保存 `git diff -U0` 逐行证据。删除的
compatibility test/method 与新增的 retirement guard 分开记录；不从总测试数反推删除量。

| 阶段与范围 | 删除 / 修改的 compatibility 面（`-U0` 已核） | 新增或保留的验证 | 已对账的验收记录与外部证据 |
| --- | --- | --- | --- |
| SR-2 `76379da..57b4568` | 删除 `RedisStreamPropertiesCompatTest`；删除两项旧壳形态断言的 `ShellModulesBoundaryTest`；`InfrastructureSplitBoundaryTest` 更名为 `AdapterModulesBoundaryTest` 并删除两项已无对象的 infrastructure residual 方法；`ShimImportMigrationGuardTest` 摘除已删载体白名单。`ExampleBootstrapIT`、E2E/benchmark 仅移除旧 auto-config exclude 或恒真反向断言，不把它们计为方法删除。 | 新增 2-case `ShellModuleRetirementGuardTest`；其余 adapter 边界守卫保留。 | [SR-2](./2x-sr2-shell-module-retirement.md)「测试侧清理与守卫重整」与「已知遗留 1」逐项解释；`sr2-tests.txt`、`sr2-tests-u0.diff`。 |
| SR-3a `57b4568..f963d80` | 删除只验证旧双接口 shim 的 `EventTypeShimCompatTest`、`ShimInterfaceCompatTest`；`ShimImportMigrationGuardTest` 收窄 carrier 白名单；Redis/starter/外部 API IT 的旧 import/注入迁为新端口，语义用例保留。 | 新增 `EventBusShimRetirementGuardTest`、`DefaultInvokerDispatchIT`、`EventRedlineContractTest`，继续覆盖默认 invoker 与红线契约。 | [SR-3a](./2x-sr3a-event-bus-shim-retirement.md)「活跃调用方与兼容载体」；`sr3a-tests.txt`、`sr3a-tests-u0.diff`。 |
| SR-3b `f963d80..af63cd4` | 删除 `LegacyCoreSubscribeEvent` fixture；`MediatorFilterChainTest` 删除 `legacyPipelineBehaviorDefaultsToCommandOnly` 与 `LegacyBehavior`；`ShimImportMigrationGuardTest` 删除最后一个 legacy `@Subscribe` carrier 白名单。其余 resolver/Kafka/starter 测试为 API/filter/topic 语义迁移，不是删除后空缺。 | 新增 `LockApplicationOutboxShimRetirementGuardTest`；新增 direct Filter 测试，`PackageCycleTest` 改为直接无环规则。 | [SR-3b](./2x-sr3b-lock-application-outbox-shim-retirement.md) TDD 与 `@Subscribe` / resolver 对账；`sr3b-tests.txt`、`sr3b-tests-u0.diff`。 |
| SR-4a `af63cd4..b116f3d` | 删除 `OutboxEventEntityCompatTest`、`ReadDbJpaTest`、`Sample` 及 query-JPA H2 `persistence.xml`；`OutboxRowFixturesTest` 仅把旧 `getEventType()` 断言切为 canonical `getEventKind()`。 | 新增 `JpaShimAndContractRetirementGuardTest`；fixture/mapper/received-event 真实持久化回归保留。 | [SR-4a](./2x-sr4a-jpa-contract-retirement.md)「精确删除集」与 focused regression；`sr4a-tests.txt`、`sr4a-tests-u0.diff`。 |
| SR-4c `b116f3d..00f0dca` | 删除 `QuerydslWrapperTest`；`AdapterModulesBoundaryTest` 删除 query-JPA 专属用例并把 projection-JPA 期望改为直接 JPA/Boot；SR-4a guard 移除“query-JPA 必须保留”的历史正向检查。 | 新增 `QueryJpaModuleRetirementGuardTest`；其他 ArchUnit 测试改为防 query-JPA / QueryDSL 回流。 | [SR-4c](./2x-sr4c-query-jpa-module-retirement.md)「架构与旧 guard 的职责切分」；`sr4c-tests.txt`、`sr4c-tests-u0.diff`。 |
| SR-4b-a `00f0dca..f3d3277` | 没有新的 compatibility-test 删除或方法删除。`preparedRow(String)` 已由新的 absence assertion 覆盖；其既有 fixture 测试已经在 SR-4a 切到 canonical accessor。 | 新增 5-case `DeprecatedManifestRetirementGuardTest`，包含精确 manifest、parser forms、collision cardinality 和两项 API 缺席。 | 本记录的 RED→GREEN；`sr4b-a-tests.txt`、`sr4b-a-tests-u0.diff`。 |

全部账本原始文件位于 `/private/tmp/orion-sr4b-a-baseline.o8KIUN/`；每行命名范围与上表一致。

## SR-4b-b · 冻结候选的 5× 稳定性门禁

SR-4b-a 的单次基线本身不构成稳定性声明。SR-4b-b 已在以下冻结条件下完成：

1. checkout 测量 SHA `f3d3277e8689fd348749c3f779846d805fce30bc`；开始前确认 source/POM/test/manifest 相对该候选无变化，并在每次结束后复核 SHA 与工作树。任一此类变化都会使候选失效，必须回到 SR-4b-a 重建一次基线。
2. 使用同一 JDK、Maven、本地仓库、Docker/Testcontainers 可用环境，以及本记录的完全相同 Maven 参数。
3. 连续运行 5 次；每次记录 SHA、Tests、Failures、Errors、Skipped、duration、result。只有 **5/5** 总数一致且全为 `0/0/0` 才能关闭本节与 README 的跨任务遗留 0 / 0a。

| 轮次 | SHA | Tests | Failures | Errors | Skipped | Duration | Result |
| ---: | --- | ---: | ---: | ---: | ---: | --- | --- |
| 1 | `f3d3277e8689fd348749c3f779846d805fce30bc` | 541 | 0 | 0 | 0 | 06:56 min (real 417.48 s) | ✅ exit=0 / BUILD SUCCESS |
| 2 | `f3d3277e8689fd348749c3f779846d805fce30bc` | 541 | 0 | 0 | 0 | 06:56 min (real 416.98 s) | ✅ exit=0 / BUILD SUCCESS |
| 3 | `f3d3277e8689fd348749c3f779846d805fce30bc` | 541 | 0 | 0 | 0 | 06:18 min (real 379.22 s) | ✅ exit=0 / BUILD SUCCESS |
| 4 | `f3d3277e8689fd348749c3f779846d805fce30bc` | 541 | 0 | 0 | 0 | 06:19 min (real 380.12 s) | ✅ exit=0 / BUILD SUCCESS |
| 5 | `f3d3277e8689fd348749c3f779846d805fce30bc` | 541 | 0 | 0 | 0 | 06:50 min (real 410.96 s) | ✅ exit=0 / BUILD SUCCESS |

每轮均使用上文“执行的冻结命令”且没有新增 Maven 参数。运行环境为 Amazon Corretto `21.0.9`、Maven
`3.9.12`、Docker server `28.5.2` 与本地仓库
`/Users/simanone/Developer/Java/EAAS/.m2/repository`。每轮构建结束后聚合
`target/surefire-reports` 与 `target/failsafe-reports` 中的 XML：均为 **140** 份报告、**541 / 0 / 0 / 0**；
日志中的 `orion-integration-test` 单模块 `Tests run: 330` 未被误作 Reactor 总数。候选工作树在五次运行后
仍保持干净，未修改 source/POM/test/manifest。执行工作树与本次门禁证据位于
`/private/tmp/orion-sr4b-b.WEzf8R/worktree`。

## Refs

- 上游：[SR-4a](./2x-sr4a-jpa-contract-retirement.md) · [SR-4c](./2x-sr4c-query-jpa-module-retirement.md)
- 终态权威：[ADR-0006](../../adr/0006-cqrs-projection-abstraction.md) · [ADR-0007](../../adr/0007-shim-retirement.md) · [2.x 执行计划](../../09-execution-plan-2.x-shim-retirement.md)
- 下游：SR-4b-b 的 5× 稳定性门禁已由本记录上一节关闭

## 2026-07-29 · SR-4d 后续裁决说明

本记录中的 f3d3277 测量 SHA、541 / 0 / 0 / 0 测试总数、精确七项 Deprecated manifest 与一次基线结论均保持
原样，且只描述 SR-4b-a 当时的冻结候选。后续 SR-4d 在用户确认七项均无下游调用或实现后，已将当前生产
Deprecated manifest 收敛为零，并删除了三项 core data 契约、converter/manager 与两个旧仓储 default 方法。
当前权威与验证证据见 SR-4d acceptance 和 ADR-0007 §8。

本 2026-07-29 的后续裁决本身不使 SR-4b-b 完成，也不改变其必须在 631f97a 冻结候选上独立执行 5× 稳定性门禁的条件。

## 2026-07-30 · SR-4b-b 独立闭环注记

上述独立门禁随后已在测量 SHA `f3d3277e8689fd348749c3f779846d805fce30bc` 上完成：五次均为
`541 / 0 / 0 / 0`、140 份 Surefire/Failsafe XML 且 exit=0。本结果来自本记录上一节，而非 SR-4d 的后续
`544 / 0 / 0 / 0` 运行；后者不能倒灌为 SR-4b-b 的稳定性证据。
