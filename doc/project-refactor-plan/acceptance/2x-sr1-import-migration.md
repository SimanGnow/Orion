# 2.x-SR-1 · 仓内旧 import 迁移（additive 零删除）

> 分支：`refactor/2x-sr1-import-migration` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-2.x-shim-retirement.md`](../09-execution-plan-2.x-shim-retirement.md) §SR-1
> ADR：[`../adr/0007-shim-retirement.md`](../adr/0007-shim-retirement.md)（§3.5 `DomainEvent` 19 引用不纳入 SR-1）
> 类型：refactor（import 迁移，零删除、零生产行为变更）

## 任务摘要

SR-1 把仓内对 §0.2 别名的**非载体** import 切到新包（零删除、零行为变更），使后续 SR-2/SR-3a/SR-3b 删除接近纯删文件。`DomainEvent` 19 处引用按 ADR-0007 §3.5 裁决**不纳入 SR-1**（红线保留基类，包不变；仅 SR-3a implements 子句连锁为必需）。

## 实现摘要

主 commit：`26b6c8f refactor(2x-SR-1): 仓内旧 import 迁移（additive 零删除）+ §0.5 计数勘误`
review followup #1：`e2b540a fix(2x-SR-1): review followup #1 - 补迁 11 orion-example 旧 import + 源码扫描守卫(RED->GREEN) + r13 撤销 r12`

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

迁移映射：`core.domain.EntityId`->`api.domain.EntityId`；`core.event.bus.*`->`com.orion.event.bus.*`；`core.application.annotation.Subscribe`->`com.orion.api.annotation.Subscribe`。

## 验收清单（来自 09-2.x §SR-1）

| 验收项 | 状态 | 证据 |
| --- | --- | --- |
| ① 仓内旧 import 与旧 `@Subscribe` FQN 仅剩载体白名单 | ✅（followup #1 补迁后） | 源码扫描守卫 `ShimImportMigrationGuardTest` 绿（自动化全仓非载体）；初始 SR-1 因 `orion-*/src` glob bug 漏迁 11，followup #1 补迁 |
| ② `EntityId`（含 `AggregateRoot<ID extends EntityId>` 边界）迁移后泛型边界不破裂，`orion-core`/`orion-jpa` 编译通过 | ✅ | `mvn -DskipTests clean install` BUILD SUCCESS；`DomainEvent` 不纳入 per ADR §3.5 |
| ③ `ShimInterfaceCompatTest`/`EventTypeShimCompatTest`/`StarterAllAggregationShellIT`/`RedisStreamFidelityIT`/`KafkaObservationSurfaceIT` 全绿 | ✅ | 全量 reactor 448 tests 0 红（见测试结果） |
| ④ 全量 reactor `mvn clean install` 零红，无生产行为变更 | ✅ | 448 tests 0 红（orion-integration-test 259 含守卫；原 K6 基线 447/258），0 Failures/Errors/Skipped |

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 | 备注 |
| --- | --- | --- | --- | --- |
| 全量 reactor `mvn clean install`（含 Testcontainers MySQL/Redis/Kafka IT） | 单测 + IT | 448 | ✅ 0 红 | orion-integration-test 259（含 SR-1 守卫）；原 K6 基线全量 447 / orion-integration-test 258 |

## TDD 证据

**review followup #1（11 补迁）= TDD RED->GREEN**：
- RED：源码扫描守卫 `ShimImportMigrationGuardTest` 迁移前 fail--父快照 11 旧 import 分布于 8 文件（OrderId + 4 EventHandler + 3 CmdHandler；CmdHandler 各含 Command+CommandHandler 2 import），守卫逐文件首命中即 break，输出 **8 违例文件**、Tests run: 1, Failures: 1。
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

- 计划：[`../09-execution-plan-2.x-shim-retirement.md`](../09-execution-plan-2.x-shim-retirement.md) §SR-1（r13 撤销 r12；§0.5 计数恢复 4/3/3）
- ADR：[`../adr/0007-shim-retirement.md`](../adr/0007-shim-retirement.md) §3.5
- 主 commit：`26b6c8f`
- review followup #1：`e2b540a`
- 下游：SR-2（壳模块退役，须 2.1 GA 后）


## review followup #1 修复对照（r13）

| 反馈 | 根因 | 修复 |
| --- | --- | --- |
| [P1] 漏迁 11 个非载体旧 import（Command 3 / CommandHandler 3 / DomainEventHandler 4 / EntityId 1，均 orion-example） | SR-1 执行 `orion-*/src` glob 未递归进 `orion-example/example-*/src`，误判 example 已迁（仅 OrderPayCmdHandler 单例） | 迁移 11 import（8 文件）；补源码扫描守卫 `ShimImportMigrationGuardTest`（RED：8 违例文件/1 failure -> GREEN） |
| [P1] TDD 门禁未满足（验收把 green->迁移->green 记为 TDD，无 RED） | 初始 SR-1 未先写 RED | 11 import followup 用守卫 RED（8 违例文件/1 failure）-> GREEN（migrate 8 文件）；原 15 已迁无 RED 追溯，登记 TDD 例外（refactor、零行为变更）已获用户批准，不再称 TDD |
| [P2] 测试计数 258（实为 orion-integration-test 单模块数，误作全量） | 258 是模块数，全量 = 447（pre-guard）/ 448（post-guard） | 更正为全量 448（orion-integration-test 259 含守卫；原 K6 基线 447/258），拆口径 |
| r12 勘误本身错误（称 DomainEventHandler/Command/CommandHandler=0） | r12 基于 glob-bug 误判 | r13 撤销 r12；§0.5 计数恢复 4/3/3 |

followup commit：`e2b540a`（code + plan r13）；本验收 md 同步于 docs commit。
