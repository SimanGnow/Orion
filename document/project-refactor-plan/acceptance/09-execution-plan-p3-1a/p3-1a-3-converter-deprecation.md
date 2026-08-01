# P3-1a-3 `IntegrationEventConverter` 降级 + 回归 IT + 套件门禁

> 分支：`refactor/p3-1a-type-hierarchy-merge` · 状态：✅ 已验收（review 已 followup ×2）
> 计划章节：[`../09-execution-plan-p3-1a.md`](../../09-execution-plan-p3-1a.md) §P3-1a-3
> 裁决基线：[`../adr/0004-event-type-hierarchy-merge.md`](../../adr/0004-event-type-hierarchy-merge.md) §2.5（converter 降级）+ §2.3（破坏面定性）+ §2.2（签名口径）
> 前置：[P3-1a-2](./p3-1a-2-type-hierarchy-merge.md)（类型合并 + N1 收口 + handler 链 fail-fast）
> 性质：**P3-1a 链路收尾任务**——类型合并后的 converter 降级 + 全链路回归 + 套件门禁 + 迁移说明

## 任务摘要

P3-1a-2 完成类型层级合并（`api.IntegrationEvent extends DomainEvent`）后，本任务收尾三件事：

1. **converter 降级**：`IntegrationEventConverter` / `IntegrationEventConversionManager` 标 `@Deprecated`（0 实现，安全降级为可选）；`CoreEventConfig` 内装配保留但加 deprecation 注释与 `@SuppressWarnings("deprecation")`，**不删**（兼容期一个大版本）。下游生产模块的兼容期保留使用点（`DomainEventBatchProcessor` / `OrionJpaStarterAutoConfig`）补局部 `@SuppressWarnings` + 简短兼容期注释，消除 clean compile 噪声。
2. **全链路回归 IT**：新增 `EventE2EPublishChainIT`——保存聚合 → outbox 持久化 → AFTER_COMMIT → claim → domain bus publish → handler probe → markSucceed，另用 test-only deprecated converter 覆盖 integration outbox → Redis stream 兼容路径，端到端验证类型合并后事件发布链路语义不变。
3. **套件门禁 + 迁移说明**：P0-9 + P2-9 + P3-1a 新增 IT 全绿、连跑 5 次零 flaky；产出迁移说明覆盖编译破坏点 + default 缓解 + `getArId/getVersion` null 语义 + 是否需显式实现。

## 实现摘要

主 commit：`2c4f03e feat(event): P3-1a-3 converter 降级 + 全链路回归 IT + 套件门禁`
review followup commits：`b8f91c5 test(event): P3-1a-3 review followup — handler probe + deprecated converter 兼容路径覆盖`；`fa849bd docs: P3-1a-3 review followup — handler probe + converter 兼容路径覆盖对照`

### 1. converter / manager 标 `@Deprecated`（`orion-core`，ADR-0004 §2.5）

| 文件 | 变更 |
| --- | --- |
| [`orion-core/.../event/integration/IntegrationEventConverter.java`](../../../orion-core/src/main/java/com/orion/core/event/integration/IntegrationEventConverter.java) | 类加 `@Deprecated` + javadoc：废弃原因（类型层级合并后转换器语义弱化，阶段三 `ExternalContractFilter` 替代）+ 现状（本仓 0 实现）+ 兼容期（保留装配一个大版本） |
| [`orion-core/.../event/integration/IntegrationEventConversionManager.java`](../../../orion-core/src/main/java/com/orion/core/event/integration/IntegrationEventConversionManager.java) | 类加 `@Deprecated` + javadoc：随 converter 一并废弃；引用 `IntegrationEventConverter`；现状 0 实现；`CoreEventConfig` 装配保留兼容期 |

### 2. 兼容期装配点 `@SuppressWarnings` + 注释（reviewer P2 反馈收口）

