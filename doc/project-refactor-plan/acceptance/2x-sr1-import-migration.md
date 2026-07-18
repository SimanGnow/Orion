# 2.x-SR-1 · 仓内旧 import 迁移（additive 零删除）

> 分支：`refactor/2x-sr1-import-migration` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-2.x-shim-retirement.md`](../09-execution-plan-2.x-shim-retirement.md) §SR-1
> ADR：[`../adr/0007-shim-retirement.md`](../adr/0007-shim-retirement.md)（§3.5 `DomainEvent` 19 引用不纳入 SR-1）
> 类型：refactor（import 迁移，零删除、零生产行为变更）

## 任务摘要

SR-1 把仓内对 §0.2 别名的**非载体** import 切到新包（零删除、零行为变更），使后续 SR-2/SR-3a/SR-3b 删除接近纯删文件。`DomainEvent` 19 处引用按 ADR-0007 §3.5 裁决**不纳入 SR-1**（红线保留基类，包不变；仅 SR-3a implements 子句连锁为必需）。

## 实现摘要

主 commit：`26b6c8f refactor(2x-SR-1): 仓内旧 import 迁移（additive 零删除）+ §0.5 计数勘误`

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
| ① 仓内旧 import 与旧 `@Subscribe` FQN 仅剩载体白名单 | ✅ | grep 核实：剩余旧 import 均为载体（RedisEventBus/SimpleEventBusManager/Fake*/StarterAllAggregationShellIT/ExternalApiIntegrationEventIT/RedisEventBusTopicResolver*IT/LegacyCoreSubscribeEvent） |
| ② `EntityId`（含 `AggregateRoot<ID extends EntityId>` 边界）迁移后泛型边界不破裂，`orion-core`/`orion-jpa` 编译通过 | ✅ | `mvn -DskipTests clean install` BUILD SUCCESS；`DomainEvent` 不纳入 per ADR §3.5 |
| ③ `ShimInterfaceCompatTest`/`EventTypeShimCompatTest`/`StarterAllAggregationShellIT`/`RedisStreamFidelityIT`/`KafkaObservationSurfaceIT` 全绿 | ✅ | 全量 reactor 258 tests 0 红（见测试结果） |
| ④ 全量 reactor `mvn clean install` 零红，无生产行为变更 | ✅ | 258 tests = K6 基线，0 Failures/Errors/Skipped |

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| 全量 reactor `mvn clean install`（含 Testcontainers MySQL/Redis/Kafka IT） | 单测 + IT | 258 | ✅ 0 红（= K6 基线，零行为变更） |

## TDD 证据

SR-1 为纯 import 迁移 refactor（零行为变更），无新增行为可 RED。验证方式 = TDD **REFACTOR** 阶段：K6 基线（258 tests green）-> 迁移 -> 全量 reactor 仍 258 tests 0 红（行为不变）。计划 §SR-1 验收④本身以「全量 reactor 零红、无生产行为变更」为门禁（非新 RED）。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| §0.5 `DomainEventHandler`=4、`Command`=3、`CommandHandler`=3 import | SR-1 实际 0 可迁 | Agent A §0.5 扫描误报--example 处理器/命令处理器 pre-SR-1 已迁 `com.orion.event.core.domain.DomainEventHandler` / `com.orion.api.{command,annotation}.*`（P3-1a 类型合并期间）。§0.5 已 r12 勘误 |
| same-package `EntityId`（DomainRepository/AggregateRoot）用 import 迁移 | 改用 FQN `com.orion.api.domain.EntityId` | 同包旧 `EntityId` 与新 import 同名冲突（JLS 单类型导入 vs 同包类型），必须 FQN |
| （脚本 bug）`replace(old,new,1)` 只替首个 | 多 import 文件改用 replace-all | 3 个 outbox/perf IT 各 3 个 event.bus import，首版只迁 1；构建前 grep 发现并修正 |

## 已知遗留

无（SR-1 范围内）。载体白名单（RedisEventBus/Fake*/SimpleEventBusManager/StarterAllAggregationShellIT/ExternalApiIntegrationEventIT/RedisEventBusTopicResolver*IT/LegacyCoreSubscribeEvent）按 SR-2/SR-3a/SR-3b 销账。

## Refs

- 计划：[`../09-execution-plan-2.x-shim-retirement.md`](../09-execution-plan-2.x-shim-retirement.md) §SR-1（r12 §0.5 勘误）
- ADR：[`../adr/0007-shim-retirement.md`](../adr/0007-shim-retirement.md) §3.5
- 主 commit：`26b6c8f`
- 下游：SR-2（壳模块退役，须 2.1 GA 后）
