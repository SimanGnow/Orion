# P1-1 前置边界守卫基线（ArchUnit + maven-enforcer）

> 分支：`refactor/p1-1-archunit-baseline` · 状态：✅ 已验收（review 已 followup）
> 计划章节：[`../09-execution-plan.md`](../../09-execution-plan.md) §P1-1
> 引用：[`../02-architecture.md`](../../02-architecture.md) §3、[`../05-roadmap.md`](../../05-roadmap.md) §2「模块依赖」

## 任务摘要

在进入 P1-2（抽出 orion-api / orion-spring）之前，建立 ArchUnit + maven-enforcer 边界守卫基线。采用 `FreezingArchRule.freeze()` 锁定当前 orion-core 的 3 类外部基础设施依赖（spring-data / JPA / QueryDSL），允许存在但**禁止新增**。为 orion-api 预留硬性规则（P1-2 激活）。父 pom 注册 maven-enforcer-plugin 初版（当前无模块命中，P1-2 ~ P1-8 每新建模块时追加规则）。

## 实现摘要

主 commit：`033fc27` feat(arch): P1-1 前置边界守卫基线
review followup commit：`45a4ed7` fix(arch): P1-1 review followup — enforcer 绑定 execution + API allow-list + store 安全
review followup #2 commit：`08871cb` fix(arch): P1-1 review followup #2 — OrionApiBoundaryTest 切 allow-list + enforcer includes + 验收 doc 去重

### 1. ArchUnit 规则常量 + 测试

| 文件 | 变更 |
| --- | --- |
| `ArchitectureRules.java` | 新建——`API_BANNED_PACKAGES`（8 类禁止包）、`CORE_BASELINE_BANNED_PACKAGES`（3 类）、`noDependencyOn()` 规则工厂、`apiNoExternalDeps()` 硬性规则 |
| `ModuleBoundaryTest.java` | 新建——`FreezingArchRule.freeze()` 包装 orion-core banned 规则，首次运行写入 `arch-violations-store/` 作为 baseline |
| `OrionApiBoundaryTest.java` | 新建——orion-api 硬性规则（`@Disabled`，P1-2 创建 orion-api 模块后激活） |

### 2. ArchUnit freeze store 配置

| 文件 | 变更 |
| --- | --- |
| `archunit.properties` | 新建——`freeze.store.default.path=src/test/resources/arch-violations-store`；`allowStoreCreation=true`（首建 baseline）→ review followup 后改为 `false`（refreeze 由命令行临时打开） |
| `arch-violations-store/stored.rules` | ArchUnit 自动生成——baseline 规则指纹（UUID → 规则描述映射） |
| `arch-violations-store/5b388675-*.csv` | ArchUnit 自动生成——当前违规明细（约 80 条：AggregateRoot @MappedSuperclass/@Version/@EmbeddedId、DomainRepository extends Repository、QuerydslWrapper 全量） |
| `arch-violations-store/README.md` | 仅人读——3 项违规摘要 + 清理责任人（P1-5）+ refreeze 操作指南 |

### 3. maven-enforcer-plugin 初版

| 文件 | 变更 |
| --- | --- |
| 父 `pom.xml` | `pluginManagement` 中注册 `maven-enforcer-plugin:3.5.0` + `bannedDependencies` allow-list（仅 `jakarta.validation:jakarta.validation-api`）；`build.plugins` 绑定 `verify` phase execution，默认 `skip=true`；review followup 后 `excludes` → `includes`（allow-list 模式） |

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
| maven-enforcer-plugin 注册并绑定 verify，默认 skip | ✅ | `pluginManagement` allow-list + `build.plugins` execution（`skip=true`）；`mvn verify -Denforcer.skip.banned-deps=false` 可手动验证 |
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

3. **maven-enforcer-plugin 对新建 *-core 模块的独立 bannedDependencies 规则待追加**
   - 当前 `bannedDependencies.includes` 为 orion-api 的 allow-list（仅 `jakarta.validation:jakarta.validation-api`）。P1-3 ~ P1-8 新建的 `orion-event-core` / `orion-outbox-core` / `orion-lock-core` 等模块有各自不同的依赖许可范围（如允许 `orion-api` + `slf4j`），不能直接复用 orion-api 的 allow-list。
   - **触发清理**：每个新建模块在其 pom 中声明自己的 `<plugin><artifactId>maven-enforcer-plugin</artifactId>` 并覆盖 `bannedDependencies` 配置。

