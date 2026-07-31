# 10 · 领域事件 vs 集成事件 — 三家对比与 Orion 取舍

> **当前裁决（2026-07-31）**：[ADR-0008](./adr/0008-unified-event-model-and-bus.md) 已接受路径 B
> 的加强版并进入 2.3 U 线：终态只有 `DomainEvent + @Published`、单一事务内 EventBus 与 per-channel
> Outbox；`IntegrationEvent` 家族在 U5 删除。下文 §1～§7 保留 2.0 决策过程和方案比较，不再是当前待选项。

> 上级文档：[`../project-refactor-plan.md`](../project-refactor-plan.md)
> 相关：[`01-references.md`](./01-references.md) · [`02-architecture.md`](./02-architecture.md) · [`03-abstractions.md`](./03-abstractions.md) §1 · [`08-future-evolution.md`](./08-future-evolution.md)

> 决策记录：Orion **是否需要把 `DomainEvent` 与 `IntegrationEvent` 维持为两个独立顶层概念**？
> 本文档对比 Wow、eventuate-tram-core 与 Orion 的三种立场，给出「**2.0 保持现状 / P2 顺势再审视**」的推荐路径，作为后续立项依据。

---

## 1. 问题背景

Orion 自 1.x 起在 `orion-core` 同时定义了两个事件顶层类型：

- `com.orion.core.event.DomainEvent`（[`DomainEvent.java`](../../orion-core/src/main/java/com/orion/core/event/DomainEvent.java)）—— 携带 `arId` / `version`，与聚合根强绑定
- `com.orion.core.event.integration.IntegrationEvent`（[`IntegrationEvent.java`](../../orion-core/src/main/java/com/orion/core/event/integration/IntegrationEvent.java)）—— 携带 `topic`，准备跨进程 / 跨服务发布

两者各自配套独立总线 —— [`EventBus`](../../orion-event-core/src/main/java/com/orion/event/bus/EventBus.java) 顶层即分流：

```java
public interface EventBus {
    DomainEventBus domain();
    IntegrationEventBus integration();
}
```

`DomainEventBus` 仅做进程内 invoker 派发，`IntegrationEventBus` 走 Outbox + Redis Stream。

这套"双通道"设计是否还有必要保留？参考 **Wow**（CQRS+ES 框架）和 **eventuate-tram-core**（微服务消息框架）会得到两个相反答案。

---

## 2. 三家立场速览

| 项目 | 顶层事件抽象 | 跨聚合 / 跨服务怎么走 | 哲学 |
| --- | --- | --- | --- |
| **Wow** | 仅有 `DomainEvent` | 同一抽象 + 三形态 Bus：`LocalDomainEventBus` / `DistributedDomainEventBus` / `LocalFirstDomainEventBus` | 一套抽象，传输形态可插拔 |
| **eventuate-tram** | 仅有 `DomainEvent`（空标记接口） | 所有事件经 `MessageProducer.send()` → Outbox → Broker，**根本无本地通道** | 跨服务即默认；事件就是要传出去的 |
| **Orion** | 兄弟关系：`DomainEvent` ∥ `IntegrationEvent`，皆 `implements Event` | 显式两通道：DomainEvent 走进程内 invoker；IntegrationEvent 走 Outbox + Redis Stream | 强类型区分"内部业务事实"与"对外契约" |

---

## 3. 三家具体设计

### 3.1 Wow：统一 DomainEvent + 多形态 Bus

Wow 在 `wow-core/event/DomainEventBus.kt` 把所有事件抽象到 **同一个** `DomainEventBus<DomainEventStream, EventStreamExchange>`，由三种实现按场景切换：

| 实现 | 范围 | 用途 |
| --- | --- | --- |
| `InMemoryDomainEventBus` | 进程内 | 单元测试、单体场景 |
| `RedisDomainEventBus` / `KafkaDomainEventBus` | 跨进程 | 微服务场景，对应 `DistributedDomainEventBus` |
| `LocalFirstDomainEventBus` | 进程内优先 + 分布式兜底 | 同一份事件先本地消费（即时一致性），再发往分布式总线（跨服务可见） |

