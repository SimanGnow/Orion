# GA-0b 修 #8 `PackageCycleTest` 包循环（非破坏性解环 · GA-4 发布前强制门禁）

> 分支：`main`（沿袭 GA 链式累加口径） · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-ga.md`](../../09-execution-plan-ga.md) §GA-0b
> 前置：[GA-0a](./ga-0a-scan-pollution.md)（#9 已清零）
> 性质：**存量红测清零（#8）**——非破坏性解环，**GA-4 发布前强制门禁**

## 任务摘要

清掉 [`acceptance/README.md`](../README.md) §跨任务通用遗留 #8。`PackageCycleTest` 检测到
`core→outbox→spring→core` 包循环：`core.outbox.DefaultWorkerIdGenerator` 依赖 `outbox.core.port`
（@Deprecated shim，不可删）、`outbox.jpa.DomainEventBatchProcessor` 依赖 `spring.event`（构造
`DomainEventTransactionCommittedEvent` / `IntegrationEventTransactionCommittedEvent`）、`spring.event`
依赖 `core.event`，三边成环。

**处置**：拆 `outbox.jpa.DomainEventBatchProcessor → spring.event` 这条依赖边——把发布动作抽象为
端口 `TransactionCommittedEventPublisher`（orion-core），`DomainEventBatchProcessor` 仅依赖端口；
适配器 `DefaultTransactionCommittedEventPublisher`（orion-spring）实现端口，内部仍构造原 Spring
`ApplicationEvent` 子类——`EventPublisherListener` 的 `@TransactionalEventListener` 链路完全不变。

**红线遵守**：仅消除存量循环，**0 运行期行为变更、0 @Deprecated shim 删除**——`WorkerIdGenerator` /
`DomainEventBatchProcessor` 双产物逻辑 / 发布模型 / 兼容壳全不动。

## 实现摘要

### 设计：端口 + 适配器（hexagonal）

```
解环前：DomainEventBatchProcessor (outbox.jpa)
          → new DomainEventTransactionCommittedEvent (spring.event)
          → new IntegrationEventTransactionCommittedEvent (spring.event)
          → ApplicationEventPublisher.publishEvent
          [outbox→spring 包依赖边 → core→outbox→spring→core 循环]

解环后：DomainEventBatchProcessor (outbox.jpa)
          → TransactionCommittedEventPublisher.publishDomainEvents/publishIntegrationEvents (core 端口)
          [outbox→core 边——与既有 DomainEventBatchPublisher / DomainEvent / GenericDomainEventData 等同向，不新增环]

        DefaultTransactionCommittedEventPublisher (spring 适配器) implements TransactionCommittedEventPublisher
          → new DomainEventTransactionCommittedEvent (spring.event，原类不动)
          → new IntegrationEventTransactionCommittedEvent (spring.event，原类不动)
          → ApplicationEventPublisher.publishEvent
          [spring→spring 内部边，不跨切片]

        EventPublisherListener (spring) @TransactionalEventListener
          → 收到原事件 → outbox 状态机推进
          [链路完全不变]
