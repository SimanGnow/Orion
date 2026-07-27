# 2.x-SR-2 · 退役 orion-redis / orion-infrastructure 壳模块

> 分支：`refactor/2x-sr2-shell-module-retirement` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-2.x-shim-retirement.md`](../09-execution-plan-2.x-shim-retirement.md) §SR-2
> ADR：[`../adr/0007-shim-retirement.md`](../adr/0007-shim-retirement.md)（§2 版本窗口 = 2.2 破坏性；SR-2 的 2.1 GA 闸门已由 2.1.0 定版满足）
> 类型：refactor（**破坏性**——旧 artifactId `orion-redis` / `orion-infrastructure` 与旧包 `com.orion.redis.*` / `com.orion.infrastructure.*` 不再存在）

## 任务摘要

整模块删除 P1-4/P1-6 遗留的两个 `@Deprecated` 兼容壳：`orion-redis`（9 类，聚合 `orion-lock-redis` + `orion-event-bus-redis`）与 `orion-infrastructure`（3 类，能力已由 `orion-event-bus-inmemory` / `orion-query-mongo` 承担），并摘除全部构建接线与「壳形态」守卫；两个壳的能力承载模块在 P1-4/P1-6 已就位，本任务不迁移任何实现，只做退役与接线收口。

## 实现摘要

主 commit：`223b195 refactor(2x-SR-2): 退役 orion-redis / orion-infrastructure 兼容壳模块`

### 1. 壳模块删除

| 文件 | 变更 |
| --- | --- |
| `orion-redis/**`（pom + 9 主类 + `RedisStreamPropertiesCompatTest` + `AutoConfiguration.imports` + `application-redis-example.yml`） | 删 |
| `orion-infrastructure/**`（pom + `InMemoryEventBus`/`NoOpIntegrationEventBus`/`SimpleEventBusManager`） | 删 |

### 2. 构建接线

| 文件 | 变更 |
| --- | --- |
| `pom.xml` | `<modules>` 摘除 `orion-infrastructure` / `orion-redis` 两行 |
| `orion-bom/pom.xml` | 摘除两个 `dependencyManagement` 坐标 |
| `orion-integration-test/pom.xml` | 摘除 `orion-redis` / `orion-infrastructure` 两个 test 依赖；P0-6 锁 IT 所需 Redisson 由既有 `orion-lock-redis` 依赖承载（能力等价，无需新增） |
| `orion-event-bus-redis/.../OrionEventBusRedisAutoConfig.java` | `redisStreamProperties` 的 `@Primary` javadoc 改写：消歧对象（旧壳的子类型 bean）已退役，标记保留以兼容自行注册子类型属性 bean 的业务方 |

### 3. 测试侧清理与守卫重整

| 文件 | 变更 |
| --- | --- |
| `ExampleBootstrapIT.java` | 删 `OrionRedisAutoConfig` exclude、classpath 注释项与「上下文无 `com.orion.redis.*` bean」反向断言（壳已不存在，断言恒真）；保留 `IntegrationEventBus` 是新模块 `RedisEventBus` 的正向断言 |
| `EventE2EPublishChainIT.java`、`CommandToAfterCommitLatencyBenchmark.java` | 删 `OrionRedisAutoConfig` exclude |
| `ShellModulesBoundaryTest.java` | 整删（纯壳形态守卫，守卫对象已消失） |
| `InfrastructureSplitBoundaryTest.java` → `AdapterModulesBoundaryTest.java` | 删 `infrastructureOnlyEventBusResidualDeps` / `infrastructureOnlyEventBusResidualClasses` 两个 infra 专属用例；其余 8 个长期模块边界守卫保留并更名（P1-4 split 语境已消失） |
| `ArchitectureRules.java` | 删 `INFRASTRUCTURE_RESIDUAL_ALLOWED_PACKAGES` 常量与 `infrastructureOnlyEventBusResidual()` 规则（唯一调用方已删） |
| `ShimImportMigrationGuardTest.java` | 载体白名单摘除 `orion-infrastructure/.../SimpleEventBusManager.java`（随壳删除），javadoc 同步 |
| `ShellModuleRetirementGuardTest.java`（新增） | SR-2 退役守卫：① 两壳目录不存在；② 全仓 `pom.xml` + 各模块 `src/main`（含 `src/main/resources` 的 `AutoConfiguration.imports`）零 `com.orion.redis` / `com.orion.infrastructure` / 两 artifactId 命中 |

> 守卫为何用源码扫描而非 ArchUnit：退役后两模块的 class 不再进 classpath，ArchUnit 只会扫到空集恒绿，无法区分「已退役」与「扫错包」；且构建接线（pom / `AutoConfiguration.imports`）本就在 classpath 之外。

## 验收清单（来自 09-2.x §SR-2）

| 验收项 | 状态 | 证据 |
| --- | --- | --- |
| ① `orion-*/src/main` + 全部 `pom.xml` + `src/main/resources`（含 `AutoConfiguration.imports`）零命中旧包名/两 artifactId（doc/acceptance/migration 历史记述不在扫描范围） | ✅ | `ShellModuleRetirementGuardTest#noRetiredShellReferencesInCodeAndBuild` + `#shellModuleDirectoriesAreGone` |
| ② 更名后的 `AdapterModulesBoundaryTest` 7 用例全绿 | ✅（实为 8 用例——原文件 9 用例删 2、其中 `projectionJpaOnlyAllowedDeps` 系 2.1-C2 在 SR-2 计划成文后新增，计划的「7」为成文时基数） | `AdapterModulesBoundaryTest` 8/8 |
| ③ P0-6 锁 IT 在 `orion-lock-redis` 依赖下 Testcontainers 全绿 | ✅ | `RedisLockReleaseIT` 5/5（Testcontainers Redis） |
| ④ 全量 reactor `mvn clean install` 通过 | ✅ | exit=0，`Tests run: 310, Failures: 0, Errors: 0` |
| ⑤ `ExampleBootstrapIT` 无需 exclude 即绿 | ✅ | `ExampleBootstrapIT` 3/3（已删 `OrionRedisAutoConfig` exclude） |

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `ShellModuleRetirementGuardTest` | 源码/构建资源扫描单测 | 2 | ✅ |
| `AdapterModulesBoundaryTest` | ArchUnit 边界守卫 | 8 | ✅ |
| `ShimImportMigrationGuardTest` | SR-1 源码扫描守卫（回归） | 1 | ✅ |
| `RedisLockReleaseIT` | Testcontainers IT（P0-6） | 5 | ✅ |
| `ExampleBootstrapIT` | Testcontainers IT | 3 | ✅ |
| `EventE2EPublishChainIT` | Testcontainers IT | 2 | ✅ |
| 全量 reactor（`mvn clean install`，含全部 IT） | 混合 | **310** | ✅ |

