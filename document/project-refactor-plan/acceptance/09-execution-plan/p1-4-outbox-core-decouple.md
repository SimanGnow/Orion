# P1-4 followup: orion-outbox-core 摘除 orion-core

> 分支：`refactor/p1-4-extract-event-core` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan.md`](../../09-execution-plan.md) §P1-4（遗留 #1 / 遗留 #2 追加交付）
> 抽象规约：[`../03-abstractions.md`](../../03-abstractions.md) §1
> 触发来源：[`README.md`](../README.md) §跨任务通用遗留 #6

## 任务摘要

P1-4 验收后 `orion-outbox-core` 仍依赖 `orion-core`——唯一引用是 `CompensationExecutor` 对 `com.orion.core.outbox.WorkerIdGenerator` 的 import。该接口自 P1-3 起在 `com.orion.outbox.core.port.WorkerIdGenerator` 存在**无继承关系的重复副本**，导致 11 个文件跨 4 个模块引用旧路径。本轮将 WorkerIdGenerator 全链统一迁至 port 版本、删除 orion-outbox-core 对 orion-core 的依赖、补入 slf4j-api 显式声明与 enforcer allow-list，最终实现三 `*-core` 模块互不依赖 orion-core。

## 实现摘要

主 commit：`17b3fc1` fix(core): P1-4 followup — WorkerIdGenerator 全链迁 port + outbox-core 摘 orion-core

### (A) WorkerIdGenerator 全链迁移（10 文件）

| 文件 | 变更 |
| --- | --- |
| `orion-outbox-core/.../CompensationExecutor.java` | `import core.outbox.WorkerIdGenerator` → `import outbox.core.port.WorkerIdGenerator` |
| `orion-infrastructure/.../EventPublisherListener.java` | 同上 |
| `orion-outbox-jpa/.../JpaEventCompensator.java` | 同上 |
| `orion-outbox-jpa/.../OutboxJpaAutoConfig.java` | `DefaultWorkerIdGenerator` + `WorkerIdGenerator` import 均 → port 包 |
| `orion-outbox-jpa/.../CompensationStartupRecovery.java` | `WorkerIdGenerator` import → port 包 |
| `orion-outbox-jpa/.../CompensationStartupRecoveryTest.java` | 同上 |
| `orion-spring-boot-starter/.../DomainEventAutoConfig.java` | 同上 |
| `orion-integration-test/.../OutboxLeaseRecoveryIT.java` | 同上 |
| `orion-integration-test/.../OutboxSchedulerDiscoveryIT.java` | 同上 |
| `orion-integration-test/.../OutboxStartupAutoConfigIT.java` | 同上 |

### (B) orion-outbox-core pom 摘 orion-core + 补 slf4j-api + enforcer

| 文件 | 变更 |
| --- | --- |
| `orion-outbox-core/pom.xml` | 移除 `orion-core` 依赖；补 `slf4j-api` 显式声明；新增 `enforce-outbox-core-deps` 规则（allow-list: orion-api + orion-event-core + slf4j-api + lombok） |

### (C) core.outbox shim 类型兼容

| 文件 | 变更 |
| --- | --- |
| `orion-core/.../core/outbox/WorkerIdGenerator.java` | 改 `extends com.orion.outbox.core.port.WorkerIdGenerator`（空接口继承，保持向后兼容） |
| `orion-core/.../core/outbox/DefaultWorkerIdGenerator.java` | 改委托壳 `new port.DefaultWorkerIdGenerator()` 委托调用 |
| `orion-core/pom.xml` | 新增 `orion-outbox-core` 依赖（shim 需要引用 port 类型） |

### (D) 边界守卫规则收紧

| 文件 | 变更 |
| --- | --- |
| `ArchitectureRules.java` | `OUTBOX_CORE_ALLOWED_PACKAGES` 移除 `com.orion.core..`；加入 `com.orion.event..`（event-core 依赖）；更新 Javadoc / 规则描述 |
| `CoreModulesBoundaryTest.java` | 移除 `@Disabled` + `import Disabled`；outbox 测试用例改为精确扫描 `outbox.core.{compensator,port,service}` 子包（排除 outbox-jpa 代码） |

## 验收清单（来自 09-execution-plan.md §P1-4 遗留）

| 验收项 | 状态 | 验证 |
| --- | --- | --- |
| `orion-outbox-core` 不依赖 orion-core（enforcer 白名单通过）| ✅ | `enforce-outbox-core-deps passed` |
| 三 `*-core` 模块互不依赖 orion-core | ✅ | ArchUnit `CoreModulesBoundaryTest` 3 项全绿 |
| WorkerIdGenerator 旧路径 import 为 0 | ✅ | `grep -rn "import com.orion.core.outbox.WorkerIdGenerator" → 空` |
| core shim `extends port.WorkerIdGenerator` 保持类型兼容 | ✅ | 编译通过 + `orion-core` 全链下游正常 |
| P0-9 / 全量 IT 套件通过 | ✅ | 52 tests, 0 failures |

## 测试结果

| 测试/检查 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `mvn clean install -DskipTests`（全量 reactor）| 18 modules compile + enforcer | — | ✅ BUILD SUCCESS |
| `enforce-outbox-core-deps`（BannedDependencies）| 依赖白名单 | — | ✅ passed |
| `orion-integration-test`（全量）| Testcontainers MySQL 8.4 / Redis 7.2 + H2 + ArchUnit | 52 | ✅（0 skipped）|
| `CoreModulesBoundaryTest` | ArchUnit（lock-core + event-core + outbox-core）| 3 | ✅ |

## 已知遗留

1. **`core.outbox.{OutboxEventEntity,OutboxEventFactory,OutboxRepository,DefaultWorkerIdGenerator}` 旧路径仍存在** —— 作为 `@Deprecated` shim 保留，P1-9 删除。
2. **orion-outbox-jpa / orion-infrastructure / orion-spring-boot-starter 仍大量引用 `core.outbox.*` 非 WorkerIdGenerator 类型** (`OutboxEventEntity.EventState`, `OutboxEventEntity.EventType`, `OutboxEventFactory`, `OutboxRepository`) —— 属于更广义的 outbox infra 迁移，不在本轮 WorkerIdGenerator 专项范围内。触发清理：P1-4 后续 infra 拆解。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| P1-4 遗留 #1：「WorkerIdGenerator 统一迁 port，顺延后续」 | 本轮独立交付 | 用户指定为最清晰、最小的下一步；与 P1-4 infra 拆解正交 |
| CoreModulesBoundaryTest 原导入 `com.orion.outbox` 全包 | 改为精确导出 outbox-core 三子包 | `com.orion.outbox` 包含 outbox-jpa 代码，其合规引用 `core.outbox.*` 触发 ArchUnit 误报；精确限定只扫 orion-outbox-core 自身代码 |

## Refs

- 主 commit：`17b3fc1`
- 依赖任务：P1-2（orion-api）、P1-3（lock-core / outbox-core 平迁 + WorkerIdGenerator 重复遗留）、P1-4（event-core 抽取）
- 下游任务：P1-4 剩余（orion-infrastructure 拆解）、P1-9（删除 @Deprecated shim）
- 跨任务遗留已关闭：README.md §#6 WorkerIdGenerator 接口重复 → 已解决