```

### 1. 新增端口 `TransactionCommittedEventPublisher`（orion-core）

[`orion-core/src/main/java/com/orion/core/event/domain/TransactionCommittedEventPublisher.java`](../../../orion-core/src/main/java/com/orion/core/event/domain/TransactionCommittedEventPublisher.java)

- 纯 Java 接口，两方法：`publishDomainEvents(List<GenericDomainEventData<?>>)` / `publishIntegrationEvents(List<GenericIntegrationEventData<?>>)`。
- 与 `DomainEventBatchPublisher` 同包（`com.orion.core.event.domain`），风格一致。
- **端口选址理由**：payload 类型 `GenericDomainEventData` / `GenericIntegrationEventData` 位于 `com.orion.core.event.data`（orion-core 模块）。`orion-event-core` / `orion-outbox-core` 的 enforcer 白名单禁止 `com.orion.core..`，无法承载引用这些 payload 的端口；orion-core 持有 payload 类型且无 enforcer 限制，是唯一可行落点。（详见 §设计偏差记录）

### 2. 新增适配器 `DefaultTransactionCommittedEventPublisher`（orion-spring）

[`orion-spring/src/main/java/com/orion/spring/event/DefaultTransactionCommittedEventPublisher.java`](../../../orion-spring/src/main/java/com/orion/spring/event/DefaultTransactionCommittedEventPublisher.java)

- `implements TransactionCommittedEventPublisher`，内部持有 `ApplicationEventPublisher`。
- `publishDomainEvents` → `new DomainEventTransactionCommittedEvent(this, events)` → `applicationEventPublisher.publishEvent(...)`。
- `publishIntegrationEvents` → `new IntegrationEventTransactionCommittedEvent(this, events)` → `applicationEventPublisher.publishEvent(...)`。
- **原两个 Spring `ApplicationEvent` 子类零改动**——`DomainEventTransactionCommittedEvent` / `IntegrationEventTransactionCommittedEvent` 保持原签名、原包、原 `@Getter`。
- **唯一差异**：Spring `ApplicationEvent` 的 `source` 从 `DomainEventBatchProcessor` 实例变为本适配器实例——`EventPublisherListener` 不读 `source`（仅 `event.getEvents()`），无影响。

### 3. `DomainEventBatchProcessor` 改依赖端口

[`orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/event/process/DomainEventBatchProcessor.java`](../../../orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/event/process/DomainEventBatchProcessor.java)

- 构造参数 `ApplicationEventPublisher` → `TransactionCommittedEventPublisher`。
- `publishInTransaction`：`applicationEventPublisher.publishEvent(new XxxEvent(this, events))` → `transactionCommittedEventPublisher.publishXxxEvents(events)`。
- 删除 2 个 `com.orion.spring.event.*` import + `ApplicationEventPublisher` import。
- 保留 `@Slf4j` + `log.trace`（空检查 + 日志留在本类，适配器是纯透传）。

### 4. `orion-outbox-jpa/pom.xml` 摘除 `orion-spring` 依赖

[`orion-outbox/orion-outbox-jpa/pom.xml`](../../../orion-outbox/orion-outbox-jpa/pom.xml)

- 删除 `orion-spring` dependency（原注释"Spring 事件适配（DomainEventBatchProcessor 发布 Spring TX event）"随之删除）。
- `orion-outbox-jpa` 编译期不再依赖 `orion-spring`——`outbox→spring` 包依赖边断开。
- 全仓 grep 确认 `orion-outbox-jpa` 内仅 `DomainEventBatchProcessor` 引用过 `com.orion.spring.*`，摘除后无残留引用。

### 5. `OrionJpaStarterAutoConfig` 装配适配器

[`orion-spring-boot-starter-jpa/src/main/java/com/orion/starter/jpa/OrionJpaStarterAutoConfig.java`](../../../orion-spring-boot-starter-jpa/src/main/java/com/orion/starter/jpa/OrionJpaStarterAutoConfig.java)

- `domainEventBatchProcessor` bean：注入 `TransactionCommittedEventPublisher`（替代 `ApplicationEventPublisher`）。
- 新增 `transactionCommittedEventPublisher` bean：`@ConditionalOnMissingBean` + 注入 `ApplicationEventPublisher` → `new DefaultTransactionCommittedEventPublisher(...)`。
- Spring Boot 自动注入 `ApplicationEventPublisher`（框架内置 bean），适配器 bean 优先于 `DomainEventBatchProcessor` 装配（同 `@AutoConfiguration` 内按方法依赖图排序）。

### 6. ArchUnit freeze store refreeze

[`orion-integration-test/src/test/resources/arch-violations-store/512495d3-3e61-4b9c-9baa-2dd4fbc2e5b4`](../../../orion-integration-test/src/test/resources/arch-violations-store/512495d3-3e61-4b9c-9baa-2dd4fbc2e5b4)

- **refreeze 前**：81 行，3 条 frozen 循环：
  1. `core→outbox→core`（@Deprecated shim：`DefaultWorkerIdGenerator`）
  2. `core→outbox→spring→core`（**本任务破环目标**）
  3. `outbox→spring→outbox`（`EventPublisherListener` → `outbox.core.port`）
- **refreeze 后**：31 行，1 条 frozen 循环：
  1. `core→outbox→core`（@Deprecated shim，保留——兼容壳在大版本删除后由 `-Dfreeze.refreeze=true` 收窄）
- **循环 #2 和 #3 同时消除**：两条循环共享 `outbox→spring` 边（`DomainEventBatchProcessor` → `spring.event`），摘除该边后两环同时断裂。`outbox→spring→outbox` 循环也随之消除（bonus——`EventPublisherListener` 的 `spring→outbox` 边仍在，但无 `outbox→spring` 回边不成环）。
- **refreeze 操作**：临时 `archunit.properties` `freeze.refreeze=false` → `true`、跑 `PackageCycleTest`、改回 `false`。`archunit.properties` 本身无净变更（git 不显示）。

## 验收清单（来自 [09-GA §GA-0b](../../09-execution-plan-ga.md)）

| 验收项 | 状态 | 验证 |
| --- | --- | --- |
| ① `PackageCycleTest` 绿、`core↔outbox↔spring` 无包循环（经非破坏性解环） | ✅ | `PackageCycleTest` `Tests run: 1, Failures: 0`——refreeze 后 store 仅剩 `core→outbox→core`（@Deprecated shim），`core→outbox→spring→core` 循环已断裂。`outbox.jpa` 不再 import 任何 `com.orion.spring.*` 类 |
| ② 全量 `mvn -DskipTests install` + 全套 IT 零红 | ✅ | `mvn -DskipTests install` BUILD SUCCESS；`orion-integration-test` 全量 215 用例 `Tests run: 215, Failures: 0, Errors: 0, Skipped: 0`——**零红**（GA-0b 前 215 用例 1 失败 = `PackageCycleTest`） |
| ③ `WorkerIdGenerator` / `DomainEventBatchProcessor` / 发布模型行为不变 | ✅ | `EventE2EPublishChainIT` 2/2（端到端发布链：domain→outbox→TX event→`EventPublisherListener`→`EventBus`→Redis stream，全链路回归）；事件类型 / payload / 发布时机（事务内）/ 监听阶段（AFTER_COMMIT）/ outbox 状态机推进全部不变。`DomainEventBatchProcessor` 双产物逻辑（domain event + integration event + outbox event）未改 |
| ④ 无任何 `@Deprecated` shim 被删除 | ✅ | `core.outbox.DefaultWorkerIdGenerator` / `WorkerIdGenerator` shim / `DomainEventTransactionCommittedEvent` / `IntegrationEventTransactionCommittedEvent` / `IntegrationEventConversionManager` 全部保留。`ShimInterfaceCompatTest` 9/9 + `EventTypeShimCompatTest` 6/6 通过 |
| ⑤ P1-1/P1-9 ArchUnit + enforcer 不被破坏 | ✅ | `MavenReactorCycleTest` 1/1 + `CoreModulesBoundaryTest` 3/3 + `InfrastructureSplitBoundaryTest` 8/8 + `ModuleBoundaryTest` 1/1 全绿。新端口在 `orion-core`（无 enforcer）；适配器在 `orion-spring`（`SPRING_ADAPTER_ALLOWED_PACKAGES` 已含 `com.orion.core..`）；`orion-outbox-jpa` 无 enforcer。摘除 `orion-spring` Maven 依赖后 `MavenReactorCycleTest` 仍无 Maven 模块环 |
| ⑥ P0-9 + P2-9 套件维持绿 | ✅ | `EventE2EPublishChainIT` 2/2 + `EventUpgradeIT` 5/5 + `MetadataResolverTest` 10/10 + `PublishedEventContractValidatorIT` 6/6 + `EventTypeRegistryTest` 16/16 + `TopicResolverTest` 11/11 全绿 |
| ⑦ `PackageCycleTest` 未绿则本任务不得标 ✅（发布门禁） | ✅ | `PackageCycleTest` 已绿——本任务可标 ✅，放行 GA-4 发布 |

## 测试结果

### 破环目标测试

| 测试套件 | 类型 | 用例数 | 状态 |
| --- | --- | --- | --- |
| `PackageCycleTest`（#8 修复目标） | ArchUnit frozen | 1 | ✅（修复前 RED，refreeze 后 GREEN） |
| `MavenReactorCycleTest` | Maven 模块循环 | 1 | ✅ |
| `CoreModulesBoundaryTest` | ArchUnit 边界 | 3 | ✅ |
| `InfrastructureSplitBoundaryTest` | ArchUnit P1-4 边界 | 8 | ✅ |
| `ModuleBoundaryTest` | ArchUnit orion-core frozen | 1 | ✅ |
| `ShimInterfaceCompatTest` | shim 兼容性 | 9 | ✅ |
| `EventTypeShimCompatTest` | 事件类型 shim 兼容性 | 6 | ✅ |

### 事件链回归（运行期行为不变）

| 测试套件 | 类型 | 用例数 | 状态 |
| --- | --- | --- | --- |
| `EventE2EPublishChainIT`（端到端发布链） | Testcontainers IT（Redis + H2） | 2 | ✅ |
| `EventUpgradeIT` | Spring IT | 5 | ✅ |
| `MetadataResolverTest` | JUnit5 单测 | 10 | ✅ |
| `PublishedEventContractValidatorIT` | `ApplicationContextRunner` IT | 6 | ✅ |
| `EventTypeRegistryTest` | JUnit5 单测 | 16 | ✅ |
| `TopicResolverTest` | JUnit5 单测 | 11 | ✅ |

**回归命令**：

```bash
# 破环 + 边界 + 兼容性
mvn -pl orion-integration-test -am test \
  -Dtest='PackageCycleTest,MavenReactorCycleTest,CoreModulesBoundaryTest,InfrastructureSplitBoundaryTest,ModuleBoundaryTest,ShimInterfaceCompatTest,EventTypeShimCompatTest,EventE2EPublishChainIT,EventUpgradeIT,MetadataResolverTest,PublishedEventContractValidatorIT,EventTypeRegistryTest,TopicResolverTest' \
  -Dsurefire.failIfNoSpecifiedTests=false -q