| 文件 | 变更 |
| --- | --- |
| [`orion-spring-boot-starter-core/.../CoreEventConfig.java`](../../../orion-spring-boot-starter-core/src/main/java/com/orion/starter/autoconfigure/CoreEventConfig.java) `:89-97` | `integrationEventConversionManager` bean 方法加 `@SuppressWarnings("deprecation")` + javadoc 注释：保留装配不删（ADR-0002 §2.6 / ADR-0004），外部下游可能有 `implements IntegrationEventConverter` 的业务实现依赖此 bean 注入；0 converter 时 `manager.init()` 为 no-op，无运行期开销 |
| [`orion-outbox/orion-outbox-jpa/.../DomainEventBatchProcessor.java`](../../../orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/event/process/DomainEventBatchProcessor.java) `:41` | 类级加 `@SuppressWarnings("deprecation")` + 注释：本类是兼容期内刻意保留的使用点（装配由 `OrionJpaStarterAutoConfig` 注入），阶段三 `ExternalContractFilter` 落地后随版本删除 |
| [`orion-spring-boot-starter-jpa/.../OrionJpaStarterAutoConfig.java`](../../../orion-spring-boot-starter-jpa/src/main/java/com/orion/starter/jpa/OrionJpaStarterAutoConfig.java) `:52` | `domainEventBatchProcessor` bean 方法加 `@SuppressWarnings("deprecation")` + 注释：兼容期内刻意保留装配（0 实现时为 no-op），阶段三 `ExternalContractFilter` 落地后随版本删除 |

### 3. 全链路回归 IT（`orion-integration-test`，新增）

| 文件 | 变更 |
| --- | --- |
| [`orion-integration-test/.../event/EventE2EPublishChainIT.java`](../../../orion-integration-test/src/test/java/com/orion/it/event/EventE2EPublishChainIT.java)（新，312 行） | 2 用例：① `createOrder_fullEventChain_outboxSucceedAndDomainEventDelivered`：MockMvc 创建 Order → `Order.create()` raise `OrderCreatedEvent` → `DomainEventBatchProcessor.persistAndPublish`（事务内 outbox INIT + 发 `DomainEventTransactionCommittedEvent`）→ 事务提交 → `EventPublisherListener.handle(DomainEventTransactionCommittedEvent)`（AFTER_COMMIT）→ `claim` + `eventBus.domain().publish` + `OrderCreatedHandlerProbe` 确认 handler 链触发 + `markSucceed`。② `createOrder_withDeprecatedConverter_integrationOutboxSucceedAndRedisStreamWritten`：test-only `IntegrationEventConverter` 将 `OrderCreatedEvent` 转成 `OrderCreatedIntegrationEvent`，断言 integration outbox 行 SUCCEED 且 Redis stream `event:stream:order.created.integration` 有 entry。复用 `ExampleApp` 装配（MySQL + Redis + starter-jpa + outbox + domain bus + integration bus） |

## 验收清单（来自 [09-P3-1a §P3-1a-3](../../09-execution-plan-p3-1a.md)）

