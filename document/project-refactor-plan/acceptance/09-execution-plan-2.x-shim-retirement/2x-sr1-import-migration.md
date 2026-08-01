# 2.x-SR-1 · 仓内旧 import 迁移（additive 零删除）

> 分支：`refactor/2x-sr1-import-migration` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-2.x-shim-retirement.md`](../../09-execution-plan-2.x-shim-retirement.md) §SR-1
> ADR：[`../adr/0007-shim-retirement.md`](../../adr/0007-shim-retirement.md)（§3.5 `DomainEvent` 19 引用不纳入 SR-1）
> 类型：refactor（import 迁移，零删除、零生产行为变更）

## 任务摘要

SR-1 把仓内对 §0.2 别名的**非载体** import 切到新包（零删除、零行为变更），使后续 SR-2/SR-3a/SR-3b 删除接近纯删文件。`DomainEvent` 19 处引用按 ADR-0007 §3.5 裁决**不纳入 SR-1**（红线保留基类，包不变；仅 SR-3a implements 子句连锁为必需）。

## 实现摘要

主 commit：`26b6c8f refactor(2x-SR-1): 仓内旧 import 迁移（additive 零删除）+ §0.5 计数勘误`
review followup #1：`e2b540a fix(2x-SR-1): review followup #1 - 补迁 11 orion-example 旧 import + 源码扫描守卫(RED->GREEN) + r13 撤销 r12`
review followup #2：`f59715e docs(2x-SR-1): review followup #2 - 验收表 5 列对齐 + RED 口径(import数/守卫违例文件数) + r13 文件数 15+8=23`
review followup #3：`3602b1f refactor(2x-SR-1): §0.5 重扫补迁 C 链 EntityId`

| 文件 | 变更 |
| --- | --- |
| `orion-core/.../domain/DomainRepository.java` | 移除冗余 same-package import；`ID extends EntityId`/`{@link}`/`@see` -> FQN `com.orion.api.domain.EntityId` |
| `orion-core/.../domain/AggregateRoot.java` | `<ID extends EntityId>` 同包边界 -> FQN |
| `orion-core/.../event/domain/DomainEventEnvelope.java` | import -> `com.orion.api.domain.EntityId` |
| `orion-jpa/.../extension/{BaseRepository,BaseRepositoryFactoryBean}.java` | import -> 新 |
| `orion-jpa/src/test/.../TestAggregateId.java` | import -> 新 |
| `orion-integration-test/.../outbox/{OutboxStartupAutoConfigIT,OutboxSchedulerDiscoveryIT}.java`、`.../perf/OutboxCompensationThroughputBenchmark.java` | 3×event.bus import -> `com.orion.event.bus.*` |
| `orion-integration-test/.../event/{PublishedMissingTopicFailFastIT,PublishedTopicPublishIT}.java` | IntegrationEventBus import -> 新 |
| `orion-integration-test/.../redis/RedisStreamFidelityIT.java` | IntegrationEventBus import + `@Subscribe` FQN(L188) -> 新 |
| `orion-integration-test/.../event/{ReceivedEventIdempotencyIT,ReceivedEventIdempotencyTransactionIT}.java` | Subscribe import -> `com.orion.api.annotation.Subscribe` |
| `orion-integration-test/.../kafka/KafkaObservationSurfaceIT.java` | `@Subscribe` FQN(L128) -> 新 |
| `orion-integration-test/.../{cqrs/fidelity/ProjectionFidelityIT,projection/TestAggregateId}.java` | M0 合流后的 §0.5 重扫补迁 `core.domain.EntityId` -> `api.domain.EntityId` |

迁移映射：`core.domain.EntityId`->`api.domain.EntityId`；`core.event.bus.*`->`com.orion.event.bus.*`；`core.application.annotation.Subscribe`->`com.orion.api.annotation.Subscribe`。

## 验收清单（来自 09-2.x §SR-1）

