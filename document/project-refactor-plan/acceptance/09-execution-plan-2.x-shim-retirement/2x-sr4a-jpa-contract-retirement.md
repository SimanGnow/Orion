# 2.x-SR-4a · 退役 JPA 转发壳与已裁决旧契约

> 分支：`refactor/2x-sr4a-jpa-shim-retirement` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-2.x-shim-retirement.md`](../../09-execution-plan-2.x-shim-retirement.md) §SR-4a
> 实施计划：[`../../../docs/superpowers/plans/2026-07-28-sr-4a-jpa-contract-retirement.md`](../../../../docs/superpowers/plans/2026-07-28-sr-4a-jpa-contract-retirement.md)
> ADR：[`../adr/0007-shim-retirement.md`](../../adr/0007-shim-retirement.md)（2026-07-28 扩展裁决）
> 类型：refactor（**破坏性**——4 个旧 JPA/query-JPA API、旧 `ReceivedEvent` 构造和 `getEventType()` 契约已移除）

## 任务摘要

用户确认没有外部 `OutboxEventEntity` 实现，也没有内外部消费者使用 `com.orion.jpa.extension.{ReadDb,QueryDslHelper}` 或 `com.orion.query.jpa.{ReadDb,QueryDslHelper}`。ADR-0007 因而将原先延后至 3.0 的兼容保留改为 2.2 的 SR-4a 破坏性删除：移除 JPA 转发壳、无消费者 query-JPA API、旧 received-event 构造及 `getEventType()`。

## 实现摘要

实现 commits：

- `996b60f test(2x-SR-4a): add jpa retirement guard`（2026-07-28）
- `de2f5c8 docs(2x-SR-4a): amend jpa retirement decision`（2026-07-28）
- `c9f9bde refactor(2x-SR-4a): retire jpa shims and contracts`（2026-07-28）

### 精确删除集

以下八个仅服务于退役 API 的源文件、测试或测试资源已删除：

- `orion-jpa/src/main/java/com/orion/jpa/extension/ReadDb.java`
- `orion-jpa/src/main/java/com/orion/jpa/extension/QueryDslHelper.java`
- `orion-query-jpa/src/main/java/com/orion/query/jpa/ReadDb.java`
- `orion-query-jpa/src/main/java/com/orion/query/jpa/QueryDslHelper.java`
- `orion-query-jpa/src/test/java/com/orion/query/jpa/ReadDbJpaTest.java`
- `orion-query-jpa/src/test/java/com/orion/query/jpa/Sample.java`
- `orion-query-jpa/src/test/resources/META-INF/persistence.xml`
- `orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/entity/OutboxEventEntityCompatTest.java`

### 契约与依赖边收口

- `orion-core` 与 `orion-outbox-core` 的 `OutboxEventEntity` 现在只声明抽象的 `EventType getEventKind()`；两处 `getEventType()` 声明均已删除。
- JPA `OutboxEvent` 删除兼容性 `getEventType()` 覆盖，生产与 fixture 调用统一使用 `getEventKind()`。
- `ReceivedEvent(IntegrationEventData)` 已删除；`JpaReceivedEventRepository` 保留并使用 consumer-aware 的 `ReceivedEvent(IntegrationEventData, String)` 写入路径。
- `orion-jpa` 移除了仅为旧转发壳存在的直接 `orion-query-jpa` 依赖；`orion-query-jpa` 移除了仅服务 `ReadDbJpaTest` 的 H2 test 依赖及 Enforcer include。

### 明确保留

SR-4a 没有删除或改变 `ReceivedEventRepository`、其两个单参数 default method、`QuerydslWrapper`、`QuerydslWrapperTest`、根 POM 的 `orion-query-jpa` 模块入口，或 `orion-jpa` 的 H2 依赖。数据库列、Flyway 迁移以及 `event_kind` / `event_type` / `schema_version` 数据行为也未改动。

## 验收清单

| 验收项 | 状态 | 证据 |
| --- | --- | --- |
| 八文件 manifest 逐项销账 | ✅ | `JpaShimAndContractRetirementGuardTest#manifestFilesAreGone` GREEN |
| 四个旧 FQN 不再出现在活跃 Java、资源或 POM | ✅ | guard 的 active-FQN 检查和四次独立活跃路由扫描均零命中 |
| 旧构造与双接口旧契约均不存在 | ✅ | 反射检查确认单参数构造和两处 `getEventType()` 均不存在；consumer-aware 构造仍存在 |
| 旧 Maven 边已清除 | ✅ | guard 检查 `orion-jpa → orion-query-jpa`、query-JPA H2 与 Enforcer include 均不存在 |
| 已批准保留面仍在 | ✅ | guard 第七项确认根模块、`QuerydslWrapper` 与其回归测试仍存在 |
| 持久化语义未回归 | ✅ | mapper、fixture、received-event consumer-idempotency 与真实 MySQL Testcontainers 回归 GREEN |
| 全 reactor 可构建 | ✅ | 一次 `-Dskip.testcontainers=false clean install` exit=0 |

