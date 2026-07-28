# SR-4c Query-JPA Module Retirement Design

> 状态：**已批准**（2026-07-29）
> 前置：SR-4a 已完成并保留了 `QuerydslWrapper` / `orion-query-jpa`；本设计是用户随后批准的扩展裁决，不改写 SR-4a 当日的验收事实。
> 版本窗口：2.2 破坏性窗口

## Goal

在不改变 JPA 投影、Outbox 或数据库语义的前提下，彻底退役无内外部消费者的 `orion-query-jpa` artifact 和 `QuerydslWrapper`。删除必须同时消除 reactor、BOM、starter、投影模块、集成测试和架构守卫中仅为该模块存在的依赖边，不能留下失效坐标或偶然传递依赖。

## Confirmed facts

- `orion-query-jpa` 当前只剩三个受跟踪文件：模块 POM、`QuerydslWrapper.java` 与 `QuerydslWrapperTest.java`。
- 仓内没有业务或生产源码 import `com.orion.query.jpa.*` / `QuerydslWrapper`；用户确认也没有外部消费者。
- 仍存在五类活跃构建边：根 reactor、`orion-bom`、`orion-spring-boot-starter-jpa`、`orion-projection-jpa` 与 `orion-integration-test`。
- `orion-projection-jpa` 虽未使用 QueryDSL，却经 query-JPA 的 `spring-boot-starter-data-jpa` 传递获得 `jakarta.persistence`、Spring Boot auto-configuration 和 context 的编译类路径。只声明 `jakarta.persistence-api` 不足以维持该模块的生产编译边界。

## Approved design

### 1. Artifact and dependency retirement

删除整个 `orion-query-jpa/` 目录（POM、`QuerydslWrapper.java`、`QuerydslWrapperTest.java`），并删除：

- 根 `pom.xml` 中的 reactor module；
- `orion-bom` 的 `orion-query-jpa` managed artifact、`querydsl.version` 属性，以及只服务该模块的 `querydsl-core` / `querydsl-jpa` dependency-management 条目；
- `orion-spring-boot-starter-jpa` 的 query-JPA dependency 和 Enforcer include；
- `orion-integration-test` 的 test-scope dependency；
- `orion-projection-jpa` 的 query-JPA dependency 和 Enforcer include。

为保持 `orion-projection-jpa` 的既有编译/自动配置能力，它改为**直接**依赖 `org.springframework.boot:spring-boot-starter-data-jpa`，Enforcer allow-list 同步改为允许该 starter。这只是将原有传递依赖显式化；不引入 QueryDSL，也不改变投影 JPA 的运行时行为。

### 2. Architecture and regression guards

删除仅为 query-JPA 模块服务的架构面：

- `ArchitectureRules` 中 `QUERY_JPA_ALLOWED_PACKAGES` 与 `queryJpaOnlyAllowedDeps()`；
- `AdapterModulesBoundaryTest#queryJpaOnlyAllowedDeps()`；
- `PROJECTION_JPA_ALLOWED_PACKAGES` 中的 `com.orion.query.jpa..` 及相应描述/规则消息。

`com.querydsl..` 在 API/core 禁带规则中继续保留，作为防止 QueryDSL 回流的预防性边界；它不是对已删除模块的活跃依赖，不应被模块退役扫描误报。

新增独立的 `QueryJpaModuleRetirementGuardTest`。该 guard 只扫描活跃源码、资源和 POM，且不扫描文档历史；它验证：模块目录、root module、BOM artifact/QueryDSL 管理项、starter/projection/integration POM 边以及活跃 `com.orion.query.jpa` FQN 均不存在，并正向验证 projection-JPA 已直接声明 `spring-boot-starter-data-jpa`。

SR-4a 的 `JpaShimAndContractRetirementGuardTest` 保留其 Outbox/ReceivedEvent 退役断言，但删除“query-JPA 模块仍存在”的正向检查，并把原先读取 query-JPA POM 的断言收窄为仍有意义的 `orion-jpa → orion-query-jpa` 旧边已消失。模块退役责任由新的 SR-4c guard 承担。

### 3. Documentation and decision history

ADR-0007、2.x 执行计划与 migration 的**当前裁决**改为：`QuerydslWrapper` 和整个 `orion-query-jpa` artifact 在 SR-4c 删除，且 projection-JPA 改用直接 Spring Data JPA 依赖。历史 P1-5/SR-3b/SR-4a 记录保留原始实施证据；只追加带日期的“被 SR-4c 裁决取代”注记，避免把过去真实的验收结果误写成当前事实。

SR-4c 新增独立 acceptance record 与索引行。SR-4b 的最终 migration-guide 收口、测试基线重定和 5x 零 flaky 门禁仍不属于本任务。

### 4. Compatibility and data behavior

删除 `com.orion:orion-query-jpa` artifact 以及 `com.orion.query.jpa.QuerydslWrapper` 是有意的源码/二进制破坏；风险由用户确认的内外部零消费者覆盖。`orion-projection-jpa`、Outbox、received-event、数据库列、Flyway、`event_kind` / `event_type` / `schema_version` 数据行为均不改变。

## Alternatives considered

1. **完整 retire artifact（采用）**：删除所有空依赖，并把 projection-JPA 的 JPA/Spring Boot 需要显式化。边界最清晰，构建图不留幽灵模块。
2. **折入或重写 SR-4a 验收（拒绝）**：会否定 SR-4a 完成当日“模块保留”的真实证据，无法区分后续用户裁决。
3. **只删目录（拒绝）**：root reactor、BOM 和三个消费者 POM 会失效，projection-JPA 还会丢失必要的生产编译类路径。

## Validation strategy

1. 先提交新的 module-retirement guard，并运行它得到预期 RED；失败必须来自仍存在的模块/依赖边，而非 Maven reactor 或 Docker 环境。
2. 删除模块与配置边后，运行同一 guard GREEN，同时运行更新后的 SR-4a guard、Adapter boundary、projection-JPA store/auto-configuration 与 starter-JPA 回归。
3. 用精确 POM/FQN 扫描确认不存在活跃 query-JPA artifact/FQN/QueryDSL 坐标；允许历史文档和 API/core 的 QueryDSL 禁带规则继续出现。
4. 最后运行一次 `-Dskip.testcontainers=false clean install`。该单次全量结果不重定 SR-4b 测试基线，也不替代 5x 门禁。

## Non-goals

- 不删除 `orion-projection-jpa`，也不将其 Query/JPA 能力重定向到其他抽象。
- 不新增新的查询抽象、QueryDSL 替代品或迁移 shim。
- 不修改数据库 schema、Flyway、Outbox 或 received-event 持久化语义。
- 不提前完成 SR-4b 的 migration 终态、测试基线或 flaky gate。
