# ADR-0004 · 事件类型层级合并（`IntegrationEvent extends DomainEvent`）

> 状态：**已接受（Accepted）** · 起草日期：2026-06-28 · 阶段：P3-1a（受控半破坏步骤，2.x 后置主线）
> 前置 ADR：[ADR-0001](./0001-event-bus-topology.md)（双总线 + AFTER_COMMIT 边界冻结，本步骤**不推翻**发布模型）· [ADR-0002](./0002-unified-event-bus-design.md)（起草时 Proposed，现由 ADR-0008 替代；本步骤承接其历史 §4 阶段一）· [ADR-0003](./0003-event-metadata-window.md)（窗口期 additive 决策，本步骤承其后）
> 驱动任务：[`../09-execution-plan-p3-1a.md`](../09-execution-plan-p3-1a.md) §P3-1a-0 / -1 / -2 / -3
> 相关：[`../03-abstractions.md`](../03-abstractions.md) §1（父子签名）· [`../10-event-model-comparison.md`](../10-event-model-comparison.md) §7.4.6（落地顺序）· [`../09-execution-plan-p3.md`](../09-execution-plan-p3.md) §7.1（受控步骤定性）

> **2026-07-31 后续裁决**：[ADR-0008](./0008-unified-event-model-and-bus.md) 将本次父子合并
> 定性为统一模型的迁移垫脚石，而非终态。2.3 U5 删除 api/core `IntegrationEvent`，对外发布一律使用
> `DomainEvent + @Published`；原 IntegrationEvent 的非聚合 null 语义必须迁入统一事件契约。

本 ADR 是 P3 全链路里**第一个非 additive 步骤**的裁决基线。它把 [`ADR-0002`](./0002-unified-event-bus-design.md) §4 阶段一·半破坏类型合并从「受控步骤待细化」转为「已细化 → Accepted-可落地」：把 `api.event.IntegrationEvent` 从 `DomainEvent` 的 **sibling** 收敛为 **子接口**（`IntegrationEvent extends DomainEvent`），统一事件类型层级，为阶段三「单一 `EventBus.publish(E)` 入口」铺路。**只动 api 接口层级 + 受影响的类型路由**——不动发布模型、不动存储面、不引入 `DeliveryRouter` / 发布扇出（那是门禁后 P3-3）。

---

## 1. 背景（Context）

### 1.1 本步骤定位（来自 09-P3-1a §0/§1）

P3 窗口期 additive 开局（P3-0/1b/2a/2b，[ADR-0003](./0003-event-metadata-window.md)）已全部 ✅。本步骤是窗口期之后**择机进行**的受控半破坏步骤——它是阶段三单总线的前置（单一 `EventBus.publish(E)` 需统一事件类型），但**不必等 §7.2 触发信号**，前提是显式对待破坏面。

**版本归属**：总线合并 = **2.x 后置主线**（[ADR-0002](./0002-unified-event-bus-design.md)「非 2.0 交付」定位）。**2.0-GA 仍按双总线收尾发布**——指**单总线合并主线（P3-3 per-channel Outbox / P3-4 LocalFirst）不并入 2.0-GA**，维持 ADR-0002 §5 门禁。

> **2026-06-29 修订（GA 规划阶段裁决，[`../09-execution-plan-ga.md`](../09-execution-plan-ga.md) §7 决策 2）**：本句原表述「本步骤不并入 2.0-GA」在 GA 规划评审中收紧——**P3-1a 类型合并本身并入 2.0-GA**（它已落地 `refactor/p*` 链、纯 API 接口层级、不动双总线发布模型，ADR-0001 边界完整；从 P3-1a 前旧基线发版反而割裂）；**不并入 2.0-GA 的是单总线合并主线（P3-3/P3-4）**。原句「本步骤不并入」是 P3-1a 立项时把类型合并保守归入「总线合并主线 = 2.x 后置」整体的措辞，GA 阶段按实际落地形态拆开：类型合并 → 2.0-GA，单总线扇出 → 2.x 后置。裁决依据见 [`../09-execution-plan-ga.md`](../09-execution-plan-ga.md) §头部 v2 修订 + §7 决策 2。

### 1.2 窗口实证（2026-06-26 复核，来自 09-P3-1a §0）

