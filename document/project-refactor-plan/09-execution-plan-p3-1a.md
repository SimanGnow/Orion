# 09-P3-1a · 实施计划（受控半破坏步骤 · `IntegrationEvent extends DomainEvent` 类型合并）

> 上级文档：[`../project-refactor-plan.md`](../project-refactor-plan.md) · 同级：[`09-execution-plan-p3.md`](./09-execution-plan-p3.md)（P3 窗口期 additive 开局）
> 驱动文档：[`adr/0002-unified-event-bus-design.md`](./adr/0002-unified-event-bus-design.md) §4 阶段一（类型收敛·半破坏部分）· [`09-execution-plan-p3.md`](./09-execution-plan-p3.md) §7.1（受控步骤定性）· [`03-abstractions.md`](./03-abstractions.md) §1
> 上游裁决：[`adr/0001-event-bus-topology.md`](./adr/0001-event-bus-topology.md)（双总线边界冻结，本步骤**不推翻**发布模型）· [ADR-0003](./adr/0003-event-metadata-window.md)（窗口期 additive 决策，本步骤承其后）
>
> **状态：已批准（ADR-0004 Accepted，2026-06-28）。** 本文承接 [`09-execution-plan-p3.md`](./09-execution-plan-p3.md) §7.1——把被移出窗口期的「`IntegrationEvent extends DomainEvent` 类型父子合并」单列为**受控半破坏步骤**并细化为可分派任务。批准后：① `09-execution-plan-p3.md` §7.1 顶部补「已细化 → 本文件」指针；② `project-refactor-plan.md` §1 导航补 `09-P3-1a` 行。✅ 均已挂接。裁决基线见 [`adr/0004-event-type-hierarchy-merge.md`](./adr/0004-event-type-hierarchy-merge.md)。
>
> **版本归属**：总线合并 = **2.x 后置主线**（ADR-0002「非 2.0 交付」定位）。本步骤是阶段三「单总线」的**前置**（单一 `EventBus.publish(E)` 需统一事件类型），但**不必等 §7.2 触发信号**，可在窗口期之后**择机进行**——前提是显式对待破坏面。**2.0-GA 仍按双总线收尾发布**——指**单总线合并主线（P3-3/P3-4）不并入 2.0-GA**。
> **2026-06-29 修订（GA 规划阶段裁决）**：本步骤（P3-1a 类型合并）**本身并入 2.0-GA**——纯 API 接口层级、不动双总线发布模型、已落地 `refactor/p*` 链；不并入 2.0-GA 的是单总线扇出（P3-3 per-channel Outbox / P3-4 LocalFirst）。回写依据见 [`09-execution-plan-ga.md`](./09-execution-plan-ga.md) §7 决策 2 + [ADR-0004 §1.1](./adr/0004-event-type-hierarchy-merge.md) 2026-06-29 修订。
>
> **本步骤定性（关键）**：这是 P3 全链路里**第一个非 additive 步骤**。它会破坏「外部直接实现 `api.IntegrationEvent` 的用户代码」的编译，并改变 `isAssignableFrom(DomainEvent)` 的运行期分类。因此与 P3-0/1b/2a/2b 不同——**必须立独立 ADR + 迁移说明 + 前置路由审计**，破坏面缓解后方可落地。

---

## 0. 触发条件确认

| 条件 | 状态 | 依据 |
| --- | --- | --- |
| P3 窗口期 additive 全部完成（P3-0/1b/2a/2b） | ✅ | [`acceptance/README.md`](./acceptance/README.md) P3-0~P3-2b 全 ✅ |
| `TopicResolver` 已接生产点（topic 解析不再绑死构造函数） | ✅ | [`acceptance/p3-1b-topic-resolver-publish-path.md`](./acceptance/p3-1b-topic-resolver-publish-path.md) |
| `@Published` + headers 载体 + 契约校验已落地（opt-in） | ✅ | [`acceptance/p3-2a-published-headers.md`](./acceptance/p3-2a-published-headers.md) / [`acceptance/p3-2b-contract-validation.md`](./acceptance/p3-2b-contract-validation.md) |
| P0-9 + P2-9 套件保持绿（连跑 5 次零 flaky） | ✅ | [`acceptance/p0-9-fault-injection-it-suite.md`](./acceptance/p0-9-fault-injection-it-suite.md) / [`acceptance/p2-9-p2-it-hardening.md`](./acceptance/p2-9-p2-it-hardening.md) |
| 合并窗口仍是最低阻力期 | ✅ | **0 业务 `IntegrationEvent` 子类、0 `IntegrationEventConverter` 实现**（2026-06-26 代码复核确认）；破坏面仅 6 处类型敏感站点（其中 2 处需改：#1 投影排除 + #6 handler fail-fast）+ 0 个外部已知实现者 |

> **窗口实证（2026-06-26 复核）**：
> - `api.IntegrationEvent` 全仓**业务子类 0 个**（19 个集成事件全部在 `orion-integration-test` 测试源）；`IntegrationEventConverter` **实现 0 个**。
> - `api.DomainEvent` 业务子类 4 个（`orion-example` 的 Order* 事件；ADR-0002 §1.2 早期记录的 12 个为更宽口径，不影响「集成侧 0 子类」这一关键阻力指标）。
> - 类型敏感站点 6 处（§2.2 审计清单）：5 处 `isAssignableFrom/instanceof` + 1 处 `DomainEventHandler<?>` 泛型上界自动注册（`EventHandlerRegistrar`）；4 处 `...EventData` 包装路由**不受合并影响**。
> - `generateTopic()` 已 `@Deprecated`（P3-1b 落地）；`getTopic()` 仅作 legacy fallback。
> 一旦业务批量使用集成事件 / converter，迁移成本随用例数线性上涨——当前是合并阻力最低、破坏面最可控的时点。

