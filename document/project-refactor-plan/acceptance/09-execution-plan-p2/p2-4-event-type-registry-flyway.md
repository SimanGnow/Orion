# P2-4 OutboxEvent event_type/schema_version 一等字段 + EventTypeRegistry + Flyway 引入

> 分支：`refactor/p2-4-event-type-registry-flyway` · 状态：✅ 已验收（review 已 followup ×2；P2 遗留收口）
> 计划章节：[`../09-execution-plan-p2.md`](../../09-execution-plan-p2.md) §P2-4
> 抽象规约：[`../03-abstractions.md`](../../03-abstractions.md) §3 / §5 · 数据层：[`../04-data-layer.md`](../../04-data-layer.md) §1 / §4
> 前置裁决：[`../adr/0001-event-bus-topology.md`](../../adr/0001-event-bus-topology.md)（Flyway 终裁）
> 问题来源：[`./README.md`](../README.md) §跨任务通用遗留 #2（Flyway 依赖）

## 任务摘要

事件元数据一等化的**最小闭环** + **正式引入 Flyway**：为 `outbox_event` / `event_record` 增加业务事件类型 `event_type` 与 `schema_version` 字段，配合 `orion-event-core` 的 `EventTypeRegistry`（纯 Java，零 Spring）以 `(eventType, version)` 替代 className 做反序列化路由（含 allowed-packages 白名单）；`event_class → event_type` 双写、读优先回退。Flyway 以「既有库升级」口径引入：runtime 依赖由 starter-jpa 拉入，但默认注入 `spring.flyway.enabled=false`，业务显式 opt-in 后 baseline 默认值由 `EnvironmentPostProcessor` 注入并生效，坐实跨任务遗留 #2。

升级链（`EventUpgrader.findUpgrader`）、真实 codec 接入、`stream_id`/`sequence_no`、`received_event` 幂等分别留给 P2-5 / P2-8 / P2-6 / P2-7。

## 实现摘要

主 commit：`c9c449e feat(event): P2-4 event_type/schema_version 一等字段 + EventTypeRegistry + Flyway 引入`
review followup commit：`8af5bc4 fix(event): P2-4 review followup — Flyway opt-in / OutboxEventEntity default 方法兼容 / 白名单精确前缀 / event_type 加宽 255`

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
| `core/outbox/OutboxEventEntity.java`（+ `outbox-core` port 镜像） | 保留 `getEventType()` 作为 `@Deprecated` 抽象兼容主入口；新增 `getEventKind()`（默认委托旧入口）+ `getEventTypeName()`（默认回退 `getEventClass()`）+ `getSchemaVersion()`（默认 1） |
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
| `…/V2_0_0_050__outbox_event_type.sql`（outbox-jpa） | `RENAME COLUMN event_type→event_kind` → 加 `event_type VARCHAR(255) NULL` / `schema_version INT NOT NULL DEFAULT 1` |
| `…/V2_0_0_051__event_record_event_type.sql`（orion-jpa） | event_record 加 `event_type VARCHAR(255) NULL` / `schema_version INT NOT NULL DEFAULT 1`（无同名冲突） |
| `starter/jpa/OrionFlywayDefaultsEnvironmentPostProcessor.java` + `META-INF/spring.factories` | 最低优先级注入 `spring.flyway.enabled=false`，以及 opt-in 后使用的 `baseline-on-migrate=true` / `baseline-version=2.0.0.040`（业务可覆盖） |
| `orion-example/.../application.yaml` + `schema.sql` | 示例用 schema.sql + ddl-auto=validate：显式关闭 Flyway，schema.sql 补齐 `event_kind`/`event_type`/`schema_version` |

## 验收清单（来自 09-execution-plan-p2.md §P2-4）