| 验收项 | 状态 | 证据 |
| --- | --- | --- |
| ① 仓内旧 import 与旧 `@Subscribe` FQN 仅剩载体白名单 | ✅（M0 §0.5 重扫后） | 源码扫描守卫 `ShimImportMigrationGuardTest` 先精确 RED 两个 C 链新增非载体文件，补迁后 GREEN；初始 SR-1 因 `orion-*/src` glob bug 漏迁 11，followup #1 已补迁 |
| ② `EntityId`（含 `AggregateRoot<ID extends EntityId>` 边界）迁移后泛型边界不破裂，`orion-core`/`orion-jpa` 编译通过 | ✅ | `mvn -DskipTests clean install` BUILD SUCCESS；`DomainEvent` 不纳入 per ADR §3.5 |
| ③ `ShimInterfaceCompatTest`/`EventTypeShimCompatTest`/`StarterAllAggregationShellIT`/`RedisStreamFidelityIT`/`KafkaObservationSurfaceIT` 全绿 | ✅ | 全量 reactor 448 tests 0 红（见测试结果） |
| ④ 全量 reactor `mvn clean install` 零红，无生产行为变更 | ✅ | 448 tests 0 红（orion-integration-test 259 含守卫；原 K6 基线 447/258），0 Failures/Errors/Skipped |

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 | 备注 |
| --- | --- | --- | --- | --- |
| 全量 reactor `mvn clean install`（含 Testcontainers MySQL/Redis/Kafka IT） | 单测 + IT | 448 | ✅ 0 红 | orion-integration-test 259（含 SR-1 守卫）；原 K6 基线全量 447 / orion-integration-test 258 |

## TDD 证据

**review followup #1（11 补迁）= TDD RED->GREEN**：
- RED：源码扫描守卫 `ShimImportMigrationGuardTest` 迁移前 fail（11 违例：orion-example 的 OrderId / 4 EventHandler / 3 CmdHandler 旧 import）。`mvn -pl orion-integration-test test -Dtest=ShimImportMigrationGuardTest` -> Tests run: 1, **Failures: 1**。
- GREEN：补迁 11 import 后 -> Tests run: 1, **Failures: 0**。

**原 15 文件迁移（初始 SR-1）= TDD 例外**（非 TDD）：初始 SR-1 为纯 import 迁移 refactor，执行时未先写 RED（无新增行为可 RED），已迁代码无法追溯 RED。按 Orion 流程登记 TDD 例外（refactor、零行为变更），**已获用户批准（2026-07-18）**；后续由 `ShimImportMigrationGuardTest` 守卫覆盖回归。不再称 TDD。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| §0.5 `DomainEventHandler`=4、`Command`=3、`CommandHandler`=3 import | SR-1 初始漏迁 11（glob bug），followup #1 补迁 | SR-1 执行 `orion-*/src` glob 未递归进 `orion-example/example-*/src`，误判 example 已迁（仅 OrderPayCmdHandler 单例已迁）。r12「=0」勘误本身错误，r13 撤销；§0.5 计数恢复 4/3/3 |
| same-package `EntityId`（DomainRepository/AggregateRoot）用 import 迁移 | 改用 FQN `com.orion.api.domain.EntityId` | 同包旧 `EntityId` 与新 import 同名冲突（JLS 单类型导入 vs 同包类型），必须 FQN |
| （脚本 bug）`replace(old,new,1)` 只替首个 | 多 import 文件改用 replace-all | 3 个 outbox/perf IT 各 3 个 event.bus import，首版只迁 1；构建前 grep 发现并修正 |

## 已知遗留

无（SR-1 范围内）。载体白名单（RedisEventBus/Fake*/SimpleEventBusManager/StarterAllAggregationShellIT/ExternalApiIntegrationEventIT/RedisEventBusTopicResolver*IT/LegacyCoreSubscribeEvent）按 SR-2/SR-3a/SR-3b 销账。

## Refs

- 计划：[`../09-execution-plan-2.x-shim-retirement.md`](../../09-execution-plan-2.x-shim-retirement.md) §SR-1（r13 撤销 r12；§0.5 计数恢复 4/3/3）
- ADR：[`../adr/0007-shim-retirement.md`](../../adr/0007-shim-retirement.md) §3.5
- 主 commit：`26b6c8f`
- review followup #1：`e2b540a`
- review followup #2：`f59715e`
- review followup #3：`3602b1f`
- 下游：SR-2（壳模块退役，须 2.1 GA 后）


## review followup #1 修复对照（r13）