---

## 1. 本步骤目标与范围

把 `api.event.IntegrationEvent` 从 `DomainEvent` 的 **sibling** 收敛为 **子接口**（`IntegrationEvent extends DomainEvent`），统一事件类型层级，为阶段三「单一 `EventBus.publish(E)` 入口」铺路。**只动类型层级 + 受影响的类型路由**，**不动发布模型**（双总线 + AFTER_COMMIT 维持）、**不动存储面**（同一张 `outbox_event` 表 + 同一状态机，ADR-0002 §1.2 实证存储面早已统一）、**不引入 `DeliveryRouter` / 发布扇出**（那是门禁后 P3-3）。

1. **类型合并 + 编译破坏缓解**：`api.IntegrationEvent extends DomainEvent`；在 `IntegrationEvent` 上补 `default String getArId(){return null;}` / `default Long getVersion(){return null;}`，消除外部直接实现者的编译破坏（语义：`null` 表「非聚合派生的集成事件」）。
2. **类型路由收口（N1）+ handler 边界裁决**：审计并修正按事件类型路由的站点。两类破坏路径：
   - **投影链（isAssignableFrom）**：合并后 `IntegrationEvent IS-A DomainEvent`，`DomainEvent.class.isAssignableFrom(...)` 默认吃进集成事件 → `DomainProjectionRegistrar` 须「集成事件优先排除」。
   - **handler 链（泛型上界自动注册）**：`DomainEventHandler<E extends DomainEvent>`（[`DomainEventHandler.java`](../../orion-event-core/src/main/java/com/orion/event/core/domain/DomainEventHandler.java)）的上界合并后**接纳集成事件子类型**，使 `DomainEventHandler<SomeIntegrationEvent>` 成为合法泛型，并被 `EventHandlerRegistrar`（[`CoreEventConfig.java:105/133`](../../orion-spring-boot-starter-core/src/main/java/com/orion/starter/autoconfigure/CoreEventConfig.java)，`List<DomainEventHandler<?>>` 注入 → `eventHandlerInvoker::registerHandler`）**自动注册进 domain `EventHandlerInvoker`**。**裁决（§8 #9）：P3-3 单总线前禁止 `DomainEventHandler<集成事件子类型>`**——P3-1a-2 补**启动期 fail-fast + ArchUnit 守卫**，不让类型合并悄悄引入「集成事件走领域 handler 链」这一未设计行为（该能力属于 P3-3 单总线语义，本步骤不开）。
3. **converter 降级**：`IntegrationEventConverter` / `IntegrationEventConversionManager` 标 `@Deprecated`（0 实现，安全降级为可选）；`ExternalContractFilter` 真正落地随阶段三，本步骤不做。
4. **迁移说明 + ADR**：立 **ADR-0004**（类型合并决策 Accepted）；产出面向「外部直接实现 `api.IntegrationEvent` 者」的迁移说明（编译破坏 + default 缓解 + 语义）。

**明确不做**（本步骤边界）：单一 `EventBus.publish(E)` 入口、`DeliveryRouter` 扇出、`channel` 列迁移、`OutboxEventService` 状态机键扩展、`DomainEventBatchProcessor` 双产物收敛、LocalFirst 双投递（全部门禁后 P3-3/P3-4，[`09-execution-plan-p3.md`](./09-execution-plan-p3.md) §7.2）。

### 1.1 与 ADR-0002 §4 阶段一的映射

| 本文任务 | ADR-0002 §4 阶段一 | 性质 |
| --- | --- | --- |
| **P3-1a-0** 立 ADR-0004 + 回写 ADR-0002 | —（裁决） | 非编码 |
| **P3-1a-1** 前置路由审计 + 特征化测试 | 类型收敛·破坏前置 | 分析 + 测试（不改产品码） |
| **P3-1a-2** 类型合并 + default 兜底 + 投影/handler 双路径收口 | 类型收敛·核心破坏 | **半破坏** |
| **P3-1a-3** converter 降级 + 回归 IT + 套件门禁 | 类型收敛·收尾 | additive（降级）+ 回归 |

> 收口 ADR-0002 §4 阶段一的**半破坏半边**（additive 半边已由 P3-1b 在窗口期完成）。

---

## 2. 前置审计结论（来自 2026-06-26 代码复核）

> 落地前已对破坏面做一次穿透核实，结论固化于此，作为 P3-1a-1 的审计基线（实施时须用特征化测试再钉死）。

### 2.1 api 事件契约现状

```java
// orion-api/.../event/DomainEvent.java
public interface DomainEvent extends Event {
    String getArId();   // 抽象
    Long getVersion();  // 抽象（聚合版本，≠ schema 版本）
}
// orion-api/.../event/IntegrationEvent.java
public interface IntegrationEvent extends Event {   // ← 本步骤改为 extends DomainEvent
    String getTopic();  // 抽象
}
```

### 2.1.1 合并边界：只合并 API 层级，**不合并 core 抽象基类**（明确口径，防误读）

本步骤**只改 `api.event.IntegrationEvent extends api.event.DomainEvent`**（接口契约层）。**`orion-core` 的两个抽象基类维持 sibling**：