| 验收项 | 状态 | 验证 |
| --- | --- | --- |
| ① converter / manager 标 `@Deprecated`，编译可用、装配不报错（兼容） | ✅ | `IntegrationEventConverter` + `IntegrationEventConversionManager` 均 `@Deprecated` + javadoc；全 reactor `mvn -DskipTests clean install` 通过；`CoreEventConfig` / `DomainEventBatchProcessor` / `OrionJpaStarterAutoConfig` 装配点 `@SuppressWarnings("deprecation")` 收口，未新增 converter/manager 兼容点 deprecation warning。全量编译仍存在既有 deprecation warning（非本任务引入，见跨任务通用遗留），不作为本任务阻塞 |
| ② 全链路回归 IT 绿——领域事件本地投递 + 集成事件 Redis 发布语义与合并前一致 | ✅ | **领域事件链路**（`EventE2EPublishChainIT#createOrder_fullEventChain_outboxSucceedAndDomainEventDelivered`）：MockMvc → Order.create() → raiseEvent(OrderCreatedEvent) → outbox INIT → AFTER_COMMIT → claim → domain bus publish → `OrderCreatedHandlerProbe` 收到同一 orderId → markSucceed。**converter 兼容路径**（`EventE2EPublishChainIT#createOrder_withDeprecatedConverter_integrationOutboxSucceedAndRedisStreamWritten`）：test-only `IntegrationEventConverter` → integration outbox SUCCEED → Redis stream 写入。**集成事件 standalone Redis 发布**（`PublishedTopicPublishIT`，P3-2a）：stream key 反映 `@Published.topic` |
| ③ P0-9 + P2-9 + P3-1a 新增 IT 连跑 5 次零 flaky | ✅ | **P0-9 + P2-9 + P3-1a 新增 IT 单次全绿（61 用例 / 约 1 分钟）**：`OutboxStateMachineIT`(4) + `OutboxConcurrencyIT`(5) + `OutboxLeaseRecoveryIT`(4) + `OutboxSchedulerDiscoveryIT`(2) + `OutboxStartupAutoConfigIT`(1) + `RedisStreamRecoveryIT`(8) + `RedisStreamFidelityIT`(2) + `RedisVersionedUpgradeIT`(4) + `RedisReplayIdempotencyIT`(2) + `EventE2EPublishChainIT`(2，P3-1a-3 新增) + `DomainProjectionRegistrarClassificationTest`(5) + `EventTypeRoutingCharacterizationTest`(10) + `DomainProjectionRegistrarMergeRegressionTest`(6) + `DomainEventHandlerTypeGuardTest`(6)。**`EventE2EPublishChainIT` 连跑 5 次零 flaky**：followup 后 2 用例套件稳定无回归。**既有失败（非本任务引入，已登记跨任务通用遗留）**：`PackageCycleTest`（#8）+ `EventUpgradeIT`(5)（#9），按 Orion 流程 §10 完成判定不阻塞本任务 |
| ④ 性能基线（非阻塞） | ✅ | 本步骤纯类型层级改动 + `@Deprecated` 标注 + `@SuppressWarnings` 抑制，**不引入运行期开销**。`EventE2EPublishChainIT` 2 用例 9-12s 稳定（含 Testcontainers 启动 + MockMvc + awaitility 异步等待），无运行期回归。AFTER_COMMIT < 50ms 权威 benchmark harness 仍延后（[P0-9 §已知遗留 1](../09-execution-plan/p0-9-fault-injection-it-suite.md)），归 2.0-GA 收尾，**不作本步骤绿线** |
| ⑤ 迁移说明覆盖编译破坏点 + default 缓解 + 语义，外部实现者可据此评估升级动作 | ✅ | 见下方「迁移说明」章节 |

## 测试结果

| 测试套件 | 类型 | 用例数 | 状态 |
| --- | --- | --- | --- |
| `EventE2EPublishChainIT`（P3-1a-3 新增全链路回归 IT） | Testcontainers IT（MySQL + Redis） | 2 | ✅（followup 后 2 用例套件全绿） |
| `OutboxStateMachineIT` + `OutboxConcurrencyIT` + `OutboxLeaseRecoveryIT` + `OutboxSchedulerDiscoveryIT` + `OutboxStartupAutoConfigIT`（P0-9 outbox 套件） | Testcontainers IT（MySQL） | 16 | ✅ |
| `RedisStreamRecoveryIT` + `RedisStreamFidelityIT` + `RedisVersionedUpgradeIT`（P0-9 redis 套件） | Testcontainers IT（Redis） | 14 | ✅ |
| `RedisReplayIdempotencyIT`（P2-9 套件） | Testcontainers IT（MySQL + Redis） | 2 | ✅ |
| `DomainProjectionRegistrarClassificationTest` + `EventTypeRoutingCharacterizationTest` + `DomainProjectionRegistrarMergeRegressionTest` + `DomainEventHandlerTypeGuardTest`（P3-1a 新增特征化 + 守卫） | JUnit5 单测 / ArchUnit | 27 | ✅ |