| 验收项 | 状态 | 验证测试 |
| --- | --- | --- |
| ① 新事件 `event_type`/`schema_version` 正确落库 | ✅ | `JpaOutboxEventMapperTest#constructorDualWritesEventTypeNameAndSchemaVersion` |
| ② 历史 `event_class` 数据按回退路径反序列化 | ✅ | `JpaOutboxEventMapperTest#mapperFallsBackToEventClassWhenEventTypeNameNull`、`OutboxStartupAutoConfigIT`（残留行经回退恢复重投） |
| ③ `resolve(type,version)` 命中正确类 | ✅ | `EventTypeRegistryTest#registerThenResolveHitsExactTypeAndVersion`、`JpaOutboxEventMapperTest#mapperPrefersRegistryResolutionWhenEventTypeNamePresent` |
| ④ 非白名单包加载被拒 | ✅ | `EventTypeRegistryTest#resolveByClassNameRejectsNonWhitelistedPackage` / `#resolveByClassNameRejectsSiblingPrefixPackage`、`JpaOutboxEventMapperTest#mapperRejectsNonWhitelistedClassOnRegistryPath`、`EventTypeRegistryConfigTest#boundAllowedPackagesRejectNonWhitelistedFqcn` |
| ⑤ ScriptUtils 真容器迁移验证（含 `event_kind` 改名路径） | ✅ | `EventTypeMetadataMigrationIT`（outbox 改名 + 双表加列） |
| ⑥ Flyway runtime 引入后默认 opt-in，显式开启后既有库迁移通过 | ✅（口径调整，见偏差） | `OrionFlywayDefaultsEnvironmentPostProcessorTest` + `FlywayBaselineIT`（真 MySQL + Flyway API） |
| ⑦ 既有无-history 库 baseline 到 040 只跑 050+；有 history 正常迁移 | ✅ | `FlywayBaselineIT#existingDbWithoutHistoryBaselinesAt040AndAppliesOnly050Plus` / `#dbWithHistorySecondMigrateIsNoop` |
| ⑦' 空库纯 Flyway 执行 010~051 全量 | ⚠️ 推迟（设计偏差） | 见下「设计偏差记录」——增量脚本依赖基础表，需 baseline CREATE 脚本，超 1-3 天粒度 |
| ⑧ ArchUnit 验证 `orion-event-core` 不依赖 Spring | ✅ | `CoreModulesBoundaryTest`（event-core 仅 api+slf4j+lombok） |
| ⑨ `getEventType()` 保持 `@Deprecated` 抽象兼容主入口，新增 default 方法行为等价 | ✅ | `OutboxEventEntityCompatTest` + 全量编译 + 既有调用点（含 `JpaOutboxEventMapper`）回归通过 |

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `EventTypeRegistryTest`（integration-test） | 纯逻辑单测 | 9 | ✅ |
| `JpaOutboxEventMapperTest`（outbox-jpa） | 单测 | 5 | ✅ |
| `EventTypeRegistryConfigTest`（starter-core） | ApplicationContextRunner | 3 | ✅ |
| `OrionFlywayDefaultsEnvironmentPostProcessorTest`（starter-jpa） | 单测 | 2 | ✅ |
| `EventTypeMetadataMigrationIT` | Testcontainers MySQL + ScriptUtils | 2 | ✅ |
| `FlywayBaselineIT` | Testcontainers MySQL + Flyway API | 2 | ✅ |
| `mvn -pl orion-outbox-jpa test` | 单测（含 mapper/状态机/恢复） | 31 | ✅ |
| `mvn -pl orion-jpa test` | 单测 | 16 | ✅ |
| `mvn -pl orion-spring-boot-starter-core test` | Spring slice | 12 | ✅ |
| `mvn -pl orion-spring-boot-starter-jpa test` | Spring slice | 4 | ✅ |
| `mvn -pl orion-integration-test test`（全量回归 + 边界 + 新 IT） | ArchUnit + Testcontainers IT | 95 | ✅ |
| `mvn -DskipTests install` | 全量 reactor 编译 + enforcer | reactor | ✅ |

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| `orion-outbox-core（OutboxRecord 接口）` | 元数据落在**现有端口** `OutboxEventEntity` + `OutboxEvent` 实体 | `OutboxRecord`/`OutboxEventStore` SPI 在代码中**从未实现**（仅 03 §3 目标态），属持久化端口重构（推迟 P2+）；硬造新 SPI 并改写写入链超 1-3 天粒度 |
| `OutboxRecord.eventType()`（业务类型 getter） | 端口用 `getEventTypeName()` | `getEventType()` 已被 DOMAIN/INTEGRATION 枚举占用；本轮保留它作为 `@Deprecated` 抽象兼容主入口，`getEventKind()` 为 default alias，同名 + 不同返回类型不可共存 |
| 写入端填充业务 `event_type` | 首轮双写默认 `event_type = event_class`（FQCN）、`schema_version = 1`；P2 遗留收口 followup 后，新写入若 payload class 标注 `@RegisteredEvent`，则直接落 `type/version`，未标注仍回退 FQCN/1 | 2.0 不改 `api.event.Event` 契约，改为复用 P2-4 已落地的 `@RegisteredEvent` 注解，做到 opt-in 逻辑名写入且兼容未注解事件 |
| ⑥⑦「空库执行 010~051 全量」 | 仅交付**既有库升级**路径；Flyway 默认 `spring.flyway.enabled=false`，业务显式 opt-in 后启用；空库纯 Flyway 全量推迟 | 现有 010~040 为**增量 ALTER**，预设基础表已由 ddl-auto/schema.sql 建；空库纯 Flyway 需补全 4 张表 baseline CREATE 脚本并把全应用 ddl-auto 切 validate/none，是独立较大任务（经用户确认采 Option 1） |
| event_record 读路径经 registry/codec | P2-10 已接入 `EventTypeRegistry.resolveForRead`；未注册 FQCN 事件仍回退旧路径 | 静态 `GenericDomainEventData.fromRecord` 不做 bean codec 注入，但持久化读路径已通过 registry + `GsonKit` 完成 upgrade-on-read |