- `core.event.integration.IntegrationEvent`（[`IntegrationEvent.java:24`](../../orion-core/src/main/java/com/orion/core/event/integration/IntegrationEvent.java)）**仍不是** `core.event.DomainEvent`（[`DomainEvent.java:15`](../../orion-core/src/main/java/com/orion/core/event/DomainEvent.java)）的子类——两者各自 `implements` 对应的 api 接口，合并 api 层级**不改变 core 类继承**。
- `IntegrationEventConverter<D extends DomainEvent, I extends IntegrationEvent>` / `IntegrationEventConversionManager` / `DomainEventBatchProcessor` 的泛型与类型边界用的是 **core / api 混合**口径，本步骤**不动 core 抽象基类**故其边界语义不变（converter 仅标 `@Deprecated`，见 P3-1a-3）。

→ 文中「`IntegrationEvent IS-A DomainEvent`」一律指 **api 接口层级**。core sibling 维持的影响（converter/batch 边界不变、core 双基类不收敛）列入 P3-1a-2 验收，避免评审误期望 core 合并。

### 2.2 类型敏感站点审计（6 处 · 受合并影响）

5 处 `isAssignableFrom/instanceof` + 1 处 `DomainEventHandler<?>` 泛型上界自动注册：

| # | 站点 | 当前判定 | 合并后风险 | 处置 |
| --- | --- | --- | --- | --- |
| 1 | `orion-spring/.../event/domain/DomainProjectionRegistrar.java:49` | `DomainEvent.class.isAssignableFrom(paramType)` 决定是否注册为领域投影 handler | **N1 误分类**：集成事件 IS-A DomainEvent → 被误纳入领域投影 | **改**：集成事件优先排除 `&& !IntegrationEvent.class.isAssignableFrom(paramType)` |
| 2 | `orion-spring/.../event/integration/TopicRegistry.java:135` | `core.IntegrationEvent.class.isAssignableFrom(clazz)` 决定能否写 `topicToClass` 映射 | 判的是 **core** 层级（非 api），合并 api 层级不改 core 继承 → 行为不变 | 审计确认无回归即可，**不改** |
| 3 | `TopicRegistry.java:175` | 同上（`registerTopicClass()`） | 同上 | 同上 |
| 4 | `TopicRegistry.java:233` | `instance instanceof api.IntegrationEvent` → 取 `getTopic()` | 集成事件仍 IS-A IntegrationEvent，判定不变 | **不改** |
| 5 | `orion-event-bus-redis/.../RedisEventBus.java:122/141` | `api.IntegrationEvent.class.isAssignableFrom(payloadClass)` 决定走 resolver | 集成事件仍匹配 IntegrationEvent；领域事件不匹配 → 行为不变 | **不改**（领域事件本就不发 Redis stream，发布模型不动） |
| 6 | `orion-spring-boot-starter-core/.../CoreEventConfig.java:105/133`（`EventHandlerRegistrar`）经 `EventHandlerInvoker.registerHandler`（[`EventHandlerInvoker.java:23`](../../orion-event-core/src/main/java/com/orion/event/core/domain/EventHandlerInvoker.java) + `DomainEventHandlerTypeResolver`）| `List<DomainEventHandler<?>>` 全量注册进 domain invoker，事件类型 = 泛型上界 `DomainEvent` | **新破坏**：`DomainEventHandler<集成事件子类型>` 合并后成合法泛型 → 被静默注册进 domain handler 链（P3-3 前未设计的行为） | **改**：注册期 fail-fast（resolved 事件类型 IS-A `api.IntegrationEvent` 即抛）+ ArchUnit 守卫（本仓）；裁决见 §8 #9 |

> **结论**：6 处中**需改 2 处**——#1（`DomainProjectionRegistrar`，N1 投影误分类）与 #6（`EventHandlerRegistrar`，handler 链泛型上界放开）。#2/#3 判 core 层级、#4/#5 判 IntegrationEvent 子类型，均不受 api 父子合并影响、不改。P3-1a-1 须用特征化测试把这 6 处 + 4 处包装路由（§2.3）的「合并前后分类一致」全部钉死，防止漏判。

### 2.3 按 `...EventData` 包装类型路由的 4 处站点（**不受影响**）

`OutboxEvent`（`orion-outbox-jpa/.../entity/OutboxEvent.java:138`）、`CompensationExecutor`（`orion-outbox-core/.../compensator/CompensationExecutor.java:118`）、`EventPublisherListener`（`orion-spring/.../event/EventPublisherListener.java:78`）、`AsyncEventProcessingStrategy`（`orion-core/.../event/process/AsyncEventProcessingStrategy.java:64`）——均路由于 `DomainEventData` / `IntegrationEventData` **包装类型**，包装类仍是 sibling、不随事件接口父子合并而变。**零改动**。

### 2.4 签名口径裁决（N3，归 P3-1a-0）

03 §1 的理想签名是 `DomainEvent { eventType(); int schemaVersion(); }`，**实际**接口是 `getArId(); Long getVersion()`（聚合版本 ≠ schema 版本）。

