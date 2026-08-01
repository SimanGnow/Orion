# 2.x-SR-2 · 退役 orion-redis / orion-infrastructure 壳模块

> 分支：`refactor/2x-sr2-shell-module-retirement` · 状态：✅ 已验收（review 已 followup ×1）
> 计划章节：[`../09-execution-plan-2.x-shim-retirement.md`](../../09-execution-plan-2.x-shim-retirement.md) §SR-2
> ADR：[`../adr/0007-shim-retirement.md`](../../adr/0007-shim-retirement.md)（§2 版本窗口 = 2.2 破坏性；SR-2 的 2.1 GA 闸门已由 2.1.0 定版满足）
> 类型：refactor（**破坏性**——旧 artifactId `orion-redis` / `orion-infrastructure` 与旧包 `com.orion.redis.*` / `com.orion.infrastructure.*` 不再存在）

## 任务摘要

整模块删除 P1-4/P1-6 遗留的两个 `@Deprecated` 兼容壳：`orion-redis`（9 类，聚合 `orion-lock-redis` + `orion-event-bus-redis`）与 `orion-infrastructure`（3 类，能力已由 `orion-event-bus-inmemory` / `orion-query-mongo` 承担），并摘除全部构建接线与「壳形态」守卫；两个壳的能力承载模块在 P1-4/P1-6 已就位，本任务不迁移任何实现，只做退役与接线收口。

## 实现摘要

主 commit：`223b195 refactor(2x-SR-2): 退役 orion-redis / orion-infrastructure 兼容壳模块`

review followup #1：见文末「review followup #1 修复对照」——守卫口径扩至明文 artifactId、测试数口径订正、派生文档面 owner 分配。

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
| `ShellModuleRetirementGuardTest.java`（新增） | SR-2 退役守卫：① 两壳目录不存在；② 全仓 `pom.xml` + 各模块 `src/main`（含 `src/main/resources` 的 `AutoConfiguration.imports`）零 `com.orion.redis` / `com.orion.infrastructure` / 两 artifactId 命中（followup #1：artifactId 改**明文词边界**匹配，覆盖 javadoc / pom `<description>` 里的悬空提及） |

> 守卫为何用源码扫描而非 ArchUnit：退役后两模块的 class 不再进 classpath，ArchUnit 只会扫到空集恒绿，无法区分「已退役」与「扫错包」；且构建接线（pom / `AutoConfiguration.imports`）本就在 classpath 之外。

## 验收清单（来自 09-2.x §SR-2）

| 验收项 | 状态 | 证据 |
| --- | --- | --- |
| ① `orion-*/src/main` + 全部 `pom.xml` + `src/main/resources`（含 `AutoConfiguration.imports`）零命中旧包名/两 artifactId（doc/acceptance/migration 历史记述不在扫描范围） | ✅（followup #1 后才真正满足字面口径） | `ShellModuleRetirementGuardTest#noRetiredShellReferencesInCodeAndBuild` + `#shellModuleDirectoriesAreGone`；followup #1 扩明文匹配后先 RED 出 7 处悬空提及、改写后 GREEN |
| ② 更名后的 `AdapterModulesBoundaryTest` 7 用例全绿 | ✅（实为 8 用例——原文件 9 用例删 2、其中 `projectionJpaOnlyAllowedDeps` 系 2.1-C2 在 SR-2 计划成文后新增，计划的「7」为成文时基数） | `AdapterModulesBoundaryTest` 8/8 |
| ③ P0-6 锁 IT 在 `orion-lock-redis` 依赖下 Testcontainers 全绿 | ✅ | `RedisLockReleaseIT` 5/5（Testcontainers Redis） |
| ④ 全量 reactor `mvn clean install` 通过 | ✅ | exit=0；全量 **517 tests** 零红（`orion-integration-test` 模块 310）。followup #1 订正：原写「310 = 全量」系把单模块聚合行误当全量 |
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
| `orion-integration-test` 模块（含全部 IT） | 混合 | **310** | ✅ |
| 全量 reactor（`mvn -o clean install`，16 个有测试的模块合计） | 混合 | **517** | ✅ |

## TDD 证据

| 验收项 | RED（命令 + 预期失败） | GREEN（同命令 + 结果） |
| --- | --- | --- |
| ①（零命中扫描 + 目录退役） | `mvn -pl orion-integration-test test -Dtest=ShellModuleRetirementGuardTest` → `Tests run: 2, Failures: 2`：`shellModuleDirectoriesAreGone` 因 `orion-redis` 目录存在失败；`noRetiredShellReferencesInCodeAndBuild` 列出 12 个壳源文件 + root pom/bom/IT pom 命中 | 同命令 → `Tests run: 2, Failures: 0` |
| ②③④⑤ | — | `mvn -o clean install` → exit=0，全量 517/517（`AdapterModulesBoundaryTest` 8、`RedisLockReleaseIT` 5、`ExampleBootstrapIT` 3 均绿） |
| followup #1 ①（明文 artifactId 零命中） | 同命令（扩口径后）→ `Tests run: 2, Failures: 1`，列出 7 个悬空提及文件（4 pom description + 2 旧构造器 javadoc + 1 `ValidationBehavior` 注释） | 改写后同命令 → `Tests run: 2, Failures: 0` |