## 已知遗留

1. **空库「纯 Flyway 全量」未交付** — Option 1 范围外。**触发清理**：未来若需 Flyway 独占 schema（greenfield），需补 baseline CREATE 脚本 + 全应用 `ddl-auto=validate/none`，单独立项。
2. ✅ **`event_record` 反序列化读路径未经 registry/白名单** — 已由 [P2-10](./p2-10-upgrade-on-read.md) 收口：`JpaDomainEventStore` 注入 `EventTypeRegistry`，`GenericDomainEventData.fromRecord(record, registry)` 经 `resolveForRead` 升级/路由；未注册 FQCN 事件保持兼容回退。
3. ✅ **业务 `event_type` 落库仍为 FQCN（非逻辑名）** — 已由 P2 遗留收口 followup `f13caf8` 收口：`OutboxEvent(EventData<?>)` / `DomainEventRecord(DomainEventData<?>)` 写入时读取 payload class 的 `@RegisteredEvent`，有注解则落 `type/version`，未注解仍回退 FQCN/1。
4. ✅ **`EventUpgrader` 仅占位** — 已由 [P2-5](./p2-5-event-upgrader-chain.md) 收口：`EventUpgraderFactory` + `EventTypeRegistry.findUpgrader` 已落地，并在 review followup 中改为缺环 fail-fast。

## Refs

- 主 commit：`c9c449e feat(event): P2-4 event_type/schema_version 一等字段 + EventTypeRegistry + Flyway 引入`
- review followup commit：`8af5bc4 fix(event): P2-4 review followup — Flyway opt-in / OutboxEventEntity default 方法兼容 / 白名单精确前缀 / event_type 加宽 255`
- P2 遗留收口 followup commit：`f13caf8 fix(event): P2 followup — 持久化写入 RegisteredEvent 元数据`
- 计划：[`../09-execution-plan-p2.md`](../../09-execution-plan-p2.md) §P2-4 · 抽象：[`../03-abstractions.md`](../../03-abstractions.md) §3/§5 · 数据层：[`../04-data-layer.md`](../../04-data-layer.md) §1
- 下游：P2-5（升级链）· P2-6（stream 元数据）· P2-7（消费幂等）· P2-8（codec + event_record 读路径）

## P1 / P2 review followup 修复对照

> followup commit：`8af5bc4 fix(event): P2-4 review followup — Flyway opt-in / OutboxEventEntity default 方法兼容 / 白名单精确前缀 / event_type 加宽 255`
> 全量 IT 95/95 绿；`PackageCycleTest` 因 `OutboxEvent.getEventType()` 新方法返回类型边按 sanctioned 流程 refreeze（同一 core↔outbox 兼容壳循环 +1 边，无新循环）。

