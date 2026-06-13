# P2-4 OutboxEvent event_type/schema_version 一等字段 + EventTypeRegistry + Flyway 引入

> 分支：`refactor/p2-4-event-type-registry-flyway` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-p2.md`](../09-execution-plan-p2.md) §P2-4
> 抽象规约：[`../03-abstractions.md`](../03-abstractions.md) §3 / §5 · 数据层：[`../04-data-layer.md`](../04-data-layer.md) §1 / §4
> 前置裁决：[`../adr/0001-event-bus-topology.md`](../adr/0001-event-bus-topology.md)（Flyway 终裁）
> 问题来源：[`./README.md`](./README.md) §跨任务通用遗留 #2（Flyway 依赖）

## 任务摘要

事件元数据一等化的**最小闭环** + **正式引入 Flyway**：为 `outbox_event` / `event_record` 增加业务事件类型 `event_type` 与 `schema_version` 字段，配合 `orion-event-core` 的 `EventTypeRegistry`（纯 Java，零 Spring）以 `(eventType, version)` 替代 className 做反序列化路由（含 allowed-packages 白名单）；`event_class → event_type` 双写、读优先回退。Flyway 以「既有库升级」口径引入（runtime 依赖由 starter-jpa 拉入，baseline 默认值由 `EnvironmentPostProcessor` 注入），坐实跨任务遗留 #2。

升级链（`EventUpgrader.findUpgrader`）、真实 codec 接入、`stream_id`/`sequence_no`、`received_event` 幂等分别留给 P2-5 / P2-8 / P2-6 / P2-7。

## 实现摘要

主 commit：`c9c449e feat(event): P2-4 event_type/schema_version 一等字段 + EventTypeRegistry + Flyway 引入`

### 1. EventTypeRegistry（`orion-event-core`，纯 Java / 零 Spring）

| 文件 | 变更 |
| --- | --- |
| `event/core/registry/EventTypeRegistry.java` | 新增端口：`register(type,version,class)` / `resolve(type,version)` / `findUpgrader(...)`（对齐 03 §5） |
| `event/core/registry/DefaultEventTypeRegistry.java` | 纯 Java 实现：`eventType→(version→Class)` 映射；`resolve` 命中注册项否则按 FQCN 回退 `Class.forName`，受 `allowed-packages` 白名单约束（空配置放行兼容历史）；`findUpgrader` 返回 `Optional.empty()`（P2-5） |
| `event/core/registry/EventUpgrader.java` | 占位接口（JSON 中间态升级），完整契约 P2-5 细化 |
| `event/core/registry/RegisteredEvent.java` | `@RegisteredEvent(type, version)` 注解，供扫描注册 |

### 2. 元数据落库 + 双写/读（v6 裁决 #11：列名让位）

| 文件 | 变更 |
| --- | --- |
| `core/outbox/OutboxEventEntity.java`（+ `outbox-core` port 镜像） | `getEventType()`(枚举) → `getEventKind()`；旧名留 `@Deprecated default` 委托 shim；新增 `getEventTypeName()`（业务类型）+ `getSchemaVersion()` |
| `outbox-jpa/entity/OutboxEvent.java` | 字段 `eventType`(枚举)→`eventKind`（列 `event_kind`）；新增 `eventTypeName`（列 `event_type`）+ `schemaVersion`（列 `schema_version`，`@ColumnDefault("1")`）；构造器双写 `eventTypeName=FQCN` / `schemaVersion=1` |
| `outbox-jpa/service/JpaOutboxEventMapper.java` | 读优先 `event_type` 经 `EventTypeRegistry` 解析（含白名单）、回退 `event_class`；按 `getEventKind()` 分派 DOMAIN/INTEGRATION；构造注入可选 registry（`ObjectProvider`，缺席纯回退） |
| `jpa/entity/DomainEventRecord.java` | 加 `event_type`/`schema_version` + 双写（读路径接入 codec 留 P2-8） |
| `outbox-jpa/config/OutboxJpaAutoConfig.java` | `jpaOutboxEventMapper` 经 `ObjectProvider<EventTypeRegistry>` 注入 registry |

### 3. Spring 装配（`orion-spring-boot-starter-core`）

| 文件 | 变更 |
| --- | --- |
| `starter/autoconfigure/EventTypeRegistryConfig.java` | `@Bean EventTypeRegistry`（从 `OrionEventProperties` 构造）+ `RegisteredEventRegistrar` |
| `starter/autoconfigure/RegisteredEventRegistrar.java` | 扫描 `scan-packages` 下 `@RegisteredEvent` 类调用 `register`（仿 `TopicRegistry`；置于 `autoconfigure` 包对齐边界 allow-list） |
| `starter/properties/OrionEventProperties.java` | `@ConfigurationProperties("orion.event")`：`allowed-packages` + `scan-packages` |
| `starter/autoconfigure/OrionAutoConfig.java` | `@ImportAutoConfiguration` 追加 `EventTypeRegistryConfig` |

### 4. Flyway 引入（Option 1：既有库升级）

| 文件 | 变更 |
| --- | --- |
| `orion-bom/pom.xml` | 管理 `flyway-core` + `flyway-mysql` = `10.10.0`（对齐 Spring Boot 3.3.6） |
| `orion-spring-boot-starter-jpa/pom.xml` | runtime 拉入 flyway-core/flyway-mysql + enforcer allow-list 补全两项 |
| `…/V2_0_0_050__outbox_event_type.sql`（outbox-jpa） | `RENAME COLUMN event_type→event_kind` → 加 `event_type VARCHAR(128) NULL` / `schema_version INT NOT NULL DEFAULT 1` |
| `…/V2_0_0_051__event_record_event_type.sql`（orion-jpa） | event_record 加两列（无同名冲突） |
| `starter/jpa/OrionFlywayDefaultsEnvironmentPostProcessor.java` + `META-INF/spring.factories` | 最低优先级注入 `baseline-on-migrate=true` / `baseline-version=2.0.0.040`（业务可覆盖） |
| `orion-example/.../application.yaml` + `schema.sql` | 示例用 schema.sql + ddl-auto=validate：显式关闭 Flyway，schema.sql 补齐 `event_kind`/`event_type`/`schema_version` |

## 验收清单（来自 09-execution-plan-p2.md §P2-4）

| 验收项 | 状态 | 验证测试 |
| --- | --- | --- |
| ① 新事件 `event_type`/`schema_version` 正确落库 | ✅ | `JpaOutboxEventMapperTest#constructorDualWritesEventTypeNameAndSchemaVersion` |
| ② 历史 `event_class` 数据按回退路径反序列化 | ✅ | `JpaOutboxEventMapperTest#mapperFallsBackToEventClassWhenEventTypeNameNull`、`OutboxStartupAutoConfigIT`（残留行经回退恢复重投） |
| ③ `resolve(type,version)` 命中正确类 | ✅ | `EventTypeRegistryTest#registerThenResolveHitsExactTypeAndVersion`、`JpaOutboxEventMapperTest#mapperPrefersRegistryResolutionWhenEventTypeNamePresent` |
| ④ 非白名单包加载被拒 | ✅ | `EventTypeRegistryTest#resolveByClassNameRejectsNonWhitelistedPackage`、`JpaOutboxEventMapperTest#mapperRejectsNonWhitelistedClassOnRegistryPath`、`EventTypeRegistryConfigTest#boundAllowedPackagesRejectNonWhitelistedFqcn` |
| ⑤ ScriptUtils 真容器迁移验证（含 `event_kind` 改名路径） | ✅ | `EventTypeMetadataMigrationIT`（outbox 改名 + 双表加列） |
| ⑥ Flyway 引入后既有库自动迁移通过 | ✅（口径调整，见偏差） | `FlywayBaselineIT`（真 MySQL + Flyway API） |
| ⑦ 既有无-history 库 baseline 到 040 只跑 050+；有 history 正常迁移 | ✅ | `FlywayBaselineIT#existingDbWithoutHistoryBaselinesAt040AndAppliesOnly050Plus` / `#dbWithHistorySecondMigrateIsNoop` |
| ⑦' 空库执行 010~051 全量 | ⚠️ 推迟（设计偏差） | 见下「设计偏差记录」——增量脚本依赖基础表，需 baseline CREATE 脚本，超 1-3 天粒度 |
| ⑧ ArchUnit 验证 `orion-event-core` 不依赖 Spring | ✅ | `CoreModulesBoundaryTest`（event-core 仅 api+slf4j+lombok） |
| ⑨ `getEventType()` shim 行为等价（= `getEventKind()`）且 `@Deprecated` | ✅ | 接口 `default` 方法委托 `getEventKind()`；全量编译 + 既有调用点（含 `JpaOutboxEventMapper`）回归通过 |

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `EventTypeRegistryTest`（integration-test） | 纯逻辑单测 | 8 | ✅ |
| `JpaOutboxEventMapperTest`（outbox-jpa） | 单测 | 5 | ✅ |
| `EventTypeRegistryConfigTest`（starter-core） | ApplicationContextRunner | 3 | ✅ |
| `OrionFlywayDefaultsEnvironmentPostProcessorTest`（starter-jpa） | 单测 | 2 | ✅ |
| `EventTypeMetadataMigrationIT` | Testcontainers MySQL + ScriptUtils | 2 | ✅ |
| `FlywayBaselineIT` | Testcontainers MySQL + Flyway API | 2 | ✅ |
| `mvn -pl orion-outbox-jpa test` | 单测（含 mapper/状态机/恢复） | 31 | ✅ |
| `mvn -pl orion-jpa test` | 单测 | 16 | ✅ |
| `mvn -pl orion-spring-boot-starter-core test` | Spring slice | 12 | ✅ |
| `mvn -pl orion-spring-boot-starter-jpa test` | Spring slice | 4 | ✅ |
| `mvn -pl orion-integration-test test`（全量回归 + 边界 + 新 IT） | ArchUnit + Testcontainers IT | 94 | ✅ |
| `mvn -DskipTests install` | 全量 reactor 编译 + enforcer | reactor | ✅ |

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| `orion-outbox-core（OutboxRecord 接口）` | 元数据落在**现有端口** `OutboxEventEntity` + `OutboxEvent` 实体 | `OutboxRecord`/`OutboxEventStore` SPI 在代码中**从未实现**（仅 03 §3 目标态），属持久化端口重构（推迟 P2+）；硬造新 SPI 并改写写入链超 1-3 天粒度 |
| `OutboxRecord.eventType()`（业务类型 getter） | 端口用 `getEventTypeName()` | `getEventType()` 已被 DOMAIN/INTEGRATION 枚举占用（改名 `getEventKind()` 后留 `@Deprecated` shim 返回枚举），同名 + 不同返回类型不可共存 |
| 写入端填充业务 `event_type` | 双写默认 `event_type = event_class`（FQCN）、`schema_version = 1` | `api.event.Event` 契约暂未声明 `eventType`/`schemaVersion`（P1-4 为兼容 ~31 子类推迟）；逻辑类型名落库待事件契约声明（2.1+），registry 仍可在读端按逻辑名解析已注册类型 |
| ⑥⑦「空库执行 010~051 全量」 | 仅交付**既有库升级**路径；空库纯 Flyway 全量推迟 | 现有 010~040 为**增量 ALTER**，预设基础表已由 ddl-auto/schema.sql 建；空库纯 Flyway 需补全 4 张表 baseline CREATE 脚本并把全应用 ddl-auto 切 validate/none，是独立较大任务（经用户确认采 Option 1） |
| event_record 读路径经 registry/codec | 仅落库 + 双写，读仍 `Class.forName(event_class)` | `GenericDomainEventData.fromRecord` 为静态、无 DI；其 codec 注入由 P2-8 统一接管（计划已列 orion-jpa 为 P2-8 影响文件） |

