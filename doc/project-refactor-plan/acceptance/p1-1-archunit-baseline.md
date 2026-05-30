# P1-1 前置边界守卫基线（ArchUnit + maven-enforcer）

> 分支：`refactor/p1-1-archunit-baseline` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan.md`](../09-execution-plan.md) §P1-1
> 引用：[`../02-architecture.md`](../02-architecture.md) §3、[`../05-roadmap.md`](../05-roadmap.md) §2「模块依赖」

## 任务摘要

在进入 P1-2（抽出 orion-api / orion-spring）之前，建立 ArchUnit + maven-enforcer 边界守卫基线。采用 `FreezingArchRule.freeze()` 锁定当前 orion-core 的 3 类外部基础设施依赖（spring-data / JPA / QueryDSL），允许存在但**禁止新增**。为 orion-api 预留硬性规则（P1-2 激活）。父 pom 注册 maven-enforcer-plugin 初版（当前无模块命中，P1-2 ~ P1-8 每新建模块时追加规则）。

## 实现摘要

主 commit：`033fc27` feat(arch): P1-1 前置边界守卫基线

### 1. ArchUnit 规则常量 + 测试

| 文件 | 变更 |
| --- | --- |
| `ArchitectureRules.java` | 新建——`API_BANNED_PACKAGES`（8 类禁止包）、`CORE_BASELINE_BANNED_PACKAGES`（3 类）、`noDependencyOn()` 规则工厂、`apiNoExternalDeps()` 硬性规则 |
| `ModuleBoundaryTest.java` | 新建——`FreezingArchRule.freeze()` 包装 orion-core banned 规则，首次运行写入 `arch-violations-store/` 作为 baseline |
| `OrionApiBoundaryTest.java` | 新建——orion-api 硬性规则（`@Disabled`，P1-2 创建 orion-api 模块后激活） |

### 2. ArchUnit freeze store 配置

| 文件 | 变更 |
| --- | --- |
| `archunit.properties` | 新建——`freeze.store.default.path=src/test/resources/arch-violations-store` + `allowStoreCreation=true` |
| `arch-violations-store/stored.rules` | ArchUnit 自动生成——baseline 规则指纹（UUID → 规则描述映射） |
| `arch-violations-store/5b388675-*.csv` | ArchUnit 自动生成——当前违规明细（约 80 条：AggregateRoot @MappedSuperclass/@Version/@EmbeddedId、DomainRepository extends Repository、QuerydslWrapper 全量） |
| `arch-violations-store/README.md` | 仅人读——3 项违规摘要 + 清理责任人（P1-5）+ refreeze 操作指南 |

### 3. maven-enforcer-plugin 初版

| 文件 | 变更 |
| --- | --- |
| 父 `pom.xml` | `pluginManagement` 中注册 `maven-enforcer-plugin:3.5.0`，`bannedDependencies.searchTransitive=false`，初版 `excludes` 为空（无现有模块命中） |

### 4. 依赖管理

| 文件 | 变更 |
| --- | --- |
| `orion-bom/pom.xml` | 新增 `archunit-junit5:1.4.0` 版本管理 |
| `orion-integration-test/pom.xml` | 新增 `archunit-junit5` (test) + `orion-core` (test) 直接依赖 |

## 验收清单（来自 09-execution-plan.md §P1-1）

| 验收项 | 状态 | 验证 |
| --- | --- | --- |
| ArchUnit freeze baseline 建立：orion-core 3 处违规冻结，不阻塞 CI | ✅ | `ModuleBoundaryTest` 首次运行 → freeze store 写入 → 通过；二次运行 → 无新增违规 → 通过 |
| 除了基线违规外，orion-core 无新依赖/新 import 违规 | ✅ | 基线 frozen 后二次运行 0/0/0 |
| orion-api 硬性规则就位（P1-2 激活） | ✅ | `OrionApiBoundaryTest` 已定义，`@Disabled` 等待 P1-2 |
| maven-enforcer-plugin 注册但不对现有模块生效 | ✅ | `pluginManagement` 中注册，初版 `excludes` 为空 |
| arch-violations-store/ 提交进 git 作为 baseline 唯一权威来源 | ✅ | `stored.rules` + 约 80 条违规 CSV 已提交 |

## 测试结果

| 测试类 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `ModuleBoundaryTest` | ArchUnit freeze baseline | 1 | ✅（首次 → freeze 建 baseline → 通过；二次 → 无新增 → 通过） |
| `OrionApiBoundaryTest` | ArchUnit hard rule | 1 | ⏸️ `@Disabled`（P1-2 激活） |

## 已知遗留

1. **`spring-context` 依赖未纳入 baseline banned 列表**
   - `orion-core` 当前依赖 `org.springframework:spring-context`（`@Service` 元注解使用），不在本任务 CORE_BASELINE_BANNED_PACKAGES 中。
   - **触发清理**：P1-2（移除 `@Service`）+ P1-3（抽出 `*-core`）消除依赖后，在 P1-9 收口时将 `org.springframework..` 加入 orion-core 硬性 banned 列表。

2. **ArchUnit freeze store 路径使用文件系统相对路径**
   - `src/test/resources/arch-violations-store` 依赖 Maven 以模块 basedir 为 CWD 的习惯。极端非 Maven 执行环境可能需要适配。
   - **保持现状**：Maven + IDE 标准执行均按模块 basedir 运行，此路径正确。

3. **maven-enforcer-plugin 初版 excludes 为空**
   - 当前无 `orion-api` 或其他新建模块命中规则，CI 不触发 enforcer。
   - **触发清理**：P1-2 创建 `orion-api` 时在排除列表追加对应条目；此后每个 P1 新建模块同步追加。

## Refs

- 主 commit：`033fc27`
- 依赖任务：P0-1 ~ P0-9（已验收/部分验收）
- 下游任务：P1-2（抽出 orion-api + 激活 OrionApiBoundaryTest）、P1-3~P1-8（每新建模块时追加 ArchUnit 规则 + maven-enforcer bannedDependencies）、P1-9（移除 freeze 开启硬性规则）