- **裁决（本文建议，待 P3-1a-0 ADR-0004 固化）**：合并**实际**层级（`getArId/getVersion`），`IntegrationEvent` 以 `default ...{return null;}` 兜底两者。
- **`schemaVersion()` 是否顺势上提事件契约？** **建议否**——保持 P3 既有裁决（[`09-execution-plan-p3.md`](./09-execution-plan-p3.md) §8 #7：`@RegisteredEvent` 维持在 `orion-event-core`、不上提 `orion-api`，schemaVersion 校验锚点 = `@RegisteredEvent.version()`）。上提 `schemaVersion()` 到 api 契约会与该裁决冲突（等于把版本元数据搬进 api），故本步骤**不上提**，维持 `@RegisteredEvent` 锚点。**此为本步骤唯一开放子裁决**，若评审认为应上提，则连带把 P2-③ 锚点从 `@RegisteredEvent` 迁到契约——须在 P3-1a-0 一并定。

---

## 3. 任务清单（4 个 = P3-1a-0 / -1 / -2 / -3 · 范围 / 影响文件 / 验收 / 依赖 / 引用，1-3 天粒度）

> **分支策略（单分支分阶段 commit）**：4 个子任务**共用一个分支 `refactor/p3-1a-type-hierarchy-merge`**，基线 = `refactor/p3-2b-contract-validation` 分支 tip（refactor/p* 链式累加、不并 main）。**按 P3-1a-0 → -1 → -2 → -3 的逻辑顺序分 commit 推进**，因任务严格线性依赖（P3-1a-1 的特征化测试是 P3-1a-2 合并的绿线判据，P3-1a-2 的合并改动须能看到 P3-1a-1 的测试基线）——拆成 4 个独立基线分支会让 -2 看不到 -1 的测试、与依赖图冲突。每个子任务落 commit 即写对应 `acceptance/p3-1a-{编号}-{kebab}.md`。（如需分 PR 评审，则改为 stacked 分支：每个子分支基于前一子任务 tip 继续，而非都基于 p3-2b tip。）

### P3-1a-0 立 ADR-0004（类型合并决策）+ 回写 ADR-0002（ADR，非编码）

- **范围**：新增 **ADR-0004「事件类型层级合并（`IntegrationEvent extends DomainEvent`）」**，状态 **Accepted**，固化本步骤裁决：① 合并实际层级 `getArId/getVersion`，`IntegrationEvent` 以 `default ...{return null;}` 兜底（语义：null = 非聚合派生集成事件）；**只合并 api 接口层级、不合并 core 抽象基类**（§2.1.1 / §8 #10）；② `schemaVersion()` **不上提** api 契约、维持 `@RegisteredEvent` 锚点（§2.4 N3）；③ 破坏面定性 = **半破坏**（编译破坏外部 api 实现者 + 两类路由变化），缓解 = default 方法 + 集成事件优先路由 + handler 链 fail-fast + 迁移说明；④ **路由收口范围 = 2 处：#1 `DomainProjectionRegistrar` 集成事件优先排除 + #6 `EventHandlerRegistrar` handler 链守卫**（§2.2），其中 **#6 裁决：P3-3 单总线前禁止 `DomainEventHandler<集成事件子类型>`**（注册期 fail-fast + ArchUnit，详 §8 #9）；#2~#5 审计确认不改；⑤ converter 降级为可选（`@Deprecated`，0 实现）。**回写 [ADR-0002](./adr/0002-unified-event-bus-design.md)**：§4 阶段一「半破坏类型合并」由「受控步骤待细化」改为「已细化 → 本文件 + ADR-0004」，状态从受控步骤转为 Accepted-可落地；ADR-0002 整体仍 Proposed（阶段三/四未裁决）。回写 03 §1（父子签名标注「已合并实际层级；schemaVersion 维持 `@RegisteredEvent` 锚点」）、10 §7.4.6（步骤 1 半破坏半边落地）。
- **影响文件**：新增 [`adr/0004-event-type-hierarchy-merge.md`](./adr/0004-event-type-hierarchy-merge.md)；改 [`adr/0002-unified-event-bus-design.md`](./adr/0002-unified-event-bus-design.md)（§4 阶段一半破坏部分状态 + §1.2 实证回填）；[`03-abstractions.md`](./03-abstractions.md) §1；[`10-event-model-comparison.md`](./10-event-model-comparison.md) §7.4.6；[`09-execution-plan-p3.md`](./09-execution-plan-p3.md) §7.1（补「已细化 → 本文件」指针）；[`../project-refactor-plan.md`](../project-refactor-plan.md) §1 导航行。
- **验收标准**：①ADR-0004 Accepted，裁决（合并实际层级 + 只合 api 不合 core + schemaVersion 不上提 + **#6 handler 链 P3-3 前禁止** + converter 降级）+ 破坏面缓解写清；②签名口径裁决（合并实际层级、schemaVersion 不上提）明确，开放子裁决若评审反转则连带锚点迁移已注明；③**ADR-0004 固化 #6 裁决**：`DomainEventHandler<集成事件子类型>` 在 P3-3 前禁止（fail-fast + ArchUnit），明确「集成事件 handler 仍用 `IntegrationHandler`」；④ADR-0002 §4 阶段一半破坏部分状态更新、整体仍 Proposed；⑤03/10 口径同步、无悬挂引用；⑥§7.1 + 主导航指针挂接。
- **依赖**：P3 窗口期全部 ✅（已满足）。
- **引用**：ADR-0002 §4 阶段一；ADR-0003；[`09-execution-plan-p3.md`](./09-execution-plan-p3.md) §7.1 / §8 #7 / #12；03 §1。

### P3-1a-1 前置路由审计 + 特征化测试（钉死合并前分类）

