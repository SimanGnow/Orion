# P0-1 引入 Testcontainers + `orion-integration-test` 模块骨架

> 分支：`refactor/p0-1-testcontainers-it-skeleton` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan.md`](../../09-execution-plan.md) §P0-1

## 任务摘要

在父 pom 注册新模块 `orion-integration-test`；引入 Testcontainers BOM；提供 MySQL + Redis 容器 fixture 与一个 smoke test，验证容器化基础可用。

## 实现摘要

主 commit：`ec869d1 test: P0-1 引入 Testcontainers + orion-integration-test 模块骨架`

| 影响文件 | 性质 |
| --- | --- |
| `pom.xml` | 父 pom `<modules>` 增加 `orion-integration-test` |
| `orion-bom/pom.xml` | 增加 `testcontainers-bom 2.0.5` 版本管理 |
| `orion-integration-test/pom.xml` | 新建：JUnit 5 + Testcontainers + MySQL driver + Jedis |
| `orion-integration-test/src/test/java/com/orion/it/fixture/MySqlContainerFixture.java` | 新建：MySQL 8.4 fixture，`withReuse(true)` |
| `orion-integration-test/src/test/java/com/orion/it/fixture/RedisContainerFixture.java` | 新建：Redis 7.2-alpine fixture，`withReuse(true)` |
| `orion-integration-test/src/test/java/com/orion/it/smoke/ContainerSmokeTest.java` | 新建：MySQL JDBC `SELECT 1` + Redis `PING` smoke |

## 验收清单

| 验收项 | 状态 | 说明 |
| --- | --- | --- |
| 父 pom 注册 `orion-integration-test` | ✅ | `pom.xml` line 19 |
| `orion-bom` 增加 Testcontainers BOM | ✅ | `orion-bom/pom.xml` testcontainers-bom 2.0.5 |
| `MySqlContainerFixture` + `RedisContainerFixture` | ✅ | 已实现 |
| `ContainerSmokeTest` 通过（MySQL + Redis 各拉起一次） | ✅ | 实测 6.8s 通过 |
| `@Container` 静态字段复用 | ✅ | `static final` + `withReuse(true)` |
| `Testcontainers` Maven profile（默认开启，CI 可关） | ✅ | profile `testcontainers` `activeByDefault=true`，关闭时 surefire 跳过 |

## 测试结果

| 测试 | 数量 | 状态 |
| --- | --- | --- |
| `ContainerSmokeTest` | 1 | ✅ 通过（实测 6.8s） |

## 已知遗留

1. **`orion-integration-test/pom.xml` 未依赖 `orion-spring-boot-starter`**（与计划 §P0-1 影响文件描述偏离）
   - 当前只跑容器化 smoke，未引入 Spring 上下文。
   - **修复时机**：P0-3 review followup 已补全（加入 `orion-outbox-jpa` + `orion-test-support-jpa` + `spring-boot-starter-data-jpa` + `spring-boot-testcontainers`），不再需要单独跟踪。

2. **`MySqlContainerFixture#newContainer()` 返回 raw `MySQLContainer`**（无类型参数）
   - Testcontainers 2.0 起 `MySQLContainer` 不再泛型化，raw 写法是当前最简方案。
   - 不阻塞，**保持现状**。

3. **测试日志出现 `SLF4J(W): No SLF4J providers were found.`**
   - Testcontainers 自身日志未绑定，不影响测试通过。
   - **触发清理**：后续 IT 增多时考虑加 `slf4j-simple` test 依赖。

4. **本地 `JAVA_HOME` 默认 17 需切到 21 才能编译**
   - 属于环境配置，与项目无关。

## Refs

- 主 commit：[`ec869d1`](https://github.com/simanOne/Orion/commit/ec869d1)（实际仓库 URL 待补）
- 上游 PR/Issue：N/A（本任务无关联）
- 触发的下游任务：P0-2（test-support 双层模块依赖容器化基础）、P0-3（IT 模块承载 MySQL Testcontainers 集成测试）