## 已知遗留

1. **空库「纯 Flyway 全量」未交付** — Option 1 范围外。**触发清理**：未来若需 Flyway 独占 schema（greenfield），需补 baseline CREATE 脚本 + 全应用 `ddl-auto=validate/none`，单独立项。
2. **`event_record` 反序列化读路径未经 registry/白名单** — 仅 outbox 发布路径接入。**触发清理**：[P2-8](../09-execution-plan-p2.md) codec 抽象接管 `GenericDomainEventData`。
3. **业务 `event_type` 落库仍为 FQCN（非逻辑名）** — 事件契约未声明自身类型。**触发清理**：事件契约声明 `eventType`/`schemaVersion`（2.1+）后写入端改填逻辑名。
4. **`EventUpgrader` 仅占位** — `findUpgrader` 恒空。**触发清理**：[P2-5](../09-execution-plan-p2.md) 升级链。

## Refs

- 主 commit：`c9c449e feat(event): P2-4 event_type/schema_version 一等字段 + EventTypeRegistry + Flyway 引入`
- 计划：[`../09-execution-plan-p2.md`](../09-execution-plan-p2.md) §P2-4 · 抽象：[`../03-abstractions.md`](../03-abstractions.md) §3/§5 · 数据层：[`../04-data-layer.md`](../04-data-layer.md) §1
- 下游：P2-5（升级链）· P2-6（stream 元数据）· P2-7（消费幂等）· P2-8（codec + event_record 读路径）