跨聚合通信不靠"另一个类型"，而是靠**订阅同一个总线的不同消费者**：`StatelessSaga` / `Saga` / `ProjectionHandler` 都是 DomainEventBus 的订阅者（`wow-core/saga/stateless/StatelessSagaDispatcher.kt`）。

**含义**：领域事件 = 集成事件 = 同一个对象，只是传输距离不同。

### 3.2 eventuate-tram：所有 DomainEvent 都跨服务

tram 的 `DomainEvent`（`eventuate-tram-events/.../DomainEvent.java`）是一个**空标记接口**：

```java
public interface DomainEvent {}
```

它的发布器 `DomainEventPublisherImpl` 直接调 `MessageProducer.send()`：

```java
public void publish(...) {
  for (DomainEvent event : domainEvents) {
    messageProducer.send(aggregateType, EventUtil.makeMessageForDomainEvent(...));
  }
}
```

也就是说，tram **根本没有本地通道**：每个 DomainEvent 都先入 Outbox，再由 CDC / Polling 投递到 Broker，跨服务订阅者收到。这是 tram 的设计前提 —— 框架就是为微服务消息可靠传递而生。

**含义**：领域事件就是集成事件，区分没有意义；想要"本地消费"也只是 broker 在同一进程内的特例。

### 3.3 Orion 现状：显式双通道

Orion 的 [`EventBus`](../../orion-event-core/src/main/java/com/orion/event/bus/EventBus.java) 顶层接口就是分流点；`EventPublisherListener` 在事务提交后按事件类型路由（详见 [`../project-architecture-analysis.md`](../project-architecture-analysis.md) §7.4）：

- `DomainEvent` → `DomainEventBus` → `EventHandlerInvoker`（进程内同步/异步调用，可选 mode）
- `IntegrationEvent` → `IntegrationEventBus` → Outbox → Redis Stream → 跨进程消费

两条路径在 `orion-core` / `orion-infrastructure` / `orion-spring-boot-starter` 都有完整对应模块，几乎是**对称的两套基础设施**。

---

## 4. Orion 现状的对称性 — 两套并行抽象

| 关注点 | DomainEvent 侧 | IntegrationEvent 侧 |
| --- | --- | --- |
| 顶层接口 | `DomainEvent` (`event/DomainEvent.java`) | `IntegrationEvent` (`event/integration/IntegrationEvent.java`) |
| 总线 | `DomainEventBus` | `IntegrationEventBus` |
| 数据包装 | `DomainEventData` | `IntegrationEventData` / `GenericIntegrationEventData` |
| 调用器 | `EventHandlerInvoker` | `IntegrationEventHandlerInvoker` |
| 转换 | （内嵌于 invoker） | `IntegrationEventConversionManager` / `IntegrationEventConverter` |
| 类型注册 | （反射） | `TopicRegistry` / `IntegrationEventTypeResolver` |
| 反序列化 | （Java 类型直推） | `IntegrationEventDeserializer` |
| 消费幂等 | （N/A） | `ReceivedEventRepository` |
| Spring 事件 | `DomainEventTransactionCommittedEvent` | `IntegrationEventTransactionCommittedEvent` |

这些差异**有真实意义**（IntegrationEvent 多出 topic、序列化、跨进程幂等等关注点），但也意味着**任何新增能力（如 metrics、tracing、Schema 升级）都得在两侧各做一遍**。

---

## 5. 重构 plan 当前方向

[`03-abstractions.md`](./03-abstractions.md) §1 已经把两者的关系从"兄弟"改为"父子"：

```java
public interface DomainEvent { String eventType(); int schemaVersion(); }
public interface IntegrationEvent extends DomainEvent { String topic(); }
```