| 反馈 | 根因 | 修复 |
| --- | --- | --- |
| [P1] 漏迁 11 个非载体旧 import（Command 3 / CommandHandler 3 / DomainEventHandler 4 / EntityId 1，均 orion-example） | SR-1 执行 `orion-*/src` glob 未递归进 `orion-example/example-*/src`，误判 example 已迁（仅 OrderPayCmdHandler 单例） | 迁移 11 import（8 文件）；补源码扫描守卫 `ShimImportMigrationGuardTest`（RED 11 -> GREEN） |
| [P1] TDD 门禁未满足（验收把 green->迁移->green 记为 TDD，无 RED） | 初始 SR-1 未先写 RED | 11 followup 用守卫 RED（fail 11）-> GREEN（migrate）；原 15 已迁无 RED 追溯，登记 TDD 例外（refactor、零行为变更）已获用户批准，不再称 TDD |
| [P2] 测试计数 258（实为 orion-integration-test 单模块数，误作全量） | 258 是模块数，全量 = 447（pre-guard）/ 448（post-guard） | 更正为全量 448（orion-integration-test 259 含守卫；原 K6 基线 447/258），拆口径 |
| r12 勘误本身错误（称 DomainEventHandler/Command/CommandHandler=0） | r12 基于 glob-bug 误判 | r13 撤销 r12；§0.5 计数恢复 4/3/3 |

followup commit：`e2b540a`（code + plan r13）；本验收 md 同步于 docs commit。

## review followup #2 修复对照

| 反馈 | 根因 | 修复 |
| --- | --- | --- |
| [P2] 测试结果表表头 4 列、数据行 5 列 | 基线说明被追加为独立单元格，但未同步表头 | 新增“备注”列并补齐分隔符，表头与数据行统一为 5 列 |
| [P2] RED 证据把 11 个旧 import 写成守卫 11 个违例 | 混用了 import 数量、违例文件数量与测试 failure 数量；守卫每文件首命中后 `break` | 明确父快照为 11 imports / 8 files；守卫输出 8 个违例文件，测试结果为 1 failure；精确命令与结果见下 |
| [P2] r13 将 11 个 import 累加为 11 个迁移文件 | 混用了 import 数量与文件数量 | 更正为初始 15 + followup 8 = 23 个迁移文件，另新增 1 个守卫文件 |
| [P2] followup #2 未按 append-only 形成审计链 | 首版直接改写 followup #1 历史段，且实现摘要与 Refs 未记录 `f59715e` | 恢复 followup #1 原文；追加本节；实现摘要与 Refs 补 `f59715e`，与 README 的 followup ×2 对齐 |
| [P2] RED 口径修订时丢失精确命令 | 首版用解释性文字替换了原命令 | 本节补录可复现命令、失败测试、11 imports / 8 files 与 RED/GREEN 结果 |

### RED/GREEN 精确证据

命令：`mvn -pl orion-integration-test -am -Dtest=ShimImportMigrationGuardTest -Dsurefire.failIfNoSpecifiedTests=false test`

- RED（迁移前父快照）：11 个旧 import 分布于 8 个文件；守卫逐文件首命中后 `break`，输出 8 个违例文件；Tests run: 1, **Failures: 1**。
- GREEN（补迁后）：同一命令输出 Tests run: 1, **Failures: 0**。

followup #2 commit：`f59715e`；acceptance 索引同步 commit：`dfd8e0d`。

## review followup #3 修复对照（M0 合流后 §0.5 重扫）

| 反馈 | 根因 | 修复 |
| --- | --- | --- |
| [P1] SR-1 已验收后新增 C 链留下两处 `core.domain.EntityId` 非载体 import | SR-1 由 C0 `ed75b14` 分叉；C6b 后新增 `ProjectionFidelityIT` 与 `projection/TestAggregateId` 未经过当时的源码守卫 | `3602b1f` 将两处 import 迁至 `com.orion.api.domain.EntityId`；§0.5 当前计数回写为 8 import + 1 同包边界 |

### RED/GREEN 精确证据

命令：`env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository -pl orion-integration-test -am -Dtest=ShimImportMigrationGuardTest -Dsurefire.failIfNoSpecifiedTests=false test`

- RED（合流后、修复前）：`ShimImportMigrationGuardTest` 1 test / 1 failure，精确列出 `ProjectionFidelityIT.java` 与 `projection/TestAggregateId.java` 两个违例文件。
- GREEN（同命令）：exit 0；全仓非载体旧 import 守卫恢复为零违例。

### §0.5 四路重扫摘要

按执行计划 §0.5 的删除集精确 FQN 模式重扫 Java 源码：新增两处已销账；其余编译命中均为 `orion-redis`/`orion-infrastructure` 壳、兼容语义载体或已分派 SR-3a/SR-3b 的活跃调用方，注释/Javadoc 命中不计入门禁。M0 不把这些后续任务预期命中误报为 SR-1 非载体遗漏。