- `api.IntegrationEvent` 全仓**业务子类 0 个**（19 个集成事件全部在 `orion-integration-test` 测试源）；`IntegrationEventConverter` **实现 0 个**。
- `api.DomainEvent` 业务子类 4 个（`orion-example` 的 Order* 事件）。
- 类型敏感站点 6 处（§2.2 审计清单）：5 处 `isAssignableFrom/instanceof` + 1 处 `DomainEventHandler<?>` 泛型上界自动注册；4 处 `...EventData` 包装路由**不受合并影响**。
- `generateTopic()` 已 `@Deprecated`（P3-1b 落地）；`getTopic()` 仅作 legacy fallback。

一旦业务批量使用集成事件 / converter，迁移成本随用例数线性上涨——当前是合并阻力最低、破坏面最可控的时点。

### 1.3 现状契约（sibling 态）

```java
// orion-api/.../event/DomainEvent.java
public interface DomainEvent extends Event {
    String getArId();   // 抽象
    Long getVersion();  // 抽象（聚合版本，≠ schema 版本）
}
// orion-api/.../event/IntegrationEvent.java
public interface IntegrationEvent extends Event {   // ← sibling
    String getTopic();  // 抽象
}
```

---

## 2. 裁决（Decision）

### 2.1 裁决一 · 合并边界（评审 P2 / 09-P3-1a §8 #10）

**只合并 api 接口层级，不合并 core 抽象基类**：

- `api.event.IntegrationEvent extends api.event.DomainEvent`（接口契约层）。
- `orion-core` 的两个抽象基类**维持 sibling**：`core.event.integration.IntegrationEvent`（[`IntegrationEvent.java`](../../../orion-core/src/main/java/com/orion/core/event/integration/IntegrationEvent.java)）**仍不是** `core.event.DomainEvent`（[`DomainEvent.java`](../../../orion-core/src/main/java/com/orion/core/event/DomainEvent.java)）的子类——两者各自 `implements` 对应的 api 接口，合并 api 层级**不改变 core 类继承**。
- `IntegrationEventConverter<D extends DomainEvent, I extends IntegrationEvent>` / `IntegrationEventConversionManager` / `DomainEventBatchProcessor` 的泛型与类型边界用的是 **core / api 混合**口径，本步骤**不动 core 抽象基类**故其边界语义不变（converter 仅标 `@Deprecated`，见 §2.5）。

> 文中「`IntegrationEvent IS-A DomainEvent`」一律指 **api 接口层级**。core sibling 维持的影响列入 P3-1a-2 验收⑤。

### 2.2 裁决二 · 签名口径（N3，评审 P2 / 09-P3-1a §8 #3）

**合并实际层级 `getArId/getVersion`**，`IntegrationEvent` 以 `default ...{return null;}` 兜底：

```java
// 合并后（api 接口层级）
public interface IntegrationEvent extends DomainEvent {
    String getTopic();  // 抽象（维持）

    /** 非聚合派生的集成事件返回 null（语义：null = 非聚合集成事件） */
    @Override
    default String getArId() { return null; }

    /** 非聚合派生的集成事件返回 null */
    @Override
    default Long getVersion() { return null; }
}
```