这一步在**类型层级**上对齐了 Wow 的语义（IntegrationEvent 是 DomainEvent 的特化），但**调度层级**仍保持分离：`DomainEventBus` 独立于 `EventBusImplementation`（同文档 §4）。

也就是说，2.0 重构后的状态是「**类型合并 + 调度仍分离**」，介于 Wow 和当前 Orion 之间。

---

## 6. 三条演进路径与权衡

| 路径 | 描述 | 适合场景 | 代价 |
| --- | --- | --- | --- |
| **A. 保留双总线**（现状 / 2.0 方向） | DomainEvent / IntegrationEvent 类型分（父子关系），DomainEventBus / IntegrationEventBus 调度分离 | 同时支持进程内异步分发 + 跨服务发布；希望编译期强类型隔离 | 两套基础设施并行维护；新人理解成本高；新增能力需双侧实现 |
| **B. 统一 EventBus + 多 Impl**（Wow 风格） | 顶层只剩 `EventBus<E extends DomainEvent>`，按 metadata 决定走 Local / Distributed / LocalFirst | 单体或单进程为主、少数事件需跨服务；想用一套抽象兼容两种传输 | 失去"误发到 MQ"的编译期防护；topic 路由需挪到 metadata 而非类型；现有双通道使用方需同时迁移 |
| **C. 全走 Outbox**（tram 风格） | 删除 DomainEventBus，所有领域事件入 Outbox → broker（本地消费者也从 broker 订阅） | 已经 / 即将拆微服务，本地消费比例低 | 同进程消费多一次序列化 + broker 往返；对低延迟监听不友好；Outbox 表压力上升 |

---

## 7. 推荐：2.0 保持现状 / P2 顺势再审视

### 7.1 P0 / P1 阶段（2.0 主线）—— 不动

- P0 解决的是**可靠性止血**（Outbox 状态机、Redis ACK、Lock），与事件模型选型无关
- P1 解决的是**模块拆分**（`orion-api` / `*-core` / starter）；事件类型契约入 `orion-api` 时按 [`03-abstractions.md`](./03-abstractions.md) §1 的父子关系落地，**不重排调度路径**
- 把双总线退化到单总线属于重大语义变更，会污染 2.0 GA 的"可靠性收敛"目标

### 7.2 P2 阶段 —— 顺势重审

[`06-issue-mapping.md`](./06-issue-mapping.md) §3.2 已规划 P2 用 **Filter 链统一覆盖命令 / 查询 / 事件**：

> P2 统一重构：Filter 链覆盖命令/查询/事件，`DispatcherFilter` 内根据元数据决策派发模式，`EventProcessingStrategy` 退化为 Filter 内部实现细节。

这正是合并双总线的天然时机。建议在 P2 立项时引入"双总线 vs 单总线"决策评审，备选项即本文 §6 的 A / B / C 三条。

> **裁决已落定**：P2-1 经 [ADR-0001](./adr/0001-event-bus-topology.md) 裁决 **A（维持双总线 + AFTER_COMMIT）**，否决 B（列 P3/P4 演进候选）/ C（与 §模式 A 冲突，不纳入）。P2 仅统一**进程内分发**的同步 Filter 链，发布模型不变。

### 7.3 决策触发条件

下列任一条件成立时，应启动 §6 路径切换评估：

- **出现第二个 broker 适配**（如 Kafka / RabbitMQ）—— 双总线意味着各自要适配两次，统一 SPI 收益放大
- **业务侧大量使用"既本地消费又对外发布"**—— 此时双总线变成调用方负担，Wow 的 `LocalFirstMessageBus` 模式更合适
- **新增"事件版本升级 / Schema 演进"需求**—— 两侧的 `EventTypeRegistry` / `EventUpgrader` 要同时实现，是合并的强动机
- **Orion 全面拥抱微服务架构**—— 此时进程内派发优势消失，路径 C（全走 Outbox）值得评估

### 7.4 P3/P4 演进草案 —— 统一业务事件模型（路径 B 预案）