> RED 首轮删除模块后 `shellModuleDirectoriesAreGone` 仍红一次——`git rm` 只移除受管文件，`orion-redis/target`、`orion-infrastructure/target` 构建产物目录残留；`rm -rf` 清理后 GREEN。这也验证了该断言不是恒真断言。

## 已知遗留

1. **测试基线数未重定** — 用同命令（`mvn -o clean install`）对 pre-SR-2 main `76379da` 实测基线为**全量 520 / integration-test 312**，SR-2 后为**全量 517 / integration-test 310**。delta 逐项对账（followup #1 补）：`RedisStreamPropertiesCompatTest` −1（随 orion-redis 模块删）、`ShellModulesBoundaryTest` −2、`InfrastructureSplitBoundaryTest` 10→8 −2、新增 `ShellModuleRetirementGuardTest` +2 ⇒ 全量 −3、integration-test −2，与实测完全吻合。`ExampleBootstrapIT` 用例数不变（3 个，方法改名 + 删反向断言，非删用例）。**触发清理**：`SR-4b`（§范围③ 基线重定 + 5x 门禁以新基线跑）。
2. **doc/acceptance/migration 仍留旧坐标记述** — 按 §SR-2 验收标准①，历史记述不在扫描范围。followup #1 把两处**此前无 owner 的失效面**补进 SR-4b 范围：`migration/2.0-ga-config-reference.md` §CI 守卫表仍把已删的 `ShellModulesBoundaryTest` 列为「硬规则」；`project-architecture-review-2.1.md` §3 依赖图仍画两壳节点、§4/§6 仍引用 `ShellModulesBoundaryTest` / `InfrastructureSplitBoundaryTest`（原 SR-4b 范围只写 §2/§5）。**触发清理**：`SR-4b`（migration 指南收口 + 新旧包对照表终版）。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| §SR-2 ③「`orion-integration-test/pom.xml` 摘除两依赖，P0-6 分布式锁 IT 改依赖 `orion-lock-redis`」 | 只摘除两依赖，未新增 `orion-lock-redis` | `orion-lock-redis` / `orion-event-bus-redis` / `orion-event-bus-inmemory` 三个承载模块的 test 依赖在 P1-6 拆分时已直接声明于 IT pom，旧壳依赖纯属冗余聚合；「改依赖」在事实上已完成，本任务只需删冗余 |
| §SR-2 ⑤「其余 7 个用例保留并更名」 | 保留 8 个 | 计划成文（2026-07-18）后 2.1-C2 新增 `projectionJpaOnlyAllowedDeps` 用例；口径为「删 2 个 infra 专属、其余全留」，8 = 10 - 2 |
| §SR-2 ④ 未列 `ArchitectureRules` / `ShimImportMigrationGuardTest` | 一并清理 | `infrastructureOnlyEventBusResidual()` 规则与其 allow-list 常量的唯一调用方随用例删除；`ShimImportMigrationGuardTest` 载体白名单含随壳删除的 `SimpleEventBusManager.java`，留着即成失效白名单条目 |

## Refs

- 主 commit：`223b195` · 验收：`64bc863` · review followup #1：见本文件末段
- 上游：SR-0（ADR-0007 裁决）、SR-1（`26b6c8f`+`e2b540a`+`f59715e`+`3602b1f` import 迁移）
- 下游：SR-3a（core event/bus 别名退役 + 兼容载体摘 implements）、SR-4b（基线重定 + migration 收口）

## review followup #1 修复对照（2026-07-27 复审）

复审对象 = 主 commit `223b195` + 验收 commit `64bc863`，按 finding 粒度闭环。

### P1 ① 守卫口径窄于验收标准①，src/main 残留 7 处指向已退役模块的悬空提及

**根因**：`ShellModuleRetirementGuardTest` 的 artifactId 模式写成 `<artifactId>orion-redis</artifactId>` 标签形式，只抓构建接线；验收①的字面口径却是「两 artifactId 零命中」。于是 4 个 pom `<description>` 的「从 orion-xxx 拆出」沿革、2 处 `@deprecated` javadoc、1 处 `ValidationBehavior` 注释全部漏扫——验收①打 ✅ 时并未真正证明其字面口径。