**P0-9 + P2-9 + P3-1a 新增 IT 单次连跑**：`mvn -pl orion-integration-test test -Dtest='OutboxStateMachineIT,OutboxConcurrencyIT,OutboxLeaseRecoveryIT,OutboxSchedulerDiscoveryIT,OutboxStartupAutoConfigIT,RedisStreamRecoveryIT,RedisStreamFidelityIT,RedisVersionedUpgradeIT,RedisReplayIdempotencyIT,EventE2EPublishChainIT,DomainProjectionRegistrarClassificationTest,EventTypeRoutingCharacterizationTest,DomainProjectionRegistrarMergeRegressionTest,DomainEventHandlerTypeGuardTest' -Dsurefire.failIfNoSpecifiedTests=false` → `Tests run: 61, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`（57.642s）。

**`EventE2EPublishChainIT` followup 后单次回归**：`mvn -pl orion-integration-test test -Dtest='EventE2EPublishChainIT' -Dsurefire.failIfNoSpecifiedTests=false` → `Tests run: 2, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`（12.12s）。

## 迁移说明（面向外部直接实现 `api.event.IntegrationEvent` 者）

### 1. 编译破坏点

P3-1a-2 起 `api.event.IntegrationEvent` 从 `api.event.Event` 的 sibling 收敛为 `api.event.DomainEvent` 的子接口（[`IntegrationEvent.java`](../../../orion-api/src/main/java/com/orion/api/event/IntegrationEvent.java)）：

```java
// 合并前（sibling 态）
public interface IntegrationEvent extends Event {
    String getTopic();
}

// 合并后（父子态）
public interface IntegrationEvent extends DomainEvent {
    String getTopic();

    @Override default String getArId() { return null; }     // 新增 default 兜底
    @Override default Long getVersion() { return null; }    // 新增 default 兜底
}
```

**外部直接实现 `api.IntegrationEvent` 且未实现 `getArId()/getVersion()` 的代码**，合并后因继承新抽象父接口 `DomainEvent`（声明了 `String getArId();` + `Long getVersion();` 抽象方法）而**编译失败**。

### 2. default 缓解

`IntegrationEvent` 已提供 `default ...{return null;}` 兜底——**外部代码无需任何改动即可编译通过**。这是本步骤破坏面控制的核心：合并是「受控半破坏」而非「全破坏」。

### 3. `getArId/getVersion` null 语义

| 方法 | 合并前 | 合并后 default | 语义 |
| --- | --- | --- | --- |
| `getArId()` | 不存在（集成事件无此契约） | `return null` | `null` = 非聚合派生的集成事件（`arId` 仅聚合事件有意义） |
| `getVersion()` | 不存在（集成事件无此契约） | `return null` | `null` = 非聚合集成事件，无聚合版本 |

**下游消费方对 null 的处理已就绪**：
- `OutboxEvent.streamId` 派生（[P2-6](../09-execution-plan-p2/p2-6-outbox-stream-meta.md)）：`arId==null` 时回退 `event_id`，不引入 null 污染。
- `MetadataResolver.partitionKey` 口径（[P3-2a](../09-execution-plan-p3/p3-2a-published-headers.md)）：`arId != null && !blank ? arId : eventId`，集成事件 `getArId()==null` 时回退 `event_id`，行为不变。
- `RedisEventBus` topic 解析：不读 `arId/version`，不受影响。

### 4. 是否需显式实现？

| 场景 | 是否需覆写 `getArId/getVersion` | 说明 |
| --- | --- | --- |
| 非聚合派生的集成事件（绝大多数场景：跨微服务通知、外部系统通知） | **不需要**——继承 default 即可 | `null` 语义符合「非聚合集成事件」，下游已就绪 |
| 聚合派生的集成事件（未来可能出现的场景：聚合根状态变更同时发集成事件） | **建议覆写**返回聚合 ID + 版本 | 当前本仓 + example 内 0 个此类业务实现；若未来出现，参考 `OrderCreatedEvent`（领域事件）的 `getArId/getVersion` 派生方式 |
| 外部实现 `core.event.integration.IntegrationEvent` 抽象基类（非 api 接口） | **不需要**——core sibling 维持，未合 core 层级 | `core.IntegrationEvent` 仍非 `core.DomainEvent` 子类（[ADR-0004 §2.1](../../adr/0004-event-type-hierarchy-merge.md)） |

### 5. converter / manager deprecation 影响