> **历史预案与当前终裁**：本节预案的早期升级版见
> [ADR-0002（Superseded）](./adr/0002-unified-event-bus-design.md)；2026-07-31 后的当前权威是
> [ADR-0008](./adr/0008-unified-event-model-and-bus.md)。本节保留 P3/P4 形成过程，两者冲突时以
> ADR-0008 为准。

> **立场**：路径 B（单一 `EventBus<E>` + 多投递适配器，业务方只定义**一个**事件对象，本地/分布式/topic/外部契约转换全由**元数据 + 路由策略**决定）是 Orion 的 **2.x 终态愿景**——但**不是 P2 的方向**。
> **从属关系**：P2 已裁决 **A（维持双总线 + AFTER_COMMIT）**（见 [`09-execution-plan-p2.md`](./09-execution-plan-p2.md) §8 决策 #1 与 [ADR-0001](./adr/0001-event-bus-topology.md)）。P2 内只统一**同步 Filter 链**（命令/查询/事件**进程内分发**），**发布模型不变、`IntegrationEvent` 的 Outbox→Redis 路径不进链**。路径 B 的「单一总线合并 + 元数据扇出」整体列 **P3/P4 演进候选**，由 §7.3 触发信号驱动立项。
> **本节性质**：P3/P4 立项预案，**不在 2.0 / P2 交付**。记录路径 B 真要落地时的设计要点与前置改造，供触发信号成立后评审；与 [`06-issue-mapping.md`](./06-issue-mapping.md) §3.2 的 P2 Filter 链统一相承接（P2 做同步链，本草案做发布模型合并）。

#### 7.4.1 核心命题与现状缺口

「靠元数据区分」不是免费的——它把复杂度从**类型系统**搬到**运行时路由 + 元数据契约**。搬得好是净收益（消除两份对象、SPI 收敛）；搬不好就是丢了编译期防护又没补回等价保障。下表是路径 B 所需能力与当前代码的差距：

| 能力 | 路径 B 需要 | 现状（代码） | 缺口 |
| --- | --- | --- | --- |
| 事件元数据载体 | 事件携带 routing/topic/mode 等 headers | `EventData` 仅 `eventId`/`payload`/`timestamp`（[`EventData.java`](../../orion-api/src/main/java/com/orion/api/event/data/EventData.java)） | 需新建 headers 抽象（[`03-abstractions.md`](./03-abstractions.md) §1 的 `Message<H,P>` 仍是草案，未进代码） |
| topic 来源 | 由元数据/路由解析 | 硬编码在构造函数 `generateTopic()`（[`IntegrationEvent.java`](../../orion-core/src/main/java/com/orion/core/event/integration/IntegrationEvent.java)） | topic 推断需迁出构造函数 |
| 派发模式 | 元数据驱动 | `mode` 是 `domain().publish(mode,…)` 的方法参数（复用 `EventProcessingMode`） | 收口为统一 headers 字段 |
| 类型层级 | 单一事件类型 | `DomainEvent` ∥ `IntegrationEvent` 仍为 sibling（[`03-abstractions.md`](./03-abstractions.md) §1 P1-4 落地刻意保持 sibling；父子合并移到受控步骤 [`09-execution-plan-p3.md`](./09-execution-plan-p3.md) §7.1，[ADR-0003](./adr/0003-event-metadata-window.md) §2.4 范围红线） | 父子/合并未落地 |
| 实证占用 | —— | 全仓（除测试）**0 个** `IntegrationEvent` 子类、**0 个** `IntegrationEventConverter` 实现，对照 12 个 `DomainEvent` 子类 | 集成侧基础设施当前为零用例维护，合并阻力低 |

#### 7.4.2 统一事件的元数据模型（默认值是关键）

事件携带一组 routing metadata，两种形态并存：**定义期注解**（可读、可静态校验）+ **运行时 headers**（可覆盖）。关键是默认值让最常见的跨聚合场景零配置：

