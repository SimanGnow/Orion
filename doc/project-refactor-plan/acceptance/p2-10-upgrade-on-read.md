# P2-10 持久化读路径 upgrade-on-read（event_record 加载 + outbox 补偿读）

> 分支：`refactor/p2-8-event-json-codec`（P2-10 续作同链）· 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-p2.md`](../09-execution-plan-p2.md) §P2-10
> 抽象规约：[`../03-abstractions.md`](../03-abstractions.md) §5（EventTypeRegistry / EventUpgrader）
> 问题来源：收口 [P2-8](./p2-8-event-json-codec.md) / [P2-9](./p2-9-p2-it-hardening.md) 「升级链生产接入」遗留（持久化侧）

## 任务摘要

P2-8 交付升级 codec、P2-9 ① 验证装配链，但升级链在生产无任何读路径调用。P2-10 把 upgrade-on-read 接入**两条携带 `schema_version` 的持久化读路径**：outbox 补偿读（`JpaOutboxEventMapper`）与 event_record 事件溯源加载（`GenericDomainEventData.fromRecord`/`JpaDomainEventStore`）。**边界（用户裁决）**：只做这两条 JPA 持久化读路径；Redis 在途版本化 envelope 另列 [P2-11](../09-execution-plan-p2.md)。

## 实现摘要

主 commit：`ba8e834`（registry + 两读路径 + 单测）· IT commit：`89887e0`

### 1. 目标版本来源 + 升级编排（event-core，纯接口零 Gson）

| 文件 | 变更 |
| --- | --- |
| `event/core/registry/EventTypeRegistry.java` | 加 `Optional<Integer> latestVersion(type)`（目标版本来源）+ default `ResolvedRead resolveForRead(type, storedVersion, json)`（编排：`latestVersion`→`findUpgrader`(P2-5)→`resolve`(P2-4)，返回 `record ResolvedRead(Class<?> type, String json)`）；`storedVersion >= latest` 时原样、不调升级器 |
| `event/core/registry/DefaultEventTypeRegistry.java` | 实现 `latestVersion` = 类型索引内层 `Map<version,Class>` 最大 key（未注册返回空） |

### 2. 两条 JPA 持久化读路径接入

| 文件 | 变更 |
| --- | --- |
| `orion-outbox-jpa/.../service/JpaOutboxEventMapper.java` | `resolveEventClass` 重构为 `deserializePayload`：registry 在场 + `event_type` 有值 → `resolveForRead` + `GsonKit.fromJson`；否则回退 `Class.forName(event_class)`。`getType()` 改用 `payload.getClass()` |
| `orion-jpa/.../GenericDomainEventData.java` | 新增 `fromRecord(record, EventTypeRegistry)` 重载，走 `resolveForRead`；旧 `fromRecord(record)` 委托 `(record, null)`（className 回退，向后兼容） |
| `orion-jpa/.../store/JpaDomainEventStore.java` | 持可选 `EventTypeRegistry`（新构造 + 旧构造委托 null）；两 `doLoad` 传入 |
| `orion-jpa/.../config/OrionJpaAutoConfig.java` | `jpaDomainEventStore` 经 `ObjectProvider<EventTypeRegistry>` 注入（starter-core 缺席 → null → className 回退） |

**opt-in**：仅已注册多版本逻辑类型升级；未注册 FQCN 事件 `latestVersion` 空 → 不升级、维持 className 解析。jpa 侧 registry + `GsonKit` 自持升级，**不依赖** event-bus-redis 的 codec。

## 验收清单（来自 09-execution-plan-p2.md §P2-10）

| 验收项 | 状态 | 验证测试 |
| --- | --- | --- |
| ① outbox_event 存储 v1 行读取时升级到最新 v2 类（真 MySQL） | ✅ | `UpgradeOnReadIT#outboxStoredV1IsUpgradedToLatestV2OnRead` |
| ① event_record 存储 v1 行加载时升级到最新 v2 类（真 MySQL；含<b>生产装配链</b> EventStore.load） | ✅ | `UpgradeOnReadIT#eventRecordStoredV1IsUpgradedToLatestV2OnRead`（fromRecord 直调）+ `EventStoreUpgradeOnReadIT#eventRecordUpgradedToV2ViaWiredEventStoreLoad`（`@Import(OrionJpaAutoConfig)` 注入 registry → `EventStore.load`，见 followup [P2]） |
| ② 未注册 FQCN 事件不升级（向后兼容） | ✅ | `UpgradeOnReadIT#unregisteredEventTypeIsNotUpgraded`；`JpaOutboxEventMapperTest`（7，无回归） |
| ③ `latestVersion`/`resolveForRead` 单测（多级 / 无升级器 / 未注册回退 / 缺环 fail-fast 透传） | ✅ | `EventTypeRegistryTest`（+6：`latestVersion…` / `resolveForRead…`） |
| ④ ArchUnit：event-core 零 Spring/Gson；jpa 读路径不新依赖 event-bus-redis | ✅ | `CoreModulesBoundaryTest` / `ModuleBoundaryTest`；`PackageCycleTest`（refreeze，见下） |

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `UpgradeOnReadIT` | Testcontainers MySQL（outbox 直调 mapper + event_record fromRecord） | 3 | ✅ |
| `EventStoreUpgradeOnReadIT`（review followup [P2]） | Testcontainers MySQL（`@Import(OrionJpaAutoConfig)` 装配 + `EventStore.load`） | 2 | ✅ |
| `EventTypeRegistryTest`（含 P2-10 +7：latestVersion/resolveForRead/SPI 兼容） | 纯逻辑单测 | 16 | ✅ |
| `JpaOutboxEventMapperTest`（mapper 回归） | 单测 | 7 | ✅ |
| 容器 IT 连跑 ×5 | flaky 门禁 | 26×5 | ✅ 零 flaky |
| `mvn -pl orion-integration-test -am test`（全量回归） | ArchUnit + Testcontainers IT | 134 | ✅ |
| `mvn -T1C install`（全量 reactor 编译 + 测试 + enforcer） | reactor 30 模块 | 全绿 | ✅ |

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| outbox-jpa「codec 实现归属/注入策略」 | jpa 侧不引 codec，直接 `registry.resolveForRead` + `GsonKit` | event-core 的 `resolveForRead` 默认方法把升级编排（findUpgrader+resolve）下沉到接口（零 Gson）；jpa 侧只补 `GsonKit.fromJson`。避免 outbox-jpa 反向依赖 event-bus-redis 的 `GsonEventJsonCodec`，与 P2-8「各模块自持 Gson」一致 |
| IT 用「逻辑事件类型」 | IT 用 v1 FQCN 作 registry key（双写 `event_type` 即 FQCN），同 key 注册 v1/v2 两版本 | `OutboxEvent`/`DomainEventRecord` 无 setter；用双写构造器 + 同 FQCN 多版本注册即可触发升级，免去为实体加 setter |