## P1 / P2 review followup 修复对照

commit：`45a4ed7` fix(arch): P1-1 review followup — enforcer 绑定 execution + API allow-list + store 安全

### P2 maven-enforcer-plugin 仅在 pluginManagement 注册，不会被执行
**根因**：父 pom 仅在 `pluginManagement` 配置规则，无模块声明执行 → `mvn verify` 不触发 enforcer → P1-2 即使追加 excludes 也形同虚设。
**修复**：
- 父 pom `<build><plugins>` 新增 enforcer execution：绑定 `verify` phase，`<skip>${enforcer.skip.banned-deps}</skip>`，默认 `true`
- P1-2 orion-api 在其 pom 中设 `<enforcer.skip.banned-deps>false</enforcer.skip.banned-deps>` 激活

### P2 orion-api 规则为 deny-list，不满足「仅允许 JDK + jakarta.validation」
**根因**：`apiNoExternalDeps()` 只禁止 Spring/JPA/Redis/QueryDSL/Reactor，Guava、Jackson、Gson 等仍可进入 API 层；enforcer 也仅 deny-list。
**修复**：
- 新增 `API_ALLOWED_PACKAGES` 正向 allow-list 常量（`com.orion.api..` / `java..` / `jakarta.validation..`）
- 新增 `apiOnlyAllowedDeps()` 工厂方法（`resideInAnyPackage` 正向规则）
- P1-2 激活时将 `OrionApiBoundaryTest` 切换至 allow-list 规则

### P3 freeze.store.default.allowStoreCreation=true 弱化 baseline 权威
**根因**：CI 上若 freeze store 被误删或规则 key 漂移，ArchUnit 会静默重新生成 baseline 并测试通过，失去「store 是 baseline 唯一权威来源」的约束力。
**修复**：`allowStoreCreation` 改为 `false`；本地 refreeze 用命令行 `-Dfreeze.store.default.allowStoreCreation=true` 临时打开

### P3 arch-violations-store/README.md 尾随空格
**修复**：`sed 's/[[:space:]]*$//'` 清理

### review followup #2

commit：`08871cb` fix(arch): P1-1 review followup #2 — OrionApiBoundaryTest 切 allow-list + enforcer includes + 验收 doc 去重

#### P2 OrionApiBoundaryTest 仍调用旧 deny-list
**根因**：`OrionApiBoundaryTest.orionApiNoExternalDeps()` 调 `apiNoExternalDeps()`（deny-list），`apiOnlyAllowedDeps()` 已定义但未被测试引用；P1-2 只移除 `@Disabled` 后 Guava/Jackson/Gson 等仍可通过。
**修复**：测试切换为调用 `apiOnlyAllowedDeps()`（`resideInAnyPackage("com.orion.api..", "java..", "jakarta.validation..")`）；方法名从 `orionApiNoExternalDeps` 改为 `orionApiOnlyAllowedDeps`；Javadoc `@see` 指向 `API_ALLOWED_PACKAGES`。

#### P2 enforcer bannedDependencies.excludes 为空，allow-list=0 条 ≠ 约束
**根因**：`<excludes>` 为空列表且 `<skip>` 控制是否执行 → P1-2 设 `skip=false` 后 enforcer 执行但无任何依赖被禁止。
**修复**：`<excludes>` 改为 `<includes>`（allow-list 模式），仅允许 `jakarta.validation:jakarta.validation-api`；所有其他依赖自动被 ban。

#### P3 验收文档后半段与前半段事实不一致
**根因**：§2 仍写 `allowStoreCreation=true`；§3 仍写「pluginManagement 中注册」「excludes 为空」；followup 段落有纠正但主文未更新。
**修复**：§2 标注首建 baseline=true → review followup 后改为 false；§3 更新为 pluginManagement allow-list + build.plugins execution；验收清单对应行更新；已知遗留 #3 重写为描述新建模块独立规则。

## Refs

- 主 commit：`033fc27` + followup `45a4ed7` + followup #2 `08871cb`
- 依赖任务：P0-1 ~ P0-9（已验收/部分验收）
- 下游任务：P1-2（抽出 orion-api + 激活 OrionApiBoundaryTest）、P1-3~P1-8（每新建模块时追加 ArchUnit 规则 + maven-enforcer bannedDependencies）、P1-9（移除 freeze 开启硬性规则）