| 元数据键 | 含义 | 默认值 | 解析时机 |
| --- | --- | --- | --- |
| `delivery` | `LOCAL` / `DISTRIBUTED` / `LOCAL_FIRST` | **`LOCAL`** | 定义期注解，运行时可覆盖 |
| `topic` | 分布式投递主题 | 空（仅 `delivery≠LOCAL` 时解析） | `TopicResolver` Filter，替代今日构造函数内 `generateTopic()` |
| `mode` | `SYNC` / `ASYNC` / `AUTO`（复用现有 `EventProcessingMode`） | `AUTO` | 派发 Filter |
| `externalContract` | 外部契约转换器（可选） | 无 | 仅外部 schema ≠ 内部模型时插入 |
| `schemaVersion` | Schema 版本（演进用） | 事件自带 | 事件定义 |
| `partitionKey` | 排序 / 分片键（沿用 `arId`） | `arId` | 事件自带 |

> **设计红线**：`delivery` 默认 `LOCAL`，但仅限**同进程跨聚合**。一个只做同进程跨聚合通信的业务定义一个事件类、**零元数据**，行为等价于今日的纯 `DomainEvent`（进程内 invoker 派发）——这是把「学习成本」真正降下来的关键。**反过来，凡跨服务/跨进程发布必须显式 `@Published(delivery = DISTRIBUTED | LOCAL_FIRST, topic = ...)`**，绝不允许「不写元数据就悄悄走分布式」。这条把 §7.4.3 想补回的「误发」防护落到默认值层面：默认只本地派发，对外发布永远是一次显式声明。

#### 7.4.3 编译期防护的等价补偿

路径 B 的已知代价（§6）：丢失「误发到 MQ」的编译期隔离。补偿策略是把防护从**类型**换到**声明期注解 + 静态校验**：

- 定义处用显式注解声明意图，例如 `@Published(delivery = DISTRIBUTED, topic = "order")`；缺省即 `LOCAL`。
- **近期（P3 起）用 ArchUnit + 运行期启动扫描**校验：标注对外发布的事件，其字段必须是契约稳定类型、不得引用内部聚合对象、必须声明 `schemaVersion` 等。**注解处理器（APT / `orion-compiler`）做编译期即时校验属 2.1+ 增强**（[`08-future-evolution.md`](./08-future-evolution.md) 与 [`09-execution-plan-p2.md`](./09-execution-plan-p2.md) §7 已把 APT 划在 2.1+），不在本草案前置范围，避免把 `orion-compiler` 提前拉进来。
- 运行时靠 metadata 路由，定义期靠注解可读 + 可静态查——**不能只剩一个运行时 enum**，否则可读性与安全性双输。

#### 7.4.4 三个强制前置改造（否则复杂度只是搬家）

| 前置改造 | 现状（代码） | 目标 | 不做的后果 |
| --- | --- | --- | --- |
| invoker 边界面向接口 | 默认派发链把 payload 下转回 `core.event.DomainEvent` 抽象类（[`DomainEvent.java`](../../orion-api/src/main/java/com/orion/api/event/DomainEvent.java) javadoc 明确警告：纯 `api.event.DomainEvent` 实现会在默认总线抛 `ClassCastException`） | invoker 边界吃 `api.event.DomainEvent` 接口 | 「单一事件对象」在默认总线直接 CCE，方案根本跑不起来 |
| 通道级幂等 | `ReceivedEventRepository` 仅集成侧（`orion-core/.../event/integration/`） | 按 `delivery` 通道定义幂等语义：本地 invoker 免、broker 消费必做 | `LOCAL_FIRST` 双投递时重复消费 |
| Outbox 多通道投递的状态语义 | 一个领域事件可能写**两条** outbox 行（domain + 转换出的 integration，见 `DomainEventBatchProcessor.EventProcessingResult.fromEvents`，[`DomainEventBatchProcessor.java`](../../orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/event/process/DomainEventBatchProcessor.java)） | **不能简单合并成「一条记录扇出多通道」**——单条 `INIT/PROCESSING/SUCCEED/FAILED` 无法表达 `LOCAL_FIRST` 下「本地成功、Redis 失败」的部分成功。两个可选方案：①**本地派发不进 Outbox 状态机**，Outbox 只承载 durable 的分布式投递；②引入 **per-channel delivery 子记录**（每通道一行状态）。需独立 ADR 裁决。 | 直接合并会让部分成功无法表达、补偿调度误判、对账失真，打散 P0-3/P0-4 刚收敛的状态机（风险与改动量最大的一块） |