- **范围**：**在合并之前**，为 §2.2 的 6 处类型敏感站点 + §2.3 的 4 处包装路由补**特征化测试**（characterization tests），钉死「当前（sibling 态）的分类行为」，使 P3-1a-2 合并后能以「行为不变（除 #1/#6 按裁决变化）」为绿线判据。审计并记录：① `DomainProjectionRegistrar` 在 sibling 态下集成事件**不**被注册为领域投影（合并后须保持此结论）；② `TopicRegistry` #2/#3/#4 三处对 core / api IntegrationEvent 的判定快照；③ `RedisEventBus` #5 的 resolver-vs-fallback 分流快照；④ **#6 handler 链**：sibling 态下 `DomainEventHandler<集成事件>` **本就不是合法泛型**（编译期不可写）——记录「合并后该泛型变合法、须由 fail-fast + ArchUnit 禁止」的预期，并备一个**仅在合并分支启用**的负向用例骨架（验证注册期抛错）。**不改产品码**——纯测试 + 审计文档。审计落 `acceptance/p3-1a-1-routing-audit.md`，含「合并后预期分类表」（#2/#3/#4/#5 + 4 处包装路由应不变；#1 应新增集成排除；#6 应 fail-fast 禁止）。
- **影响文件**：`orion-integration-test`（新增 `arch` / `event` 下特征化测试：`DomainProjectionRegistrarClassificationTest`、`EventTypeRoutingCharacterizationTest`，覆盖 5 站点 + 4 包装路由；#6 的负向用例骨架待 P3-1a-2 启用；用现有 example/IT 的领域事件 + 集成事件作样本）；`acceptance/p3-1a-1-routing-audit.md`（审计记录 + 合并后预期分类表 + handler 边界裁决依据）。
- **验收标准**：①6 处站点（#6 记为「sibling 态不可写、合并后禁止」）+ 4 处包装路由的 sibling-态分类被测试/审计钉死；②审计文档列出「合并后预期分类表」，明确需改 2 处（#1 排除集成、#6 fail-fast 禁止）、其余应行为不变；③特征化测试**当前**（sibling 态）全绿，作为 P3-1a-2 的回归基线；④并入既有 IT 套件不引入 flaky。
- **依赖**：P3-1a-0。
- **引用**：§2.2 / §2.3 审计结论；[`09-execution-plan-p3.md`](./09-execution-plan-p3.md) §8 #12（前置审计义务）；ADR-0004。

### P3-1a-2 类型合并 + `default` 兜底 + `DomainProjectionRegistrar` 路由收口

- **范围**：① `api.IntegrationEvent extends DomainEvent`；在 `IntegrationEvent` 补 `default String getArId(){return null;}` / `default Long getVersion(){return null;}`（消编译破坏，语义 null=非聚合集成事件）。**只合并 api 接口层级，不动 core 抽象基类**（`core.IntegrationEvent` 维持非 `core.DomainEvent`，§2.1.1）。② **`DomainProjectionRegistrar:49`** 加集成事件优先排除（`DomainEvent.class.isAssignableFrom(paramType) && !IntegrationEvent.class.isAssignableFrom(paramType)`），确保集成事件不被误注册为领域投影（N1，站点 #1）。③ **handler 链守卫（站点 #6，裁决 §8 #9）**：在 `EventHandlerInvoker.registerHandler` / `EventHandlerRegistrar` 注册期加 **fail-fast**——`DomainEventHandlerTypeResolver` 解析出的事件类型若 `IS-A api.IntegrationEvent`，抛 `IllegalStateException`（明确指引「集成事件请用 `IntegrationHandler`；统一 handler 入口属 P3-3」）；并补 **ArchUnit 规则**（本仓 import 包范围）：禁止 `DomainEventHandler<T>` 的 `T` 为 `IntegrationEvent` 子类型。④ §2.2 #2~#5 经 P3-1a-1 审计确认**不改**——若特征化测试在合并后变红，说明审计漏判，回退补救。⑤ `orion-core` 的 `IntegrationEvent` 抽象基类无需重声明 `getArId/getVersion`（继承 api default 即可；若已有 `@Getter` 字段冲突则显式实现返回 null）。⑥ **`partitionKey` 语义复核**：合并后集成事件 `getArId()` 返回 null，P3-2a 的「`arId`→`event_id` 回退」口径仍成立、不引入 null 污染（IT 回归确认）。⑦ ArchUnit：`orion-api` 纯度不破（仍仅 JDK + jakarta.validation）；P1-1/P1-9 边界规则不被破坏。**保持同步签名、零 Reactor。不动发布模型、不动 `...EventData` 包装路由。**
- **影响文件**：`orion-api`（`event/IntegrationEvent.java` 改 `extends DomainEvent` + 两个 `default` 方法）；`orion-spring`（`event/domain/DomainProjectionRegistrar.java:49` 集成事件排除）；`orion-event-core`（`domain/EventHandlerInvoker.java` 或 `DomainEventHandlerTypeResolver` 注册期 fail-fast：集成事件子类型拒绝）；`orion-spring-boot-starter-core`（`CoreEventConfig.EventHandlerRegistrar` 若守卫落在装配侧则在此）；`orion-core`（`event/integration/IntegrationEvent.java` 抽象基类，确认继承/实现 `getArId/getVersion` 无冲突，必要时显式返回 null）；`orion-integration-test`（P3-1a-1 特征化测试合并后转为「行为不变」断言；新增 N1 误分类回归用例：集成事件**不**进领域投影；#6 负向用例启用：`DomainEventHandler<集成事件>` 注册期 fail-fast + ArchUnit 守卫）。
- **验收标准**：①`IntegrationEvent IS-A DomainEvent`（**api 接口层级**）编译通过；外部「直接实现 `api.IntegrationEvent` 且不实现 getArId/getVersion」的样例类**仍能编译**（default 兜底，新增样例验证）；②`DomainProjectionRegistrar` 合并后集成事件**不**被注册为领域投影（N1 回归用例，站点 #1）；③**`DomainEventHandler<集成事件子类型>` 在注册期 fail-fast，且 ArchUnit 构建期拒绝**（站点 #6，裁决 §8 #9）；④P3-1a-1 的 6 站点特征化测试合并后**维持预期分类**（#2/#3/#4/#5 + 4 包装路由不变；#1 新增排除；#6 禁止）；⑤**core 抽象基类维持 sibling**——`core.IntegrationEvent` 仍非 `core.DomainEvent`，converter/batch processor 类型边界语义不变（编译 + 现有用例回归）；⑥集成事件 `getArId()==null` 时 `partitionKey` 回退 `event_id`（P3-2a 口径，IT 回归）；⑦发布模型行为不变（双总线 + AFTER_COMMIT IT 回归）；⑧`orion-api` 纯度 + P1-1/P1-9 ArchUnit/enforcer 全绿；⑨P0-9 + P2-9 套件全绿。
- **依赖**：P3-1a-1。
- **引用**：ADR-0004；ADR-0002 §4 阶段一；§2.1.1（只合 api 不合 core）/ §2.2 #1（N1）/ #6（handler 守卫）/ §2.4（N3）；P3-2a（partitionKey 回退口径）；03 §1。