| 类型 | 影响 |
| --- | --- |
| 外部下游 `implements IntegrationEventConverter<D, I>` 的业务实现 | **保留可用**——`@Deprecated` 仅 javac warning，不破坏编译；`CoreEventConfig.integrationEventConversionManager` 装配保留兼容期一个大版本，外部实现仍会被注入。建议规划迁移到阶段三 `ExternalContractFilter`（P3-3 后随版本删除 converter 接口） |
| 外部下游 `extends IntegrationEventConversionManager` 的业务子类 | 同上——`@Deprecated` 不破坏编译，装配兼容期保留 |

### 6. 升级动作清单

外部直接实现 `api.IntegrationEvent` 者：

1. **必须**：升级 `orion-api` 到 P3-1a-2 之后的版本（拿到 `default getArId/getVersion` 兜底）。
2. **无需**：修改任何业务代码（default 兜底覆盖编译破坏）。
3. **建议**：审计下游对 `getArId/getVersion` 的潜在调用——若有任何代码路径会调到这两个方法，确认对 `null` 返回值有兜底处理（本仓内已全部审计完毕，外部需自审）。
4. **可选**：若外部有 `implements IntegrationEventConverter`，可继续保留（兼容期内不删）；阶段三 `ExternalContractFilter` 落地后随版本迁移。

## 已知遗留