#### 7.4.5 保留项与降级项

- **保留：本地 / 分布式投递适配器**。`LocalDispatchAdapter` / `RedisStreamAdapter` / 未来 `KafkaAdapter` 挂在同一个 `EventBus<E>` 后面，即 Wow 的 `LocalFirst` 形态。这是 SPI 收敛的正收益——第二个 broker 来时只适配一次（§7.3 已将此列为合并的强触发信号）。
- **降级：转换器（外部契约）→ 可选 Filter**。从「类型区分的必经之路」变为「外部 schema ≠ 内部模型时才插入的 pipeline 步骤」，绝大多数事件不需要它。

#### 7.4.6 与 P2 的边界 + P3/P4 落地顺序

**P2（裁决 A）已经提供、路径 B 可直接复用的地基**（不属本草案，但路径 B 依赖它）：

- 命令/查询/**事件进程内分发**统一到同步 Filter 链（[`09-execution-plan-p2.md`](./09-execution-plan-p2.md) P2-2/P2-3）；`EventProcessingStrategy` 退化为事件链 `DispatcherFilter` 内部细节。
- `OutboxRecord` 的 `event_type`/`schema_version` 一等字段、`EventTypeRegistry`、`EventUpgrader` 升级链、`EventJsonCodec`（P2-4/P2-5/P2-8）。
- ⚠️ **P2 明确不动的**：发布模型仍是双总线 + AFTER_COMMIT；`IntegrationEvent` 的 Outbox→Redis 路径**不进** Filter 链；`DomainEventBatchProcessor` 仍按双总线产物。这三点正是本草案（P3/P4）才动的。

**P3/P4（路径 B 本体）落地顺序：**

> **2026-06-21 回写**（[ADR-0003](./adr/0003-event-metadata-window.md) Accepted）：步骤 1 拆为「additive 半边（topic 解析 + 元数据载体，P3-1b/P3-2a/P3-2b 本期落地）+ 半破坏半边（单一事件类型 `IntegrationEvent extends DomainEvent`，受控步骤 [`09-execution-plan-p3.md`](./09-execution-plan-p3.md) §7.1）」。步骤 2/3 维持门禁后里程碑（§7.2）。

> **2026-06-28 回写**（[ADR-0004](./adr/0004-event-type-hierarchy-merge.md) Accepted）：步骤 1·半破坏半边已立项落地中——`IntegrationEvent extends DomainEvent` api 父子合并（**只合 api 不合 core**）+ `default` 兜底 + `DomainProjectionRegistrar`/`EventHandlerRegistrar` 路由收口 + converter `@Deprecated` 降可选；落地任务 P3-1a-0/-1/-2/-3 见 [`09-execution-plan-p3-1a.md`](./09-execution-plan-p3-1a.md)。additive 半边（P3-1b/P3-2a/P3-2b）已 ✅。步骤 2/3 维持门禁后里程碑（§7.2）。

| 步骤 | 内容 | 触发 / 依赖 |
| --- | --- | --- |
| **1. 元数据载体 + 单一事件类型**（**拆分**） | **additive 半边（✅ 已落地）**：把 `EventData` 扩成带 headers；topic 推断迁入 `TopicResolver`（接生产调用点）；复用 P2 的 `EventTypeRegistry`/`schema_version`；P3-1b/P3-2a/P3-2b 落地。**半破坏半边（[ADR-0004](./adr/0004-event-type-hierarchy-merge.md) Accepted，P3-1a 落地中）**：先修 invoker 边界下转型（§7.4.4 第一项）；`IntegrationEvent extends DomainEvent` api 父子合并（**只合 api 不合 core**）+ `default` 兜底 + 路由收口（#1 `DomainProjectionRegistrar` 集成事件排除 + #6 `EventHandlerRegistrar` handler 链 fail-fast）+ converter 标 `@Deprecated` 降可选 | additive 半边：与 [`03-abstractions.md`](./03-abstractions.md) §1 的「类型父子合并」目标签名天然衔接，作为路径 B 第一步独立评估；半破坏半边：阶段三单总线的前置 |
| **2. 单一 `EventBus<E>` + 元数据路由扇出** | 顶层收敛为单一总线；`DispatcherFilter` 按 metadata 决策 `LOCAL`/`DISTRIBUTED`/`LOCAL_FIRST`；`DomainEventBatchProcessor` 不再按类型拆两条产物，改由路由元数据决定扇出（**扇出的 Outbox 状态语义按 §7.4.4 第三项二选一，需独立 ADR**） | §7.3 触发信号（第二个 broker / 大量本地+对外双发 / 微服务）+ 受控步骤 §7.1 |
| **3. 投递适配器归一** | `LocalDispatchAdapter`/`RedisStreamAdapter`/未来 `KafkaAdapter` 统一挂单一总线后（Wow `LocalFirst` 形态） | 步骤 2 |

#### 7.4.7 范围红线

> **2.0 / P2 不动**：P2 维持裁决 A（[`09-execution-plan-p2.md`](./09-execution-plan-p2.md) §8 #1）。本草案整体是 **P3/P4 演进候选**，仅在 §7.3 任一触发信号（第二个 broker / 大量「本地+对外」双发 / Schema 演进压力 / 转向微服务）成立后才立项；立项时以独立 ADR 裁决，备选仍是 §6 的 A/B/C。
> 成败取决于：**默认值设对（同进程跨聚合 `LOCAL` 零配置、跨服务必显式声明）、防护用注解 + ArchUnit/运行期扫描补回、invoker 边界先修好、Outbox 多通道状态语义先定**——这几件做到位，路径 B 是净收益；省掉任何一件，就只是把复杂度从类型挪到运行时。

---

## 8. 与现有文档的关系

| 文档 | 关联点 |
| --- | --- |
| [`01-references.md`](./01-references.md) §2 | Wow 借鉴清单中"Filter 链统一抽象" / "事件元数据扩展" 已纳入 2.0；本文补充事件模型层面 Wow vs Orion 的对比 |
| [`03-abstractions.md`](./03-abstractions.md) §1 | 父子关系（`IntegrationEvent extends DomainEvent`）来自这里；本文解释为什么 2.0 不进一步合并调度路径 |
| [`06-issue-mapping.md`](./06-issue-mapping.md) §3.2 | P2 Filter 链统一是双总线评审的承载位 |
| [`08-future-evolution.md`](./08-future-evolution.md) §1 | `OutboxPublisher` 抽象与 `EventBus` 的关系；与本文 §6 路径 C 相关 |

---

## 9. 当前结论

> 双总线在 2.0 可靠性收敛期有真实价值，但在 2.2 零业务 Integration 占用、兼容债清零后继续保留的收益
> 已低于维护成本。owner 因此主动选择 2.3 路径 B+：默认 LOCAL，跨服务显式 `@Published`，所有入口在
> 事务内生成 per-channel Outbox 快照；LOCAL_FIRST 用共享 receipt 去重但无顺序屏障。路径 A 保留为
> 2.0～2.2 历史，路径 C 仍不采纳。详细执行序与迁移门见
> [`09-execution-plan-2.x-unified-bus.md`](./09-execution-plan-2.x-unified-bus.md)。