## TDD 证据

| 验收项 | RED（命令 + 预期失败） | GREEN（同命令 + 结果） |
| --- | --- | --- |
| ①（零命中扫描 + 目录退役） | `mvn -pl orion-integration-test test -Dtest=ShellModuleRetirementGuardTest` → `Tests run: 2, Failures: 2`：`shellModuleDirectoriesAreGone` 因 `orion-redis` 目录存在失败；`noRetiredShellReferencesInCodeAndBuild` 列出 12 个壳源文件 + root pom/bom/IT pom 命中 | 同命令 → `Tests run: 2, Failures: 0` |
| ②③④⑤ | — | `mvn -o clean install` → exit=0，310/310（`AdapterModulesBoundaryTest` 8、`RedisLockReleaseIT` 5、`ExampleBootstrapIT` 3 均绿） |

> RED 首轮删除模块后 `shellModuleDirectoriesAreGone` 仍红一次——`git rm` 只移除受管文件，`orion-redis/target`、`orion-infrastructure/target` 构建产物目录残留；`rm -rf` 清理后 GREEN。这也验证了该断言不是恒真断言。

## 已知遗留

1. **测试基线数未重定** — SR-2 删除了 `RedisStreamPropertiesCompatTest`（1）、`ShellModulesBoundaryTest`（2）、`InfrastructureSplitBoundaryTest` 2 个 infra 用例、`ExampleBootstrapIT` 1 个反向断言用例，新增 `ShellModuleRetirementGuardTest`（2）；当前全量 reactor = **310 tests**。**触发清理**：`SR-4b`（§范围③ 测试基线重定 + 5x 门禁以新基线跑）。
2. **doc/acceptance/migration 仍留旧坐标记述** — 按 §SR-2 验收标准①，历史记述不在扫描范围，`ShellModuleRetirementGuardTest` 亦不扫。**触发清理**：`SR-4b`（migration 指南收口，写「2.x 退役已完成」章节与新旧包对照表终版）。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| §SR-2 ③「`orion-integration-test/pom.xml` 摘除两依赖，P0-6 分布式锁 IT 改依赖 `orion-lock-redis`」 | 只摘除两依赖，未新增 `orion-lock-redis` | `orion-lock-redis` / `orion-event-bus-redis` / `orion-event-bus-inmemory` 三个承载模块的 test 依赖在 P1-6 拆分时已直接声明于 IT pom，旧壳依赖纯属冗余聚合；「改依赖」在事实上已完成，本任务只需删冗余 |
| §SR-2 ⑤「其余 7 个用例保留并更名」 | 保留 8 个 | 计划成文（2026-07-18）后 2.1-C2 新增 `projectionJpaOnlyAllowedDeps` 用例；口径为「删 2 个 infra 专属、其余全留」，8 = 10 - 2 |
| §SR-2 ④ 未列 `ArchitectureRules` / `ShimImportMigrationGuardTest` | 一并清理 | `infrastructureOnlyEventBusResidual()` 规则与其 allow-list 常量的唯一调用方随用例删除；`ShimImportMigrationGuardTest` 载体白名单含随壳删除的 `SimpleEventBusManager.java`，留着即成失效白名单条目 |

## Refs

- 主 commit：`223b195`
- 上游：SR-0（ADR-0007 裁决）、SR-1（`26b6c8f`+`e2b540a`+`f59715e`+`3602b1f` import 迁移）
- 下游：SR-3a（core event/bus 别名退役 + 兼容载体摘 implements）、SR-4b（基线重定 + migration 收口）
