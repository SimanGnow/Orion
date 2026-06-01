# 10 · 领域事件 vs 集成事件 — 三家对比与 Orion 取舍

> 上级文档：[`../project-refactor-plan.md`](../project-refactor-plan.md)
> 相关：[`01-references.md`](./01-references.md) · [`02-architecture.md`](./02-architecture.md) · [`03-abstractions.md`](./03-abstractions.md) §1 · [`08-future-evolution.md`](./08-future-evolution.md)

> 决策记录：Orion **是否需要把 `DomainEvent` 与 `IntegrationEvent` 维持为两个独立顶层概念**？
> 本文档对比 Wow、eventuate-tram-core 与 Orion 的三种立场，给出「**2.0 保持现状 / P2 顺势再审视**」的推荐路径，作为后续立项依据。

---

## 1. 问题背景

Orion 自 1.x 起在 `orion-core` 同时定义了两个事件顶层类型：

- `com.orion.core.event.DomainEvent`（[`DomainEvent.java`](../../orion-core/src/main/java/com/orion/core/event/DomainEvent.java)）—— 携带 `arId` / `version`，与聚合根强绑定
- `com.orion.core.event.integration.IntegrationEvent`（[`IntegrationEvent.java`](../../orion-core/src/main/java/com/orion/core/event/integration/IntegrationEvent.java)）—— 携带 `topic`，准备跨进程 / 跨服务发布

两者各自配套独立总线 —— [`EventBus`](../../orion-core/src/main/java/com/orion/core/event/bus/EventBus.java) 顶层即分流：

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

Orion 的 [`EventBus`](../../orion-core/src/main/java/com/orion/core/event/bus/EventBus.java) 顶层接口就是分流点；`EventPublisherListener` 在事务提交后按事件类型路由（详见 [`../project-architecture-analysis.md`](../project-architecture-analysis.md) §7.4）：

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

### 7.3 决策触发条件

下列任一条件成立时，应启动 §6 路径切换评估：

- **出现第二个 broker 适配**（如 Kafka / RabbitMQ）—— 双总线意味着各自要适配两次，统一 SPI 收益放大
- **业务侧大量使用"既本地消费又对外发布"**—— 此时双总线变成调用方负担，Wow 的 `LocalFirstMessageBus` 模式更合适
- **新增"事件版本升级 / Schema 演进"需求**—— 两侧的 `EventTypeRegistry` / `EventUpgrader` 要同时实现，是合并的强动机
- **Orion 全面拥抱微服务架构**—— 此时进程内派发优势消失，路径 C（全走 Outbox）值得评估

---

## 8. 与现有文档的关系

| 文档 | 关联点 |
| --- | --- |
| [`01-references.md`](./01-references.md) §2 | Wow 借鉴清单中"Filter 链统一抽象" / "事件元数据扩展" 已纳入 2.0；本文补充事件模型层面 Wow vs Orion 的对比 |
| [`03-abstractions.md`](./03-abstractions.md) §1 | 父子关系（`IntegrationEvent extends DomainEvent`）来自这里；本文解释为什么 2.0 不进一步合并调度路径 |
| [`06-issue-mapping.md`](./06-issue-mapping.md) §3.2 | P2 Filter 链统一是双总线评审的承载位 |
| [`08-future-evolution.md`](./08-future-evolution.md) §1 | `OutboxPublisher` 抽象与 `EventBus` 的关系；与本文 §6 路径 C 相关 |

---

## 9. 一句话总结

> Orion 当前的「双总线分离」**有真实价值**（强类型隔离 + 路径差异显式化），但代价是平行两套基础设施。
> **2.0 维持现状**；待 P2 Filter 链统一时**顺势评审**是否合并到 Wow 风格的单一 `EventBus<E>`，
> 是否全面切换到 tram 风格的"全 Outbox"则由"是否走微服务" + "是否引入第二个 broker"两个外部信号触发。