### P3-1a-3 `IntegrationEventConverter` 降级 + 回归 IT + 套件门禁

- **范围**：① `IntegrationEventConverter` / `IntegrationEventConversionManager` 标 `@Deprecated`（0 实现，安全；javadoc 注明「类型必经转换 → 阶段三 `ExternalContractFilter` 降为可选，仅外部 schema≠内部时插入」）；`CoreEventConfig` 内其装配保留但加 deprecation 注释，**不删**（兼容期一个大版本）。② 端到端回归：保存聚合 → outbox → AFTER_COMMIT → 领域事件本地投递 + 集成事件 Redis 发布，全链路语义与合并前一致（合并未改发布模型）。③ 并入 P0-9 + P2-9 套件**连跑 5 次零 flaky**。④ 产出迁移说明（面向外部直接实现 `api.IntegrationEvent` 者：编译破坏点 + default 缓解 + 「集成事件 getArId/getVersion 默认 null」语义 + 是否需显式实现的判断）。
- **影响文件**：`orion-core`（`event/integration/IntegrationEventConverter.java` + `IntegrationEventConversionManager.java` 标 `@Deprecated` + javadoc；`config/CoreEventConfig.java` 装配处 deprecation 注释）；`orion-integration-test`（合并后全链路回归 IT，复用既有 Order 链路 + 集成事件样本）；`acceptance/p3-1a-3-converter-deprecation.md`（验收 + 迁移说明，或单列 `migration/integration-event-merge.md`）。
- **验收标准**：①converter / manager 标 `@Deprecated`，编译可用、装配不报错（兼容）；②全链路回归 IT 绿——领域事件本地投递 + 集成事件 Redis 发布语义与合并前一致；③P0-9 + P2-9 + P3-1a 新增 IT 连跑 5 次零 flaky；④**性能基线（非阻塞）**：本步骤为纯类型层级改动、不触发额外运行期开销，性能不在阻塞门禁内——AFTER_COMMIT < 50ms 的**权威 benchmark harness 仍是延后项**（P0-9 §已知遗留 1 标注「需完整 CommandBus 管道 + 独立 harness」，归 2.0-GA 收尾建立）；本任务仅做**非阻塞人工冒烟**（现有 IT 运行时长无明显回归即可），不新建基准设施、不把 50ms 作为绿线判据；⑤迁移说明覆盖编译破坏点 + default 缓解 + 语义，外部实现者可据此评估升级动作。
- **依赖**：P3-1a-2。
- **引用**：ADR-0002 §2.6（converter 降级）；ADR-0004；ADR-0001（发布模型边界不动）；05 §2（性能基线）；P0-9 / P2-9 套件。

---

## 4. 任务依赖与并行机会

```mermaid
flowchart TD
    P0[P3-1a-0 立 ADR-0004 + 回写 ADR-0002]
    P1[P3-1a-1 前置路由审计 + 特征化测试]
    P2[P3-1a-2 类型合并 + default 兜底 + DomainProjectionRegistrar 收口]
    P3[P3-1a-3 converter 降级 + 回归 IT + 套件门禁]

    P0 --> P1
    P1 --> P2
    P2 --> P3
```

**严格线性链**：审计必须先于合并（特征化测试是合并的绿线判据），converter 降级 + 全链路回归在合并后。
**关键路径**：`P3-1a-0 → P3-1a-1 → P3-1a-2 → P3-1a-3`。
**有限并行**：P3-1a-3 的迁移说明可与 P3-1a-2 并行起草；ADR-0004 的破坏面章节可在 P3-1a-1 审计产出后回填确证。

---

## 5. 数据迁移与兼容

> **本步骤零 Flyway 迁移、零 DB schema 变更、零存储面改动**——存储层（同一张 `outbox_event` 表 + 同一状态机）早已统一（ADR-0002 §1.2），本步骤只合并 **API 面类型层级**。

