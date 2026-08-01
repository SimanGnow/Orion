# 2.x-SR-4c · 退役 Query-JPA 模块与 `QuerydslWrapper`

> 分支：`refactor/2x-sr4c-query-jpa-module-retirement` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-2.x-shim-retirement.md`](../../09-execution-plan-2.x-shim-retirement.md) §SR-4c
> 实施计划：[`../../../docs/superpowers/plans/2026-07-29-sr-4c-query-jpa-module-retirement.md`](../../../../docs/superpowers/plans/2026-07-29-sr-4c-query-jpa-module-retirement.md)
> ADR：[`../adr/0007-shim-retirement.md`](../../adr/0007-shim-retirement.md) §3.6.1
> 类型：refactor（**破坏性**——`com.orion:orion-query-jpa` artifact 与 `com.orion.query.jpa.QuerydslWrapper` 不再存在）

## 任务摘要

2026-07-29，用户确认 `QuerydslWrapper` 与整个 `orion-query-jpa` 模块均没有内外部消费者，批准在 2.2 窗口删除，不提供替代查询抽象或兼容 jar。`orion-projection-jpa` 不再借该模块获得编译期 JPA/Boot API，而是直接声明 `spring-boot-starter-data-jpa`；其投影持久化与自动配置语义保持不变。

## 实现摘要

实现按「RED 守卫 → 决策冻结 → 原子删除 → 实际容器验收」完成：

- `5540d6d docs(2x-SR-4c): approve query-jpa module retirement design`
- `f506ec1 docs(2x-SR-4c): add query-jpa retirement plan`
- `43be878 test(2x-SR-4c): add query-jpa retirement guard`
- `48d85b8 docs(2x-SR-4c): approve query-jpa module retirement`
- `9cd651a refactor(2x-SR-4c): retire query-jpa module`

### 精确删除 manifest

整个 `orion-query-jpa/` 目录及以下三项受管文件已删除：

- `orion-query-jpa/pom.xml`
- `orion-query-jpa/src/main/java/com/orion/query/jpa/QuerydslWrapper.java`
- `orion-query-jpa/src/test/java/com/orion/query/jpa/QuerydslWrapperTest.java`

没有新增 `QuerydslWrapper` 替身、兼容 artifact 或新的查询抽象。

### Maven 图收口

| 边/所有权 | SR-4c 结果 |
| --- | --- |
| 根 reactor | 删除 `orion-query-jpa` module 入口 |
| BOM | 删除 query-JPA managed artifact，以及仅由该模块使用的 `querydsl.version` 和两条 QueryDSL dependency-management 项 |
| `orion-spring-boot-starter-jpa` | 删除 query-JPA 直接依赖与 Enforcer include；JPA/outbox/Flyway 链不变 |
| `orion-projection-jpa` | 用直接 `org.springframework.boot:spring-boot-starter-data-jpa` dependency 取代 query-JPA，并同步替换 Enforcer include |
| `orion-integration-test` | 删除仅为 query-JPA ArchUnit 规则存在的 test-scope 依赖 |

直接 starter 是必要的保留依赖：projection 生产代码实际使用 `jakarta.persistence`，并在 `OrionProjectionJpaAutoConfig` 中使用 Spring Boot auto-configuration 与 context API；只保留 `jakarta.persistence-api` 不能维持这条编译和自动配置契约。

### 架构与旧 guard 的职责切分

- 删除 `QUERY_JPA_ALLOWED_PACKAGES`、`queryJpaOnlyAllowedDeps()` 与对应的 `AdapterModulesBoundaryTest` 用例。
- `PROJECTION_JPA_ALLOWED_PACKAGES` 删除 `com.orion.query.jpa..`，描述改为 projection-core + 直接 JPA/Boot API；`ModuleBoundaryTest` 保留 API/core 对 `com.querydsl..` 的预防性禁带，防止依赖回流。
- `JpaShimAndContractRetirementGuardTest` 不再断言后续已退役模块/`QuerydslWrapper` 存在，只保留 SR-4a 的 `ReceivedEvent`、Outbox 契约和 `orion-jpa → orion-query-jpa` 旧边证明。
- 新增 `QueryJpaModuleRetirementGuardTest` 负责目录、三文件 manifest、五个 active POM、活跃 Java/resource/POM FQN 路由、QueryDSL 管理项与 projection 直接 starter 形状。

## 验收清单

| 验收项 | 状态 | 证据 |
| --- | --- | --- |
| 三文件 manifest 与整个模块目录不存在 | ✅ | `QueryJpaModuleRetirementGuardTest#moduleDirectoryAndTrackedFilesAreGone` GREEN；`test ! -d orion-query-jpa` exit=0 |
| reactor、BOM、starter、projection、IT 五类 Maven 边均收口 | ✅ | guard 的 POM 断言 GREEN；POM QueryDSL/query-JPA 扫描零命中 |
| projection-JPA 显式拥有 JPA/Boot 契约 | ✅ | 精确 dependency-block regex 和 Enforcer include 断言 GREEN；projection focused 5 tests GREEN |
| 活跃 FQN/资源/POM 路由归零 | ✅ | guard active-route 用例 GREEN；独立 FQN 扫描零命中（两份历史 retirement guard 除外） |
| SR-4a 删除证据与 Outbox/received-event 红线仍有效 | ✅ | `JpaShimAndContractRetirementGuardTest` 6/6 GREEN |
| projection 持久化与自动配置未回归 | ✅ | `ProjectionFidelityIT` 10/10，真实 Kafka/Mongo/MySQL Testcontainers GREEN |
| 完整 reactor 可构建 | ✅ | 一次 `-Dskip.testcontainers=false clean install` exit=0 |