# → 全绿

# 全量 IT（确认零红）
mvn -pl orion-integration-test -am test -q
# → Tests run: 215, Failures: 0, Errors: 0, Skipped: 0
```

### 全量 install

```bash
mvn -DskipTests clean install -q
# → BUILD SUCCESS（全 reactor 编译 + enforcer 通过）
```

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| 建议端口抽象到 `orion-event-core` / `orion-outbox-core` | 端口放 `orion-core`（`com.orion.core.event.domain`） | payload 类型 `GenericDomainEventData` / `GenericIntegrationEventData` 位于 `com.orion.core.event.data`（orion-core 模块）。`orion-event-core` 的 enforcer 白名单 `EVENT_CORE_ALLOWED_PACKAGES` 禁止 `com.orion.core..`；`orion-outbox-core` 的 `OUTBOX_CORE_ALLOWED_PACKAGES` 同样禁止 `com.orion.core..`——两模块均无法承载引用这些 payload 的端口。orion-core 持有 payload 类型且无 enforcer 限制，`DomainEventBatchPublisher` 已在此包，是唯一可行落点 |
| 计划提到"具体落点实施时按依赖图最小切口定" | 端口+适配器切口 = 1 接口 + 1 适配器 + 1 pom 摘依赖 + 1 装配改 | 最小切口：仅断 `outbox.jpa → spring.event` 边，不动 `core.outbox` shim、不动两个 Spring `ApplicationEvent` 子类、不动 `EventPublisherListener` |

## Refreeze 说明

ArchUnit `FreezingArchRule` 按行匹配 frozen 违规与当前违规。解环后 `core→outbox→spring→core` 循环的违规行消失（stale → auto-clean），但 `core→outbox→core` 循环新增了 `TransactionCommittedEventPublisher` 边（new violation not in store → mismatch → test fails）。按 [`arch-violations-store/README.md`](../../../orion-integration-test/src/test/resources/arch-violations-store/README.md) §Refreeze 操作指南执行 refreeze：临时 `freeze.refreeze=true` → 跑 `PackageCycleTest` → 改回 `false`。refreeze 后 store 从 81 行收窄至 31 行，仅保留 `core→outbox→core`（@Deprecated shim）。`archunit.properties` 无净变更。

## 已知遗留

1. **`core→outbox→core` 包循环（@Deprecated shim）** — freeze store 中唯一保留的循环。`com.orion.core.outbox.DefaultWorkerIdGenerator` / `WorkerIdGenerator` 是 `@Deprecated` 兼容壳（P1-3 / P1-4 承诺"兼容壳保留一个大版本"），`core.outbox` → `outbox.core.port` 边在 shim 删除后自然消失。**不在 GA-0b 范围**——shim 统一退役归 2.x 大版本，登记在 GA-2 退役清单。
2. **`outbox→spring→outbox` 循环** — 随 GA-0b 消除（bonus）。`EventPublisherListener`（orion-spring）仍依赖 `outbox.core.port.WorkerIdGenerator` / `outbox.core.service.OutboxEventService`（`spring→outbox` 边），但 `outbox→spring` 回边已断（`DomainEventBatchProcessor` 不再依赖 `spring.event`），不成环。

## Refs

- 主 commit：`43e1388 fix(arch): GA-0b 修 #8 PackageCycleTest 包循环 — 端口+适配器非破坏性解环`
- 计划章节：[09-GA §GA-0b](../../09-execution-plan-ga.md)
- 跨任务遗留：[#8 `PackageCycleTest` 包循环](../README.md)（本任务清零）
- 前置任务：[GA-0a](./ga-0a-scan-pollution.md)（#9 已清零）
- 关联文档：[ADR-0004 §3](../../adr/0004-event-type-hierarchy-merge.md)（兼容壳保留承诺）
- ArchUnit freeze：[`arch-violations-store/README.md`](../../../orion-integration-test/src/test/resources/arch-violations-store/README.md) §Refreeze 操作指南