- 当前 Flyway max = `V2_0_0_053`，**本步骤不创建新脚本**；`V2_0_0_054` 仍预留给门禁后 P3-3 的 `channel` 列。
- **半破坏面（本步骤的破坏所在，须显式对待）**：
  1. **编译破坏**：外部直接实现 `api.event.IntegrationEvent` 且未实现 `getArId()/getVersion()` 的用户代码，合并后因继承新抽象父接口而**编译失败**——**缓解**：`IntegrationEvent` 提供 `default ...{return null;}`，外部代码**无需改动即可编译**（语义 null = 非聚合集成事件）。本仓 + example 内 0 个此类业务实现，破坏面集中在「外部下游业务仓的直接实现者」。
  2. **投影链静默变化（N1）**：`DomainEvent.class.isAssignableFrom(集成事件)` 合并后变 `true`——**缓解**：`DomainProjectionRegistrar` 加集成事件优先排除（P3-1a-2 ②，站点 #1），N1 回归用例钉死。
  3. **handler 链新合法泛型（站点 #6）**：`DomainEventHandler<集成事件>` 合并后变合法并被自动注册——**裁决禁止**（§8 #9）：P3-1a-2 加注册期 fail-fast + ArchUnit；P3-3 单总线前不开放该行为。迁移说明须告知「集成事件 handler 仍用 `IntegrationHandler`」。
- **兼容红线（半破坏边界内的红线）**：① 发布模型（双总线 + AFTER_COMMIT）完全不动；② `...EventData` 包装路由零改动；③ converter / manager `@Deprecated` 编译可用、装配不报错（兼容期一个大版本）；④ `partitionKey` arId→event_id 回退口径维持（集成事件 getArId=null 不引入 null 污染）；⑤ `getTopic()` / `generateTopic()` legacy 路径不动（topic 解析已由 P3-1b 收口）。

---

## 6. 本步骤验收门禁

| 检查项 | 要求 |
| --- | --- |
| 测试通过 | P0-9 + P2-9 套件 + P3-1a 新增特征化/回归 IT 全绿；连跑 5 次零 flaky |
| 类型合并生效 | `IntegrationEvent IS-A DomainEvent` 编译通过；外部「未实现 getArId/getVersion 的直接实现者」样例仍编译（default 兜底验证） |
| N1 路由收口（投影链） | 集成事件**不**被 `DomainProjectionRegistrar` 误纳入领域投影（专项回归用例，站点 #1）；#2/#3/#4/#5 行为不变（特征化测试） |
| handler 链守卫（裁决 §8 #9） | `DomainEventHandler<集成事件子类型>` 注册期 fail-fast + ArchUnit 构建期拒绝（站点 #6）；P3-3 前不开放「集成事件走领域 handler 链」 |
| 合并边界 | **只合 api 接口层级**；`core.IntegrationEvent` 维持非 `core.DomainEvent`，converter/batch 边界语义不变（§2.1.1） |
| 发布模型不变 | 双总线 + AFTER_COMMIT 全链路 IT 回归绿；`...EventData` 包装路由零改动 |
| 依赖方向 | `orion-api` 纯度（仅 JDK + jakarta.validation）；P1-1 / P1-9 ArchUnit + enforcer 不被破坏；`orion-event-core` 零 Spring / 零 Reactor |
| 性能基线（非阻塞） | 本步骤纯类型层级改动、不引入运行期开销；现有 IT 运行时长无明显回归即可。AFTER_COMMIT < 50ms 权威 benchmark 仍延后（P0-9 §已知遗留 1），归 2.0-GA 收尾，**不作本步骤绿线** |
| 范围红线 | **0 DB 迁移**；不引入单总线 / `DeliveryRouter` / `channel` 列 / 状态机键扩展；不动 `DomainEventBatchProcessor` 双产物逻辑 |
| 破坏面已对待 | ADR-0004 Accepted；迁移说明产出（编译破坏 + default 缓解 + 语义）；converter `@Deprecated` |
| 文档同步 | 改动 03 / 10 / ADR 须同 PR 更新；每任务落 commit 即写 `acceptance/p3-1a-x-*.md` + 更新索引 |

---

## 7. 不在本步骤范围

- **门禁后里程碑（ADR-0002 §4 阶段三/四，破坏性，待触发）**：单总线 `EventBus.publish(E)` 单入口 + `DeliveryRouter` 扇出 + `channel` 列迁移（`V2_0_0_054`）+ `OutboxEventService` 状态机键 `(eventId, channel)` 扩展 + `DomainEventBatchProcessor` 双产物收敛（P3-3）；LocalFirst + 双层去重（P3-4）。维持 ADR-0002 §5 门禁，触发信号（第二个 broker / 大量本地+对外双发 / Schema 演进压力 / 微服务化，10 §7.3）成立后单独立项。详见 [`09-execution-plan-p3.md`](./09-execution-plan-p3.md) §7.2。
- **`ExternalContractFilter` 落地**：converter「类型必经」→「外部 schema≠内部才插入」的真正落地随阶段三 P3-3，本步骤仅做 `@Deprecated` 降级。
- **`schemaVersion()` 上提事件契约**：本步骤维持 `@RegisteredEvent` 锚点不上提（§2.4）；若未来有强诉求另行立项。
- **2.0-GA 收尾**（性能基线测试、迁移指南、配置参考、对外发布 2.0-GA 双总线）：独立里程碑，不并入本文件，见 [`05-roadmap.md`](./05-roadmap.md) §1 + [`09-execution-plan.md`](./09-execution-plan.md) Chunk 3。