## 已知遗留

1. **Redis 在途消费路径仍版本无关（P2-11）** — 持久化读路径已升级，但 Redis envelope 不带 `eventType`/`schemaVersion`，在途/PEL 消费仍 topic→class、不升级。**触发清理**：[P2-11](../09-execution-plan-p2.md)（版本化 envelope + 旧 envelope 兼容 + 消费侧 `resolveForRead` 路由）。
2. **`PackageCycleTest` refreeze（sanctioned）** — `getType()` 改用 `payload.getClass()` 后 `JpaOutboxEventMapper$2` 匿名类构造器少捕获一个 `java.lang.Class` 形参，既有 frozen `core↔outbox` 兼容壳循环的依赖文本随之变化（**非新增循环**）；按 `archunit.properties` refreeze 流程复位基线（diff 仅该构造器签名一行），enforcing 复绿。

## Refs

- 主 commit：`ba8e834` · IT commit：`89887e0` · 文档 commit：本次 docs 提交
- 计划：[`../09-execution-plan-p2.md`](../09-execution-plan-p2.md) §P2-10（+ §P2-11 拆出）· 抽象：[`../03-abstractions.md`](../03-abstractions.md) §5
- 收口：[P2-8](./p2-8-event-json-codec.md) / [P2-9](./p2-9-p2-it-hardening.md) 升级链生产接入（持久化侧）· 下游：P2-11（Redis 在途 envelope）

## P1 / P2 review followup 修复对照

> followup commit：`89ac3a8`（[P1]/[P2] 代码 + 测试）；文档同次 docs 提交。

### P1 latestVersion 新增抽象方法破坏外部自定义 EventTypeRegistry 源码兼容
**反馈**：`EventTypeRegistry.latestVersion` 为新增抽象方法，外部仅实现 `register`/`resolve`/`findUpgrader` 的自定义 registry 无法编译。
**根因**：`EventTypeRegistry` 是 `orion-event-core` 的公开 SPI，新增抽象方法是源码破坏性变更。
**修复**：`latestVersion` 改 **default** 返回 `Optional.empty()`（`DefaultEventTypeRegistry` 仍 `@Override` 提供真实最新版本）；旧式实现不覆盖时 `resolveForRead` 退化为「不升级、按 `storedVersion` 解析」。补 `EventTypeRegistryTest#legacyRegistryWithoutLatestVersionStillCompilesAndResolveForReadDegradesToFqcn`——匿名旧式实现（只实现三方法）编译通过 + `resolveForRead` 走 FQCN 回退不升级。

### P2 event_record 生产装配链验收不够硬（未过 OrionJpaAutoConfig 注入 + EventStore.load）
**反馈**：原 `UpgradeOnReadIT` 直接调 `GenericDomainEventData.fromRecord(loaded, registry)`，未覆盖 `OrionJpaAutoConfig` 注入 registry 后创建的 `JpaDomainEventStore`，也未经 `EventStore.load(...)` 证明读路径。
**修复**：新增 `EventStoreUpgradeOnReadIT`（真 MySQL）：`@Import(OrionJpaAutoConfig)` 让 `jpaDomainEventStore` bean 经 `ObjectProvider<EventTypeRegistry>` 注入测试声明的真实 registry bean，autowire `EventStore` 用 `load("agg-es-1")` 走完整读路径，断言升级到 v2 + 未注册 FQCN 不升级。**隔离**：example-bootstrap 的 `application.yaml`（test cp）设了 `orion.jpa.domain-repository=com.orion.example`，`@Import(OrionJpaAutoConfig)` 会触发其 `DomainRepositoryConfig` 扫描 example 领域仓储（`orderRepository` 需 `DomainEventCollector`）；`@TestPropertySource` 将该属性指向无仓储包以隔离（本 IT 只验事件存储装配）。