## 测试结果

### RED → GREEN

先提交不依赖 query-JPA 编译类路径的 guard。删除前运行以下命令得到预期 RED：4 tests / 4 failures / 0 errors，失败原因仅为模块/三文件仍在、五个 POM 尚保留 ownership、活跃 FQN 仍在、projection 尚未直接声明 starter；没有 Docker、编译或文档扫描噪声。

```bash
mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=QueryJpaModuleRetirementGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

删除后同一守卫 GREEN（4/4）。以下 focused 回归均 exit=0：

| 命令目标 | 结果 |
| --- | --- |
| `orion-projection-jpa -am`: `JpaProjectionStoreTest,ProjectionJpaAutoConfigurationImportsTest,ProjectionJpaStoreAutoConfigTest` | ✅ 5 tests |
| `orion-spring-boot-starter-jpa -am`: `JpaAutoConfigurationImportsTest,ProjectionAutoConfigOptInTest,StarterJpaAutoConfigurationTest` | ✅ 19 tests |
| `orion-integration-test -am`: `QueryJpaModuleRetirementGuardTest,JpaShimAndContractRetirementGuardTest,AdapterModulesBoundaryTest,ModuleBoundaryTest` | ✅ 18 tests |

受限沙箱会阻止 Mockito 附加其 JVM agent；同一 focused 命令在允许 agent attachment 的正常 JVM 环境重跑均通过，此环境限制不属于产品回归。

### 活跃路由与容器验收

下列删除后检查均为零命中/exit=0：

```bash
rg -n --glob '*.java' --glob '*.xml' --glob 'pom.xml' --glob '!**/target/**' \
  'com\.orion\.query\.jpa|orion-query-jpa' . | \
  rg -v 'QueryJpaModuleRetirementGuardTest|JpaShimAndContractRetirementGuardTest'

rg -n --glob 'pom.xml' --glob '!**/target/**' \
  'com\.querydsl|querydsl\.version' .

test ! -d orion-query-jpa
```

真实 projection 链路在 Docker/Testcontainers 环境执行并通过：

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am -Dskip.testcontainers=false \
  -Dtest=ProjectionFidelityIT,QueryJpaModuleRetirementGuardTest,JpaShimAndContractRetirementGuardTest,AdapterModulesBoundaryTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
# 结果：exit=0；ProjectionFidelityIT 10/10、SR-4c guard 4/4、SR-4a guard 6/6、adapter boundary 7/7。
```

最终只执行并记录一次真实容器全 reactor：

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -Dskip.testcontainers=false clean install
# 结果：exit=0。
```

## TDD 证据

| 验收面 | RED | GREEN |
| --- | --- | --- |
| artifact/POM/FQN 边界 | 删除前同一 guard 的四项全部失败，各自指向真实待清理面 | 原子删除后同一 4 项全绿，并由 focused 与全 reactor 再验证 |
| projection JPA 契约 | 缺少直接 starter，guard 精确 dependency-block 断言失败 | 直接 starter + Enforcer include 存在，store/auto-config focused 回归 GREEN |
| 历史 SR-4a 契约 | 不属于本次 RED 目标 | 删除后 6 项 SR-4a guard 仍绿，确认没有扩大到 Outbox/received-event 行为 |

## 未在本任务完成

1. 没有变更 schema、Flyway、Outbox 或 received-event 持久化行为；`ReceivedEventRepository` 及其两个单参数 default method 仍是 ADR-0007 永久红线。
2. 没有重定测试基线，也没有执行 SR-4b 的 5 次零 flaky 门禁；本记录只陈述一次全量真实 Testcontainers reactor GREEN。
3. 全局 `git diff --check` 仍会报告用户既有的 `docs/superpowers/specs/2026-07-25-cqrs-projection-fidelity-design.md:4` 尾随空格；SR-4c 所涉文件的 scoped 检查通过，该既有改动未被暂存或提交。

## Refs

- 上游：P1-5（历史模块抽取）、SR-3b（历史 shim 退役范围）、SR-4a（JPA/API 契约退役）
- 下游：SR-4b（migration 最终收口、基线重定、5x 零 flaky 门禁）
