# P1-5 抽出 `orion-query-jpa`（QueryDSL 查询工具）

> 分支：`refactor/p1-5-extract-query-jpa` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan.md`](../09-execution-plan.md) §P1-5
> 架构规约：[`../02-architecture.md`](../02-architecture.md) §1（`orion-query-jpa`）
> 问题来源：[`../06-issue-mapping.md`](../06-issue-mapping.md) 5.1（查询工具污染 core）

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
| 处理 `ReadDb`/`QueryDslHelper` 废弃路径（`@Deprecated`、默认不再 `@Component`、迁移日志） | 硬迁至 `com.orion.query.jpa`，去 `@Component`，留 `@Deprecated` + slf4j WARN；orion-jpa 旧文件删除（无 shim） | 全仓库零消费方，沿用 P1-4 无 shim 先例；外部 import 须改为 `com.orion.query.jpa.*` |
| 新模块依赖 `orion-api` + QueryDSL JPA | 另加 `spring-boot-starter-data-jpa`（`ReadDb` 需 spring-data-jpa `Querydsl` 支持 + `EntityManager`）+ `commons-lang3`（`QuerydslWrapper` 用 `StringUtils`） | 与兄弟模块 `orion-query-mongo`（依赖 `spring-boot-starter-data-mongodb`）一致 |
| 迁移 QueryDSL 辅助类（含 APT/Q 类生成） | 未引入 APT | orion-jpa 原 APT 早已注释禁用；三类均用泛型 `EntityPathBase`/`PathBuilder`，无需 Q 类 |

## 迁移说明（下游）

- all-in-one `orion-spring-boot-starter` 迁后不再经 `orion-core` 透出 `QuerydslWrapper`；P1-7（starter 拆分）将由 `starter-jpa` 引入 `orion-query-jpa`。外部 all-in-one 用户在 P1-7 前如需 `QuerydslWrapper`，须显式添加 `orion-query-jpa` 依赖。

## Refs

- 主 commit：`9c4deb9`
- 前置任务：P1-2（orion-api）
- 下游任务：P1-7 starter 拆分引入 `orion-query-jpa`；后续 `orion-persistence-jpa` 清 baseline 第 1/2 项