**`schemaVersion()` 不上提 api 契约、维持 `@RegisteredEvent` 锚点**（承 [09-P3 §8 #7](../09-execution-plan-p3.md) 不把版本元数据上提 api 的裁决）。理由：03 §1 理想签名 `DomainEvent { eventType(); int schemaVersion(); }` 与实际接口 `getArId(); Long getVersion()`（聚合版本 ≠ schema 版本）口径不同；上提 `schemaVersion()` 到 api 契约会与 P2-③ 锚点裁决冲突（等于把版本元数据搬进 api），且 [ADR-0003](./0003-event-metadata-window.md) §2.3 已裁决不迁 `@RegisteredEvent` 到 api。本步骤维持 `@RegisteredEvent.version()` 作为 schemaVersion 校验锚点。

> **本步骤唯一开放子裁决**：若评审认为 `schemaVersion()` 应上提，则连带把 P2-③ 锚点从 `@RegisteredEvent` 迁到契约——须在 P3-1a-0 一并定。当前裁决为**不上提**。

### 2.3 裁决三 · 破坏面定性 = 半破坏（09-P3-1a §8 #4）

| 破坏路径 | 性质 | 缓解 |
| --- | --- | --- |
| **编译破坏**：外部直接实现 `api.event.IntegrationEvent` 且未实现 `getArId()/getVersion()` 的用户代码，合并后因继承新抽象父接口而编译失败 | 半破坏 | `IntegrationEvent` 提供 `default ...{return null;}`（§2.2），外部代码无需改动即可编译（语义 null = 非聚合集成事件）。本仓 + example 内 0 个此类业务实现 |
| **投影链静默变化（N1）**：`DomainEvent.class.isAssignableFrom(集成事件)` 合并后变 `true` → `DomainProjectionRegistrar` 误把集成事件纳入领域投影 | 路由变化 | §2.4 #1：`DomainProjectionRegistrar` 加集成事件优先排除；P3-1a-1 特征化测试 + P3-1a-2 N1 回归用例钉死 |
| **handler 链新合法泛型（站点 #6）**：`DomainEventHandler<E extends DomainEvent>` 上界合并后接纳集成事件子类型 → `DomainEventHandler<SomeIntegrationEvent>` 成合法泛型并被 `EventHandlerRegistrar` 自动注册进 domain `EventHandlerInvoker` | 路由变化（未设计行为提前泄漏） | §2.4 #6 + §2.6：注册期 fail-fast + ArchUnit 守卫，**P3-3 单总线前禁止** |

均须迁移说明 + 回归用例钉死（P3-1a-3 产出迁移说明）。

### 2.4 裁决四 · 路由收口范围 = 2 处（09-P3-1a §8 #5）

类型敏感站点 6 处（5 处 `isAssignableFrom/instanceof` + 1 处 `DomainEventHandler<?>` 泛型上界自动注册）+ 4 处 `...EventData` 包装路由（**不受影响**）的完整审计见 [09-P3-1a §2.2/§2.3](../09-execution-plan-p3-1a.md)。本 ADR 固化裁决：

| # | 站点 | 当前判定 | 合并后风险 | 裁决 |
| --- | --- | --- | --- | --- |
| 1 | `orion-spring/.../event/domain/DomainProjectionRegistrar.java:49` | `DomainEvent.class.isAssignableFrom(paramType)` 决定是否注册为领域投影 handler | **N1 误分类**：集成事件 IS-A DomainEvent → 被误纳入领域投影 | **改**：集成事件优先排除 `&& !IntegrationEvent.class.isAssignableFrom(paramType)` |
| 2 | `orion-spring/.../event/integration/TopicRegistry.java:135` | `core.IntegrationEvent.class.isAssignableFrom(clazz)` 决定能否写 `topicToClass` | 判的是 **core** 层级（非 api），合并 api 层级不改 core 继承 → 行为不变 | **不改**（审计确认无回归） |
| 3 | `TopicRegistry.java:175` | 同 #2（`registerTopicClass()`） | 同 #2 | **不改** |
| 4 | `TopicRegistry.java:233` | `instance instanceof api.IntegrationEvent` → 取 `getTopic()` | 集成事件仍 IS-A IntegrationEvent，判定不变 | **不改** |
| 5 | `orion-event-bus-redis/.../RedisEventBus.java:122/141` | `api.IntegrationEvent.class.isAssignableFrom(payloadClass)` 决定走 resolver | 集成事件仍匹配 IntegrationEvent；领域事件不匹配 → 行为不变 | **不改**（领域事件本就不发 Redis stream，发布模型不动） |
| 6 | `orion-spring-boot-starter-core/.../CoreEventConfig.java:105/133`（`EventHandlerRegistrar`）经 `EventHandlerInvoker.registerHandler` + `DomainEventHandlerTypeResolver` | `List<DomainEventHandler<?>>` 全量注册进 domain invoker，事件类型 = 泛型上界 `DomainEvent` | **新破坏**：`DomainEventHandler<集成事件子类型>` 合并后成合法泛型 → 被静默注册进 domain handler 链（P3-3 前未设计的行为） | **改**：注册期 fail-fast + ArchUnit 守卫（§2.6） |

> **4 处 `...EventData` 包装路由**（`OutboxEvent`、`CompensationExecutor`、`EventPublisherListener`、`AsyncEventProcessingStrategy`）均路由于 `DomainEventData` / `IntegrationEventData` **包装类型**，包装类仍是 sibling、不随事件接口父子合并而变。**零改动**。

### 2.5 裁决五 · converter 降级（09-P3-1a §8 #6）

`IntegrationEventConverter` / `IntegrationEventConversionManager` 标 `@Deprecated`（0 实现，安全降级为可选）；`CoreEventConfig` 内其装配保留但加 deprecation 注释，**不删**（兼容期一个大版本）。`ExternalContractFilter` 真正落地（converter「类型必经」→「外部 schema≠内部才插入」）随阶段三 P3-3，本步骤仅做 `@Deprecated` 降级。

### 2.6 裁决六 · handler 链边界（评审 P1 / 09-P3-1a §8 #9）

类型合并后 `DomainEventHandler<E extends DomainEvent>`（[`DomainEventHandler.java`](../../../orion-event-core/src/main/java/com/orion/event/core/domain/DomainEventHandler.java)）上界接纳集成事件子类型，`DomainEventHandler<集成事件>` 成合法泛型并被 `EventHandlerRegistrar`（[`CoreEventConfig.java:105/133`](../../../orion-spring-boot-starter-core/src/main/java/com/orion/starter/autoconfigure/CoreEventConfig.java)，`List<DomainEventHandler<?>>` 注入 → `eventHandlerInvoker::registerHandler`）**自动注册进 domain `EventHandlerInvoker`**。

**裁决：P3-3 单总线前禁止 `DomainEventHandler<集成事件子类型>`**——P3-1a-2 补：

1. **注册期 fail-fast**：`DomainEventHandlerTypeResolver`（或 `EventHandlerInvoker.registerHandler`）解析出的事件类型若 `IS-A api.IntegrationEvent`，抛 `IllegalStateException`（明确指引「集成事件请用 `IntegrationHandler`；统一 handler 入口属 P3-3」）。
2. **ArchUnit 守卫**（本仓 import 包范围）：禁止 `DomainEventHandler<T>` 的 `T` 为 `IntegrationEvent` 子类型。

**理由**：「集成事件经领域 handler 链处理」是 P3-3 单一 `EventBus.publish(E)` + 统一 handler 入口的语义，不应作为类型合并的**静默副作用**提前泄漏（当前集成事件经 `IntegrationEventData` 走 `IntegrationEventHandlerInvoker`，domain 链注册此类 handler 要么是死注册、要么 P3-3 后行为突变——两者都是 footgun）。**集成事件 handler 维持 `IntegrationHandler`**。

> 若评审认为应提前开放，则需改写为「新可用行为」并补文档，**不再**声明「领域处理链不纳入集成事件」。当前裁决为**禁止**。

---

## 3. 范围红线（本步骤边界 · 09-P3-1a §1）

**明确不做**（本步骤边界）：

- 单一 `EventBus.publish(E)` 入口、`DeliveryRouter` 扇出、`channel` 列迁移（`V2_0_0_054`）、`OutboxEventService` 状态机键 `(eventId, channel)` 扩展、`DomainEventBatchProcessor` 双产物收敛、LocalFirst 双投递（全部门禁后 P3-3/P3-4，[09-P3 §7.2](../09-execution-plan-p3.md)）。
- `ExternalContractFilter` 落地（converter「类型必经」→「外部 schema≠内部才插入」的真正落地随阶段三 P3-3，本步骤仅做 `@Deprecated` 降级）。
- `schemaVersion()` 上提事件契约（本步骤维持 `@RegisteredEvent` 锚点不上提，§2.2）。
- core 抽象基类合并（`core.IntegrationEvent` 维持非 `core.DomainEvent`，§2.1）。

**兼容红线（半破坏边界内的红线）**：

1. 发布模型（双总线 + AFTER_COMMIT）完全不动（[ADR-0001](./0001-event-bus-topology.md) 边界）。
2. `...EventData` 包装路由零改动（§2.4 末段）。
3. converter / manager `@Deprecated` 编译可用、装配不报错（兼容期一个大版本）。
4. `partitionKey` arId→event_id 回退口径维持（集成事件 `getArId()==null` 时不引入 null 污染，[ADR-0003](./0003-event-metadata-window.md) §2.1 + P2-6 口径）。
5. `getTopic()` / `generateTopic()` legacy 路径不动（topic 解析已由 P3-1b 收口）。

**零存储面改动**：合并只动 API 面类型层级，`outbox_event` 表 + 状态机 + `...EventData` 包装 + 发布模型全不动。**0 DB 迁移**（当前 Flyway max = `V2_0_0_053`，`V2_0_0_054` 仍预留给门禁后 P3-3 的 `channel` 列）。

---

## 4. 与 ADR-0002 的关系（回写要点）

本 ADR 接受后，[`ADR-0002`](./0002-unified-event-bus-design.md) 按以下方式回写（**整体仍 Proposed**——破坏性阶段三/四未裁决前不转 Accepted）：

- **§4 阶段一·半破坏部分状态更新**：由「受控步骤待细化（[`09-execution-plan-p3.md`](../09-execution-plan-p3.md) §7.1）」改为「**已细化 → [ADR-0004](./0004-event-type-hierarchy-merge.md) Accepted + [09-P3-1a](../09-execution-plan-p3-1a.md) 4 任务可落地**」。阶段一·additive 部分已由 [ADR-0003](./0003-event-metadata-window.md) 承接（P3-1b 落地）。
- **§1.2 实证回填**：补 2026-06-26 复核——`api.IntegrationEvent` 业务子类 0 个（19 个集成事件全部在测试源）、`IntegrationEventConverter` 实现 0 个、`api.DomainEvent` 业务子类 4 个（Order*）；类型敏感站点 6 处（需改 2 处：#1 `DomainProjectionRegistrar` + #6 `EventHandlerRegistrar`）+ 4 处包装路由（零改动）。
- **§4 阶段三/四 + §5 门禁**：维持 Proposed + 门禁，保留为门禁后里程碑（[09-P3 §7.2](../09-execution-plan-p3.md)），触发信号成立后单独立项细化。
- **§5 门禁前置**：本步骤是阶段三单总线的**前置**（单一 `EventBus.publish(E)` 需统一事件类型），但不必等 §7.2 触发信号、可在窗口期之后择机进行——前提是显式对待破坏面（本 ADR §2.3）。

---

## 5. 与现有文档的关系（同步要点）

| 文档 | 同步点 |
| --- | --- |
| [`03-abstractions.md`](../03-abstractions.md) §1 | 父子签名（`IntegrationEvent extends DomainEvent`）标注「**已合并实际层级 `getArId/getVersion`，`IntegrationEvent` 以 `default ...{return null;}` 兜底（语义 null=非聚合集成事件）；`schemaVersion()` 维持 `@RegisteredEvent` 锚点不上提**」。原「延后到受控步骤，本期不动类型层级」标注更新为「受控步骤已立项 → [ADR-0004](./0004-event-type-hierarchy-merge.md) Accepted」。 |
| [`10-event-model-comparison.md`](../10-event-model-comparison.md) §7.4.6 | 步骤 1「单一事件类型」半破坏半边标注「**已立项落地中 → [ADR-0004](./0004-event-type-hierarchy-merge.md) Accepted + [09-P3-1a](../09-execution-plan-p3-1a.md) 4 任务**」。 |
| [`09-execution-plan-p3.md`](../09-execution-plan-p3.md) §7.1 | 顶部「已细化 → [`09-execution-plan-p3-1a.md`](../09-execution-plan-p3-1a.md)」指针已由计划草稿 commit 挂接；本 ADR 接受后补「ADR-0004 Accepted」状态。 |
| [`../../project-refactor-plan.md`](../../project-refactor-plan.md) §1 | 导航行 `09-P3-1a` 已由计划草稿 commit 挂接；本 ADR 接受后更新链接描述为「受控类型合并 + ADR-0004 Accepted」。 |

---

## 6. 后续任务冻结

本 ADR 接受后，以下任务的**范围基线**冻结：

- **P3-1a-0**（本 ADR + 回写）：已完成。
- **P3-1a-1**（前置路由审计 + 特征化测试）：在合并之前，为 §2.4 的 6 处类型敏感站点 + 4 处包装路由补**特征化测试**（characterization tests），钉死「当前（sibling 态）的分类行为」，使 P3-1a-2 合并后能以「行为不变（除 #1/#6 按裁决变化）」为绿线判据。审计落 [`../acceptance/p3-1a-1-routing-audit.md`](../acceptance/p3-1a-1-routing-audit.md)，含「合并后预期分类表」。
- **P3-1a-2**（类型合并 + `default` 兜底 + `DomainProjectionRegistrar` 路由收口 + handler 链 fail-fast + ArchUnit）：按 §2.1（只合 api 不合 core）/ §2.2（合并实际层级 + default 兜底）/ §2.4（路由收口 2 处）/ §2.6（handler 链守卫）落地，验收 9 项（[09-P3-1a §P3-1a-2](../09-execution-plan-p3-1a.md)）。
- **P3-1a-3**（converter 降级 + 回归 IT + 套件门禁）：按 §2.5（converter `@Deprecated`）落地，全链路回归 + P0-9/P2-9 套件连跑 5 次零 flaky + 产出迁移说明，验收 5 项。

任务实施中若发现「现有架构表达不出需求」，应先回写本 ADR 或 [`ADR-0002`](./0002-unified-event-bus-design.md)，**不得**绕过 ADR 层硬塞实现。

---

## 7. 性能基线（非阻塞裁决，09-P3-1a §8 #11）

本步骤纯类型层级改动、不引入运行期开销；AFTER_COMMIT < 50ms 的**权威 benchmark harness 仍是延后项**（[P0-9 §已知遗留 1](../acceptance/p0-9-fault-injection-it-suite.md)：需完整 CommandBus 管道 + 独立 harness），归 2.0-GA 收尾建立。本步骤仅做**非阻塞人工冒烟**（现有 IT 运行时长无明显回归即可），**不**把 50ms 作为绿线、**不**新建基准设施。

---

## 8. Refs

- 上游裁决：[ADR-0001](./0001-event-bus-topology.md)（双总线边界冻结，本步骤不推翻发布模型）· [ADR-0002](./0002-unified-event-bus-design.md)（统一事件总线设计，整体仍 Proposed——本步骤承接其 §4 阶段一·半破坏部分）· [ADR-0003](./0003-event-metadata-window.md)（窗口期 additive 决策，本步骤承其后）
- 驱动任务：[`../09-execution-plan-p3-1a.md`](../09-execution-plan-p3-1a.md) §P3-1a-0 / -1 / -2 / -3
- 受控步骤定性：[`../09-execution-plan-p3.md`](../09-execution-plan-p3.md) §7.1 / §8 #12（前置审计义务）
- 父子签名：[`../03-abstractions.md`](../03-abstractions.md) §1
- 落地顺序：[`../10-event-model-comparison.md`](../10-event-model-comparison.md) §7.4.6
- 默认值红线 + partitionKey 回退口径：[ADR-0003](./0003-event-metadata-window.md) §2.1 + [P2-6](../acceptance/p2-6-outbox-stream-meta.md) `stream_id` 派生
- schemaVersion 锚点：[ADR-0003](./0003-event-metadata-window.md) §2.3 + [09-P3 §8 #7](../09-execution-plan-p3.md)
- 既有任务基线：[P3-0](../acceptance/p3-0-adr-0003-window-additive.md) / [P3-1b](../acceptance/p3-1b-topic-resolver-publish-path.md) / [P3-2a](../acceptance/p3-2a-published-headers.md) / [P3-2b](../acceptance/p3-2b-contract-validation.md)（窗口期 additive 全 ✅）
- 性能基线延后：[P0-9](../acceptance/p0-9-fault-injection-it-suite.md) §已知遗留 1 · [`../05-roadmap.md`](../05-roadmap.md) §2

## 9. SR-4d 对 P3-1a-3 converter 兼容期的续记（2026-07-29）

§2.5、§4 与 §6 中有关 converter/manager 保留一个大版本的叙述，是 P3-1a-3 已完成时的兼容窗口历史，
不是当前契约。用户后来确认没有任何下游实现或调用这两个类型，SR-4d 因而删除了 converter、manager、
starter 装配与领域事件自动转换分支。

类型层级合并本身仍有效：API IntegrationEvent 仍继承 DomainEvent，现行数据包装改为直接实现 API data
contracts。本次不实现 ExternalContractFilter，也不以空实现、反射或新的 SPI 恢复旧转换行为。若将来确有
外部 schema 映射需求，应在 P3-3 的独立设计中定义其边界、失败语义与迁移方案。