---

## 8. 决策记录

1. **P3-1a = ADR-0002 §4 阶段一·半破坏类型合并**，从 [`09-execution-plan-p3.md`](./09-execution-plan-p3.md) §7.1 受控步骤细化为可分派任务。**单列 ADR-0004 Accepted**（区别于窗口期 additive 的 ADR-0003）。（承 §7.1 定性）
2. **版本归属 = 2.x 后置**，是阶段三单总线的前置，但不必等 §7.2 触发信号、可窗口期后择机进行。2.0-GA 仍按双总线发布、本步骤不并入。
3. **签名口径（N3）= 合并实际层级 `getArId/getVersion`**，`IntegrationEvent` 以 `default ...{return null;}` 兜底；**`schemaVersion()` 不上提 api 契约、维持 `@RegisteredEvent` 锚点**（承 P3 §8 #7 不把版本元数据上提 api 的裁决）。此为本步骤唯一开放子裁决，评审反转则连带迁移 P2-③ 锚点——P3-1a-0 一并定。
4. **破坏面定性 = 半破坏**：① 编译破坏外部 api 实现者（default 缓解）；② 两类路由变化——投影链 `isAssignableFrom(DomainEvent)` 把集成事件吸进来（站点 #1 `DomainProjectionRegistrar`，集成事件优先排除缓解）+ handler 链 `DomainEventHandler<集成事件>` 变合法泛型（站点 #6 `EventHandlerRegistrar`，注册期 fail-fast + ArchUnit 禁止，裁决 #9）。均须迁移说明 + 回归用例钉死。
5. **路由收口范围 = 2 处（§2.2 #1 + #6）**。#1 `DomainProjectionRegistrar`（投影链 N1 误分类）加集成事件优先排除；#6 `EventHandlerRegistrar` handler 链（裁决 #9）加注册期 fail-fast + ArchUnit。审计确认 #2/#3（TopicRegistry 判 core 层级）、#4（判 IntegrationEvent 子类型）、#5（RedisEventBus 判 IntegrationEvent 子类型）均不受 api 父子合并影响、**不改**；4 处 `...EventData` 包装路由（§2.3）天然不受影响。特征化测试（P3-1a-1）钉死全部 6 处类型敏感站点 + 4 处包装路由（共 10 处）分类。
6. **converter 降级 = `@Deprecated` 保留装配**（0 实现，安全），兼容期一个大版本；`ExternalContractFilter` 真正落地随阶段三 P3-3。
7. **零存储面改动**：合并只动 API 面类型层级，`outbox_event` 表 + 状态机 + `...EventData` 包装 + 发布模型（双总线 + AFTER_COMMIT，ADR-0001 边界）全不动。0 DB 迁移。
8. **分支策略 = 单分支 `refactor/p3-1a-type-hierarchy-merge` 分阶段 commit**（基线 = `refactor/p3-2b-contract-validation` tip，refactor/p* 链式累加、不并 main）。因 4 任务严格线性依赖（-1 测试是 -2 合并的绿线判据），不拆 4 个独立基线分支——否则 -2 看不到 -1 测试、与依赖图冲突。每子任务落 commit 即写 `acceptance/p3-1a-{编号}-*.md`。需分 PR 评审时改 stacked（每子分支基于前一子任务 tip）。
9. **handler 链边界裁决（评审 P1，本轮新增）**：类型合并后 `DomainEventHandler<E extends DomainEvent>` 上界接纳集成事件子类型，`DomainEventHandler<集成事件>` 成合法泛型并被 `EventHandlerRegistrar`（`CoreEventConfig:105/133`）自动注册进 domain `EventHandlerInvoker`。**裁决：P3-3 单总线前禁止**——P3-1a-2 加注册期 fail-fast（resolved 事件类型 IS-A `api.IntegrationEvent` 即抛）+ ArchUnit 守卫（本仓）。理由：「集成事件经领域 handler 链处理」是 P3-3 单一 `EventBus.publish(E)` + 统一 handler 入口的语义，不应作为类型合并的**静默副作用**提前泄漏（当前集成事件经 `IntegrationEventData` 走 `IntegrationEventHandlerInvoker`，domain 链注册此类 handler 要么是死注册、要么 P3-3 后行为突变——两者都是 footgun）。集成事件 handler 维持 `IntegrationHandler`。若评审认为应提前开放，则需在 P3-1a-0 改写为「新可用行为」并补文档，**不再**声明「领域处理链不纳入集成事件」。
10. **合并边界裁决（评审 P2，本轮新增）= 只合并 api 接口层级、不合并 core 抽象基类**（§2.1.1）。`core.IntegrationEvent` 维持非 `core.DomainEvent`；`IntegrationEventConverter` / `IntegrationEventConversionManager` / `DomainEventBatchProcessor` 的 core/api 混合类型边界语义不变。文中「`IntegrationEvent IS-A DomainEvent`」专指 api 接口层级。core sibling 维持的影响列入 P3-1a-2 验收⑤。
11. **性能基线非阻塞裁决（评审 P2，本轮新增）**：本步骤纯类型层级改动、不引入运行期开销；AFTER_COMMIT < 50ms 的权威 benchmark harness 仍是延后项（P0-9 §已知遗留 1：需完整 CommandBus 管道 + 独立 harness），归 2.0-GA 收尾建立。本步骤仅做非阻塞人工冒烟（IT 运行时长无明显回归），**不**把 50ms 作为绿线、**不**新建基准设施。
