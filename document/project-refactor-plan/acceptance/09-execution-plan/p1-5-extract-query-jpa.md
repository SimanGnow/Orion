# P1-5 抽出 `orion-query-jpa`（QueryDSL 查询工具）

> 分支：`refactor/p1-5-extract-query-jpa` · 状态：✅ 已验收（review 已 followup）
> 计划章节：[`../09-execution-plan.md`](../../09-execution-plan.md) §P1-5
> 架构规约：[`../02-architecture.md`](../../02-architecture.md) §1（`orion-query-jpa`）
> 问题来源：[`../06-issue-mapping.md`](../../06-issue-mapping.md) 5.1（查询工具污染 core）

## 任务摘要

把 QueryDSL/JPA 查询工具从 `orion-core` / `orion-jpa` 剥离到独立模块 `orion-query-jpa`，使 `orion-core` 彻底摆脱 QueryDSL（compile 依赖），并收窄 `ModuleBoundaryTest` 冻结的 orion-core baseline（第 3 项 `com.querydsl`）。三类工具迁至 `com.orion.query.jpa`：`QuerydslWrapper`（推荐谓词构造器，保持 active）、`ReadDb` / `QueryDslHelper`（既有 `@Deprecated`，本轮去 `@Component` 不再自动注册并加迁移日志）。全仓库对这三类引用数为 0，纯净搬迁。

## 实现摘要

主 commit：`9c4deb9` feat(query): P1-5 抽出 orion-query-jpa — QuerydslWrapper/ReadDb/QueryDslHelper 迁出 core/jpa + ArchUnit 守卫 + baseline 收窄

### 1. 新建 `orion-query-jpa`

| 文件 | 变更 |
| --- | --- |
| `pom.xml`（根） | `<modules>` 注册 `orion-query-jpa` |
| `orion-bom/pom.xml` | dependencyManagement 增 `orion-query-jpa` 版本 |
| `orion-query-jpa/pom.xml` | 新建：`orion-api` + `querydsl-core` + `querydsl-jpa:jakarta` + `spring-boot-starter-data-jpa` + `commons-lang3`；test `junit`/`assertj`；`enforce-query-jpa-deps` banned-deps 白名单（7 项）。无 AutoConfiguration（纯工具模块） |

### 2. 三类工具迁至 `com.orion.query.jpa`

| 文件 | 变更 |
| --- | --- |
| `orion-query-jpa/.../QuerydslWrapper.java` | 从 `orion-core/application/query` 迁入，仅改包名；类体不变 |
| `orion-query-jpa/.../QueryDslHelper.java` | 从 `orion-jpa/extension` 迁入；去 `@Component`，留 `@Deprecated`，static 块加 slf4j WARN 迁移提示 |
| `orion-query-jpa/.../ReadDb.java` | 从 `orion-jpa/extension` 迁入；去 `@Component`，留 `@Deprecated`，构造器加 WARN；`QuerydslWrapper` 引用转同包 |
| 删除 | `orion-core/.../QuerydslWrapper.java`、`orion-jpa/.../QueryDslHelper.java`、`orion-jpa/.../ReadDb.java`（git 识别为 rename） |

### 3. 旧模块瘦身

| 文件 | 变更 |
| --- | --- |
| `orion-core/pom.xml` | 删除 `querydsl-core` + `querydsl-jpa`（core 自此零 QueryDSL；`spring-data-commons` / `jakarta.persistence` 保留，待后续 `orion-persistence-jpa`） |
| `orion-jpa/pom.xml` | 删除 `querydsl-jpa` 依赖 + 已失效的注释掉的 QueryDSL APT 插件块 |

### 4. ArchUnit 守卫 + baseline 收窄