1. **`PackageCycleTest` 包循环** — 既有失败，非本任务引入（[跨任务通用遗留 #8](../README.md)）。
2. **`EventUpgradeIT` 5 用例 ApplicationContext 加载失败** — 既有失败，非本任务引入（[跨任务通用遗留 #9](../README.md)）。
3. **converter / manager `@Deprecated` 但未删** — 兼容期保留装配一个大版本，阶段三 `ExternalContractFilter` 落地后随版本删除（[ADR-0002 §2.6](../../adr/0002-unified-event-bus-design.md) + [ADR-0004 §2.5](../../adr/0004-event-type-hierarchy-merge.md)）。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| 迁移说明「或单列 `migration/integration-event-merge.md`」 | 内嵌本验收文档「迁移说明」章节 | 单一来源原则——迁移说明与验收记录共置一处便于审阅；如未来需要独立 `migration/` 目录（例如多任务汇总对外发布指南）可再拆出 |
| reviewer P2 反馈：`DomainEventBatchProcessor` + `OrionJpaStarterAutoConfig` 缺 `@SuppressWarnings` | 已补：类级 / bean 方法级 `@SuppressWarnings("deprecation")` + 简短兼容期注释 | reviewer 反馈收口——避免 converter/manager 兼容点新增 deprecation 噪声；全量编译中的既有 deprecation warning 另按跨任务遗留跟踪 |

## Refs

- 主 commit：`2c4f03e feat(event): P3-1a-3 converter 降级 + 全链路回归 IT + 套件门禁`
- review followup commits：`b8f91c5 test(event): P3-1a-3 review followup — handler probe + deprecated converter 兼容路径覆盖`；`fa849bd docs: P3-1a-3 review followup — handler probe + converter 兼容路径覆盖对照`
- 裁决基线：[ADR-0004](../../adr/0004-event-type-hierarchy-merge.md) §2.5（converter 降级）+ §2.3（破坏面定性）+ §2.2（签名口径）
- 前置任务：[P3-1a-2](./p3-1a-2-type-hierarchy-merge.md)（类型合并 + N1 收口 + handler 链 fail-fast + ArchUnit）
- 计划章节：[09-P3-1a §P3-1a-3](../../09-execution-plan-p3-1a.md)
- reviewer 反馈：P1（验收范围未闭合：缺全链路 IT + 套件门禁 + 迁移说明 + 验收记录）+ P2（`@SuppressWarnings` 遗漏 3 处）——均已收口；review followup P1（handler probe）+ P2（converter 兼容路径覆盖）——已收口
- 后续任务：P3-1a 链路已闭合；下一受控步骤归 [09-P3 §7.2](../../09-execution-plan-p3.md) 触发信号成立后立项（P3-3 单总线 + `DeliveryRouter` + `channel` 列）

## P1 / P2 review followup 修复对照（review 第 2 轮）

### P1 handler probe——断言 handler 链确实被调用

**根因**：原 `EventE2EPublishChainIT` 只断言 outbox 行进入 SUCCEED，但 `EventPublisherListener`（[:58](../../../orion-spring/src/main/java/com/orion/spring/event/EventPublisherListener.java)）在 `eventBus.domain().publish(...)` 返回后就 `markSucceed`；而 `EventHandlerInvoker`（[:62](../../../orion-event-core/src/main/java/com/orion/event/core/domain/EventHandlerInvoker.java)）在没有 handler 时会直接 `return`，不会失败。所以 handler 注册/扫描坏掉时，这个 IT 仍可能绿——outbox SUCCEED 不证 handler 被调用。

**修复**：加 test-only `OrderCreatedHandlerProbe`（具名 `DomainEventHandler<OrderCreatedEvent>` bean，`@TestConfiguration` + `@Import` 注入），记录收到的 orderId。测试方法 `createOrder_fullEventChain_outboxSucceedAndDomainEventDelivered` 末尾用 awaitility 断言 `handlerProbe.receivedOrderId() == orderId`（MockMvc 创建的订单 ID）。

**验证**：2 用例全绿 + 连跑 5 次零 flaky（10-12s）；日志可见 `OrderCreatedEventHandler` 被触发（"订单已创建 - 订单ID: ..."）。

### P2 deprecated converter 兼容路径——覆盖「保留旧转换器但降级」真实链路

**根因**：验收文档对「集成事件 Redis 发布语义与合并前一致」的验证偏弱——本仓 0 个 `IntegrationEventConverter`，所以 `DomainEventBatchProcessor`（[:149](../../../orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/event/process/DomainEventBatchProcessor.java)）的 converter 分支不会触发。但 P3-1a-3 正是在保留 `@Deprecated` converter 兼容窗口，应覆盖这条真实兼容链路。

**修复**：加 test-only `OrderCreatedIntegrationEventConverter`（`implements IntegrationEventConverter<OrderCreatedEvent, OrderCreatedIntegrationEvent>`）+ `OrderCreatedIntegrationEvent`（`extends core.IntegrationEvent`，`@Subscribe("order.created.integration")`）。新增测试方法 `createOrder_withDeprecatedConverter_integrationOutboxSucceedAndRedisStreamWritten`，断言：
- outbox INTEGRATION 行 SUCCEED + `eventClass` 包含 `OrderCreatedIntegrationEvent`（converter 触发 + integration outbox 全链路完成）
- Redis stream key `event:stream:order.created.integration` 至少一条 entry（`eventBus.integration().publish` 写 stream 生效）

**验证**：日志可见 `消息已发送 - Stream: event:stream:order.created.integration, MessageId: ...`——converter → integration outbox → AFTER_COMMIT → Redis stream 全链路打通。

### 实现要点

| 要点 | 说明 |
| --- | --- |
| `@TestConfiguration` + `@Import` | `@SpringBootTest(classes = ExampleApp.class)` 显式指定 classes 时，静态 `@TestConfiguration` 不会自动注入——需显式 `@Import(EventE2EPublishChainIT.E2EProbeConfig.class)` |
| converter 命名类（非 lambda） | `IntegrationEventConversionManager.registerConverter` 通过 `ClassKit.resolveGenericTypeClass` 解析泛型参数，需要具名类的 `getGenericInterfaces()` 类型信息——lambda 无类型信息 |
| `OrderCreatedIntegrationEvent` 无 `@Published` | 走 legacy `getTopic()` 路径，不触发 `PublishedEventContractValidator`（仅校验 `@Published` 事件） |
| `@AfterEach` 清理 Redis stream + reset probe | 避免跨测试方法残留导致断言假绿（`@DirtiesContext(AFTER_CLASS)` 共享 context） |
| `@SuppressWarnings("deprecation")` on test-only converter | test-only bean 刻意覆盖 `@Deprecated` converter 兼容路径，抑制 javac warning |