### P2 遗留收口：持久化写入 `@RegisteredEvent` 元数据
**反馈**：P2-4/P2-10 已具备 `event_type`/`schema_version` 读路径和升级链，但 JPA 写入端仍默认把业务类型写成 FQCN、版本写 1；这会让新写入的已注册业务事件继续走 FQCN 兼容路径，削弱逻辑事件类型的一等化价值。
**根因**：首轮为避免修改 `Event` 契约，写入端只做 FQCN 双写；后续 P2-4 已落地 `@RegisteredEvent`，但 `OutboxEvent` / `DomainEventRecord` 构造器没有复用该元数据。
**修复**：followup commit `f13caf8` 让 `OutboxEvent(EventData<?>)` 与 `DomainEventRecord(DomainEventData<?>)` 写入时读取 payload class 的 `@RegisteredEvent`：有注解则落 `type/version`，未注解仍回退 FQCN/1。`JpaOutboxEventMapperTest` 验证构造期元数据写入；`UpgradeOnReadIT` / `EventStoreUpgradeOnReadIT` 用逻辑事件类型坐实 outbox 补偿读和 event_record 读路径 upgrade-on-read。

### P1 starter-jpa 默认启用 Flyway 破坏空库首次启动
**反馈**：flyway-core 放 runtime 后 Spring Boot 默认触发 Flyway；现有脚本是增量 ALTER（`V2_0_0_010` 假设 `outbox_event` 已存在），`baseline-on-migrate` 只覆盖非空既有库、不覆盖空库。业务仅引 starter-jpa + 空 MySQL 会在 Hibernate/业务建表前先跑 Flyway 并失败——验收文档把空库全量降级为偏差，代码却把 Flyway 变默认路径，自相矛盾。
**根因**：P2-4 把「引入 Flyway 依赖」等同于「默认启用」；baseline 默认值只救既有库，救不了空库。
**修复**：`OrionFlywayDefaultsEnvironmentPostProcessor` 增设最低优先级默认 `spring.flyway.enabled=false`，改为**显式 opt-in**——依赖保留（业务 `spring.flyway.enabled=true` 即用，既有库 baseline 默认值随之生效），但不再默认自动迁移，空库零破坏。`OrionFlywayDefaultsEnvironmentPostProcessorTest` 增 opt-in 覆盖用例。

### P1 OutboxEventEntity 新增抽象方法打断外部实现
**反馈**：新增抽象 `getEventKind()`/`getEventTypeName()`/`getSchemaVersion()` 对外部自定义 `OutboxEventEntity` 实现非源码兼容；旧实现重编译失败，旧二进制被调新方法触发 `AbstractMethodError`。
**根因**：§8 决策 #11 原机制让 `getEventType()` 退化为 default shim、`getEventKind()` 升为抽象——把新方法设成抽象即破坏外部实现契约。
**修复**：翻转——`getEventType()` 保留为**抽象兼容主入口**（`@Deprecated` 引导迁移），`getEventKind()`（→`getEventType()`）/`getEventTypeName()`（→`getEventClass()`）/`getSchemaVersion()`（→1）改为 **default 方法**；外部旧实现仅实现原有方法即编译通过、运行得默认值。`OutboxEvent` 显式覆盖 `getEventType()` 返回 `eventKind` 字段。新增 `OutboxEventEntityCompatTest`（旧式实现守卫）。**修订 §8 决策 #11 的机制**（结论不变：枚举列让位 `event_kind`、`getEventType` 引导弃用；仅把「default shim / 抽象」方向翻转为「抽象锚点 / default 新方法」以保兼容）。

### P1 allowed-packages 白名单前缀绕过
**反馈**：`DefaultEventTypeRegistry` 用 `className.startsWith(prefix)`，配置 `com.acme.event` 会放行 `com.acme.eventevil.Payload`；反序列化安全边界不能用裸前缀。
**根因**：裸 `startsWith` 不区分包边界。
**修复**：改 `className.equals(prefix) || className.startsWith(prefix + ".")`；补 `EventTypeRegistryTest#resolveByClassNameRejectsSiblingPrefixPackage`（`com.orion.it.eventevil` 被拒）。

### P2 event_type VARCHAR(128) 与双写 FQCN 不匹配
**反馈**：双写期 `event_type` 默认写 FQCN，但列/实体长度 128，长包名截断/失败。
**根因**：列宽按「逻辑事件类型名」预估 128，未匹配 2.0 双写期实际写入的 FQCN。
**修复**：`event_type` 加宽 **128→255**（对齐 `event_class`）：`V2_0_0_050`/`051`、`OutboxEvent.eventTypeName` / `DomainEventRecord.eventType` `@Column(length=255)`、example `schema.sql`、`EventTypeMetadataMigrationIT` 断言、04 §1 文档。待事件契约声明逻辑 `eventType` 后再收窄。