| 文件 | 变更 |
| --- | --- |
| `ArchitectureRules.java` | 新增 `QUERY_JPA_ALLOWED_PACKAGES` + `queryJpaOnlyAllowedDeps()` |
| `InfrastructureSplitBoundaryTest.java` | 新增 `queryJpaOnlyAllowedDeps()` 用例（`com.orion.query.jpa`） |
| `orion-integration-test/pom.xml` | 增 `orion-query-jpa`（test scope），使 allow-list 校验非空 |
| `arch-violations-store/5b388675-...` | refreeze：移除 `com.querydsl` 违规，store 93→6 行 |
| `arch-violations-store/README.md` | baseline 表第 3 项标 ✅ 已消除 |
| `ModuleBoundaryTest.java` | javadoc：querydsl 措辞改为「P1-5 已迁出」 |

## 验收清单（来自 09-execution-plan.md §P1-5）

| 验收项 | 状态 | 验证 |
| --- | --- | --- |
| `mvn -pl orion-core dependency:tree` 无 QueryDSL（P1-1 ArchUnit 自动校验） | ✅ | dependency:tree 无 querydsl 输出；`ModuleBoundaryTest` refreeze 后 baseline 不含 `com.querydsl` |
| `orion-query-jpa` 不依赖 `orion-core` / `orion-jpa` 主类 | ✅ | pom 仅 `orion-api` + querydsl + starter-data-jpa + commons-lang3；`queryJpaOnlyAllowedDeps` allow-list 不含 `com.orion.core/jpa` |
| P0-9 测试套件全部通过；业务用 `QuerydslWrapper` 改 import（迁移日志） | ✅ | P0-9 IT 57 tests 0 failures；`ReadDb`/`QueryDslHelper` `@Deprecated` + WARN 迁移提示 |

## 测试结果

| 测试/检查 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `mvn clean install -DskipTests`（全 20 模块） | compile + enforcer | — | ✅ BUILD SUCCESS |
| `QuerydslWrapperTest` | 纯单测（仅 querydsl-core，无 JPA/Q 类） | 8 | ✅ |
| `ModuleBoundaryTest`（refreeze 后） | ArchUnit FreezingArchRule | 1 | ✅（store 93→6 行） |
| `InfrastructureSplitBoundaryTest` | ArchUnit allow-list | 5 | ✅（含新 `queryJpaOnlyAllowedDeps`） |
| `orion-integration-test` 全量（P0-9） | Testcontainers MySQL 8.4 / Redis 7.2 + H2 + ArchUnit | 57 | ✅ 0 failures |
| `orion-core dependency:tree` | 依赖检查 | — | ✅ 无 querydsl |

## 已知遗留

1. **orion-core baseline 仍含 `spring-data-commons` + `jakarta.persistence`**（baseline 第 1/2 项）— 非本任务，`QuerydslWrapper` 不涉及二者；待后续 `orion-persistence-jpa` 抽出后 refreeze 清零。**触发清理**：`orion-persistence-jpa` 抽出任务。
2. **`ReadDb` / `QueryDslHelper` 不再自动注册** — 外部若仍使用须自行装配或迁移（framework 内零消费方）。**触发清理**：P1-9 删除旧路径/迁移指南时一并处理。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| 处理 `ReadDb`/`QueryDslHelper` 废弃路径（`@Deprecated`、默认不再 `@Component`、迁移日志） | 实现落 `com.orion.query.jpa`；`com.orion.jpa.extension` 保留 `@Deprecated` 转发壳（`extends` 新类、去 `@Component`、加 WARN），`orion-jpa` 依赖 `orion-query-jpa` | 首轮误删旧路径（"无 shim"）破坏外部 import 兼容，review followup 已恢复转发壳，与计划 §P1-5（line 363）对齐——详见下「review followup 修复对照」 |
| 新模块依赖 `orion-api` + QueryDSL JPA | 另加 `spring-boot-starter-data-jpa`（`ReadDb` 需 spring-data-jpa `Querydsl` 支持 + `EntityManager`）+ `commons-lang3`（`QuerydslWrapper` 用 `StringUtils`） | 与兄弟模块 `orion-query-mongo`（依赖 `spring-boot-starter-data-mongodb`）一致 |
| 迁移 QueryDSL 辅助类（含 APT/Q 类生成） | 未引入 APT | orion-jpa 原 APT 早已注释禁用；三类均用泛型 `EntityPathBase`/`PathBuilder`，无需 Q 类 |