## 测试结果

### RED → GREEN

先提交退役守卫，再删除生产代码。初始运行共有 7 个检查：6 个针对待删除/待改变条件的检查按预期 RED，显式保留 `QuerydslWrapper` 与 query-JPA 模块的正向检查已 GREEN。删除后，同一 7 个检查全部 GREEN。

```bash
# 初始预期 RED；删除后同命令 GREEN
mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=JpaShimAndContractRetirementGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

### Focused regression GREEN

下列回归均 exit=0：

- `orion-query-jpa`：`QuerydslWrapperTest`，确认保留的活跃 helper 仍可用。
- `orion-outbox-jpa`：`JpaOutboxEventMapperTest`，确认 DOMAIN / INTEGRATION event kind 映射语义。
- `orion-test-support-jpa`：`OutboxRowFixturesTest`，确认 fixture 使用 canonical accessor。
- `orion-integration-test`：`JpaShimAndContractRetirementGuardTest,AdapterModulesBoundaryTest`，确认退役状态与模块边界。

四个旧类型的活跃路由扫描均为零命中：

```text
com.orion.jpa.extension.ReadDb
com.orion.jpa.extension.QueryDslHelper
com.orion.query.jpa.ReadDb
com.orion.query.jpa.QueryDslHelper
```

真实持久化目标也 GREEN（`-Dskip.testcontainers=false`）：`OrionJpaAutoConfigTest`、`ReceivedEventIdempotencyIT`、`ReceivedEventConsumerIdempotencyMigrationIT`、`JpaShimAndContractRetirementGuardTest` 与 `AdapterModulesBoundaryTest` 在 `orion-jpa,orion-integration-test -am` 下 exit=0，覆盖了 MySQL-backed received-event consumer-idempotency 写入链路。

最终只执行并记录了一次真实容器全 reactor：

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -Dskip.testcontainers=false clean install
# 结果：exit=0
```

## TDD 证据

| 验收面 | RED | GREEN |
| --- | --- | --- |
| 八文件、旧 FQN、构造、契约、`getEventType()` 源码和 Maven 边 | 初始守卫的六个退役检查准确暴露 pre-retirement manifest、方法、构造与依赖 | 原子删除后同一六项均通过；四个活跃路由扫描也无残留 |
| 已批准保留面 | 正向保留检查不属于 RED 目标，初次即通过 | 删除后继续确认根模块和 `QuerydslWrapper` / 测试仍存在 |
| received-event 持久化链路 | 旧单参数构造仍存在，不能满足反射契约 | 新构造形状、repository consumer-aware 调用和 MySQL consumer-idempotency 回归全部通过 |

## 未在本任务完成

SR-4b 仍负责最终 migration-guide 收口、测试基线重定，以及 5 次零 flaky 门禁。本记录只陈述本次的一次全量、真实 Testcontainers reactor GREEN，不把它写成新测试基线或 5x 结论。

## Refs

- ADR：ADR-0007 2026-07-28 扩展裁决
- 上游：SR-3b（历史验收中的后续裁决项已由本次取代）
- 下游：SR-4b（migration、基线与 5x 门禁）

## 2026-07-29 SR-4c 取代说明

本记录中 `QuerydslWrapper`、`QuerydslWrapperTest` 与根 POM query-JPA 模块入口「明确保留」的陈述，准确反映 2026-07-28 SR-4a 的验收时点；原始 7 项 guard、commits 和测试结果不作改写。2026-07-29 用户批准且实际完成的 SR-4c 已取代该保留面：整个 `orion-query-jpa` artifact 与 `QuerydslWrapper` 已删除，SR-4a guard 现只持续证明其 JPA/Outbox/received-event 契约。详见 [SR-4c 验收记录](./2x-sr4c-query-jpa-module-retirement.md)。