**为何不是文字洁癖**：`RedisStreamListener` / `RedisStreamPendingRecoveryScheduler` 旧构造器的 `@deprecated` 说明称兼容对象「含 orion-redis 转发壳 / 既有测试」。壳已随 SR-2 删除，该句会让 SR-3a（§0.4 裁决「旧构造器删」）误判仍有壳调用方；实测真实调用方只剩 `RedisStreamRecoveryIT:110` 与 `RedisReplayIdempotencyIT:170`（及对应 scheduler 6 参调用）。

**修复**：① 守卫改明文词边界 `(?<![\w-])orion-redis(?![\w-])`（`orion-lock-redis` / `orion-event-bus-redis` 不含该子串，不误伤），javadoc 写明为何弃用标签形式；② 4 个 pom description 改「从旧 Redis / infrastructure 聚合模块拆出，该模块已于 SR-2 退役」——沿革保留、悬空模块名消除；③ 两处旧构造器 javadoc 改为点名真实剩余调用方，直接成为 SR-3a 的输入；④ `ValidationBehavior` 注释同样处理。

**RED→GREEN**：`mvn -o -pl orion-integration-test test -Dtest=ShellModuleRetirementGuardTest` → 扩口径后 `Tests run: 2, Failures: 1` 并精确列出 7 个违例文件；改写后同命令 `Tests run: 2, Failures: 0`。

### P1 ② 测试数口径错误——把单模块数标称为全量 reactor

**根因**：`mvn clean install` 日志末尾的聚合行属 `orion-integration-test` 模块（310），被当成全量。验收④、测试结果表、遗留 1 三处均写「全量 reactor = 310 tests」；且遗留 1 的删除清单是凭改动推算、未与真实基线对账，还错记了「`ExampleBootstrapIT` 1 个反向断言用例」被删（实际用例数 3→3 未变，只是方法改名 + 删断言）。这会直接污染 SR-4b 的基线重定。

**修复**：在 `/tmp/orion-baseline` worktree 上 checkout pre-SR-2 main `76379da`，用**同一条命令** `mvn -o clean install` 实测基线 = 全量 **520** / integration-test **312**；SR-2 后 = **517** / **310**。delta −3 / −2 与删除清单（−1 `RedisStreamPropertiesCompatTest`、−2 `ShellModulesBoundaryTest`、−2 infra 用例、+2 新守卫）逐项吻合。验收④、测试结果表、遗留 1 已按双口径订正。

> M0 记录的 525 是 `mvn -q test` 口径，与 `clean install` 不可直接相减——这正是本条最初误判的诱因，已在遗留 1 写明基线命令。

### P2 ③ 两处派生文档面无 owner

**根因**：SR-4b 范围只写「migration 指南收口」与「`project-architecture-review-2.1.md` §2/§5 回填」，遗漏两处 SR-2 后立即失效的面——`migration/2.0-ga-config-reference.md` §CI 守卫表把已删的 `ShellModulesBoundaryTest` 列为「硬规则」（用户可见的配置参考，事实性错误）；`project-architecture-review-2.1.md` §3 依赖图仍画两壳节点、§4/§6 仍引用两个已删/已更名的守卫类。二者既不在扫描范围、也不在任何任务范围 = 无人认领的失效面。

**修复**：不在 2.1 快照文档上就地改写（那会篡改评审时点记录），改为把两处补进 09-2.x §SR-4b 范围②（owner 分配），并在遗留 2 写明具体条目。

**未纳入**：`02-architecture.md` 的 3 处提及经复核均为「从 orion-infrastructure 剥离」的沿革叙述，不含「当前存在两壳模块」的清单断言 → 判 `NOT_APPLICABLE`。

### 复审确认无问题的项（对抗性验证记录）

| 检查 | 结论 |
| --- | --- |
| 被删的 3 个 infra 类是否有能力损失 | 无——`git show 223b195^` 确认三者均为 `extends com.orion.eventbus.inmemory.*` 的纯转发壳（`SimpleEventBusManager` 仅多一个委派构造器） |
| `ShimImportMigrationGuardTest` 载体白名单是否留下失效条目 | 无——摘除 `SimpleEventBusManager.java` 后，其余 9 条逐一 `test -f` 验证文件存在 |
| 旧构造器是否随壳删除而失去调用方（可提前删） | 否——仍有 2 个 IT 直接构造，删除仍归 SR-3a |
| P0-6 锁 IT 是否因摘除 `orion-redis` 依赖而丢 Redisson | 否——`orion-lock-redis` test 依赖 P1-6 起即直接声明，`RedisLockReleaseIT` 5/5 绿 |
| 测试资源是否仍有 `OrionRedisAutoConfig` 的 exclude 残留 | 无——全仓 grep 仅剩 doc 历史记述与本任务说明性 javadoc |
| 全量 reactor | `mvn -o clean install` exit=0，517/517 绿（followup #1 后复跑） |