## 迁移说明（下游）

- 旧 import `com.orion.jpa.extension.{ReadDb,QueryDslHelper}` 由 `@Deprecated` 转发壳保留，仍可编译并打印迁移 WARN；`QuerydslWrapper` 迁至 `com.orion.query.jpa`（旧 core 路径**不留 shim**——否则会把 QueryDSL 拖回 `orion-core`，违背本任务目标）。
- review followup 恢复转发壳后 `orion-jpa → orion-query-jpa`，依赖 `orion-jpa` 的工程（含 all-in-one `orion-spring-boot-starter`）经此链重新透出查询工具；`QuerydslWrapper` 可经过渡获得。P1-7 starter 拆分后由 `starter-jpa` 显式引入 `orion-query-jpa`。

## P1 / P2 review followup 修复对照

commit：`3e1b23f` fix(query): P1-5 review followup — orion-jpa 废弃路径转发壳 + ReadDb 构造注入

### P1 orion-jpa 旧废弃路径被直接删除（与计划 §P1-5 line 363 不一致）
**根因**：首轮硬删 `com.orion.jpa.extension.ReadDb` / `QueryDslHelper`（"无 shim"），令外部仍 `import com.orion.jpa.extension.*` 的工程**编译失败**，"迁移日志"也永不触发——计划要求保留废弃路径（`@Deprecated`、不再 `@Component`、提供迁移日志）。
**修复**：在 `com.orion.jpa.extension` 恢复 `@Deprecated` 转发壳——`ReadDb` / `QueryDslHelper` `extends` 新 `com.orion.query.jpa.*`，去 `@Component`（不再自动注册），加 slf4j WARN 迁移提示；`orion-jpa` 增依赖 `orion-query-jpa`。旧 import 重新可编译，类加载即提示迁移。

### P2 ReadDb「自行注册为 Bean」路径不完整（首查 NPE）
**根因**：`ReadDb.factory()` 仍调静态 `QueryDslHelper.queryFactory()`，而后者的 `applicationContext` 仅在 `QueryDslHelper` 自身注册为 Bean 时才设置；用户只注册 `ReadDb` 会在首次查询 NPE。
**修复**：`com.orion.query.jpa.ReadDb` 改为**构造注入 `EntityManager`** 并自建独立 `JPAQueryFactory`，彻底摆脱静态上下文——注册为 Bean 即由 Spring 注入 `EntityManager`，注册即用。新增 `ReadDbJpaTest`（H2 + Hibernate 真跑 count/list/page，3 例，验证无 NPE）；`orion-query-jpa` 增 `h2` test 依赖 + `enforce-query-jpa-deps` 白名单。

**followup 验证（JDK21）**：全 20 模块 install 成功；`orion-query-jpa` 11 tests（`QuerydslWrapperTest` 8 + `ReadDbJpaTest` 3）绿；`ModuleBoundaryTest` + `InfrastructureSplitBoundaryTest` 6 绿；P0-9 全量 IT 57 tests 0 failures。

## Refs

- 主 commit：`9c4deb9`
- review followup commit：`3e1b23f`（[P1] 转发壳 + [P2] ReadDb 构造注入）
- 前置任务：P1-2（orion-api）
- 下游任务：P1-7 starter 拆分引入 `orion-query-jpa`；后续 `orion-persistence-jpa` 清 baseline 第 1/2 项

## 2026-07-29 SR-4c 取代说明

本记录中的 commit、测试数量和当日「抽出并保留 query-JPA」事实均保持为 P1-5 历史证据，不作回写。2026-07-29 用户批准且实际完成的 SR-4c 已取代当时的保留结论：`QuerydslWrapper`、`orion-query-jpa` artifact 及其 QueryDSL Maven 管理项已删除，projection-JPA 改为直接拥有 `spring-boot-starter-data-jpa`。详见 [SR-4c 验收记录](../09-execution-plan-2.x-shim-retirement/2x-sr4c-query-jpa-module-retirement.md)。
