# U6-S2 DomainEventEnvelope 契约收敛设计

> 状态：已批准并实施；行为验收通过，历史 TDD 门禁未满足并已登记（2026-08-16）
> 日期：2026-08-06
> 基线：`6916311 docs(2.3-U6): 记录 Outbox 契约收敛验收`

## 1. 目标

将 U6-S1 留下的过渡契约 `com.orion.api.event.data.EventData` 收敛为正式的
`com.orion.api.event.data.DomainEventEnvelope<T extends DomainEvent>`，形成
`DomainEvent + DomainEventEnvelope` 的统一运行时模型。删除 `EventData`，并迁移所有生产接口、适配器、持久化
wrapper、测试 fixture 和泛型签名。

本切片是 2.3 破坏性窗口内的源码/API 迁移，不提供 `EventData` 兼容别名或 deprecated bridge。

## 2. 现状与边界

- `EventData<T extends DomainEvent>` 当前承载四个稳定语义：`eventId`、payload、timestamp 和冻结/聚合 `arId`。
- `ReceivedEventEnvelope<T>` 是 broker 接收记录，额外携带 topic、partition、schema、position 等传输元数据；它实现
  新的 `DomainEventEnvelope<T>`，但保持自身类名和 canonical/legacy 工厂语义。
- `PublishedEventEnvelope<T>` 是 Redis/Kafka wire record，不实现 API 数据契约；它保持现有字段、校验和类名。
- `DomainEventDataSnapshot` 是从 Outbox 快照恢复的不可变 wrapper，`GenericDomainEventData` 是 JPA 事件记录解码
  wrapper；两者本切片只改 `implements`/类型引用，类名整理另立切片。
- `com.orion.core.outbox.OutboxEventFactory`、JPA factory、EventStore、DurableEventPublisher、DeliveryPlanner、
  receipt repository、Projection 和全部测试 fixture 均迁移到 `DomainEventEnvelope`。

## 3. 契约设计

新契约位于 `orion-api`，保持原四个方法和泛型约束：

```java
public interface DomainEventEnvelope<T extends DomainEvent> {
    String getEventId();
    T getPayload();
    Instant getTimestamp();
    String getArId();
}
```

`DomainEventEnvelope` 只定义 payload 与事件元数据的 API 边界，不引入 Spring、JPA、broker 或 receipt 依赖。
`getArId()` 继续是抽象方法，不能 default 委托 payload：Outbox 快照的 `arId` 是冻结路由值，接收 envelope 的
`arId` 是冻结 `partitionKey`，两者都必须保持 wrapper 自身的语义。

## 4. 迁移规则

### 4.1 类型与实现

- 创建 `DomainEventEnvelope.java`，删除 `EventData.java`。
- 全仓把 `EventData<...>`、`EventData<?>`、`EventData<? extends DomainEvent>` 和 import 迁移为
  `DomainEventEnvelope<...>`。
- `DomainEventDataSnapshot`、`GenericDomainEventData`、`ReceivedEventEnvelope` 直接实现新接口。
- 所有匿名 fixture/record 实现继续显式提供 `getArId()`；不新增默认行为。

### 4.2 生产边界

- `EventStore`/processing strategy、`EventExchange`/dispatcher/invoker、InMemory bus、Durable publisher、planner、
  Outbox entity/factory/mapper、JPA repository/store、receipt repository/invoker、Projection registrar 和 Spring
  starter 的公开签名统一到 `DomainEventEnvelope`。
- `PublishedEventEnvelope`、`BrokerPosition`、`OutboxDelivery` 的字段语义不变；其中 `OutboxDelivery.eventData()`
  改为返回 `DomainEventEnvelope<? extends DomainEvent>`。
- JPA `GenericDomainEventData.fromEvent/fromRecord`、Outbox snapshot `from(event/from(delivery))` 的行为和冻结值不变。

### 4.3 明确不做

- 不把 `DomainEventDataSnapshot` 改名为 `DomainEventEnvelopeSnapshot`。
- 不把 `GenericDomainEventData` 改名为 `GenericDomainEventEnvelope`，也不移动 JPA 的 `fromRecord` 解码能力。
- 不改 `ReceivedEventEnvelope`/`PublishedEventEnvelope` 的 transport/wire 类名。
- 不启用 LOCAL_FIRST，不实现共享 local/broker receipt，不启用 `origin_consumer_id`，不改变 broker-only handler
  启动约束，不修改数据库 schema/Flyway。
- 不改 `OutboxFindNextRetry`、Outbox 状态机或 U5 EventBus/Integration 退役面。

## 5. 运行时语义与兼容

这是纯契约名称和泛型边界迁移：

- payload 类型仍必须是 `DomainEvent`。
- event id、timestamp、arId、partition key、快照冻结和 receipt identity 的取值规则不变。
- `EventData` 的旧 FQN 在源码和 runtime classpath 均退役；新 guard 必须阻止该契约复活，并确认
  `DomainEventEnvelope` 可加载且所有关键 SPI 使用它。
- 不为外部二进制消费者提供桥接；2.3 迁移指南和 acceptance 记录明确这是破坏性 API 变更。

## 6. 测试策略

### 6.1 契约守卫

扩展 `DomainEventModelConvergenceGuardTest`：

- `DomainEventEnvelope` 可加载，泛型上界为 `DomainEvent`，声明四个契约方法；
- `EventData` 不可加载；
- `ReceivedEventEnvelope`、`DomainEventDataSnapshot`、JPA `GenericDomainEventData` 实现新契约；
- 关键生产 SPI 不再出现旧 `EventData` FQN/import；
- U5 Integration/EventBus guards 保持通过。

### 6.2 聚焦回归

按模块覆盖 event-core/core/inmemory、projection/spring、JPA/Outbox、receipt/invoker、starter 和 test-support。
对快照和接收 envelope 保留 arId/partitionKey 冻结语义断言；对 `PublishedEventEnvelope` 保留 wire 校验和 transport
target mismatch 断言。

### 6.3 全量门禁

使用项目 JDK 21 和默认本项目 Maven repository 执行 `mvn -q clean install`，并执行旧 FQN/source path 扫描、
`git diff --check` 和 `EventData` 归零扫描。TDD 先写新 guard 的旧契约退役断言，删除 `EventData` 前得到断言型 RED，
再迁移实现并得到同命令 GREEN；不接受编译错误或 Mockito/Testcontainers 环境错误作为 RED。

## 7. 可独立验收标准

1. `DomainEventEnvelope` 成为 `orion-api` 唯一事件 payload/metadata wrapper 契约，`EventData` 源文件、FQN 和活动引用消失。
2. 所有生产/测试编译引用迁移完成，`ReceivedEventEnvelope`、Outbox snapshot、JPA record、receipt 和 Projection
   的行为回归通过。
3. `DomainEventDataSnapshot` 和 `GenericDomainEventData` 的冻结 arId/fromRecord 行为保持，wire envelope 和
   LOCAL_FIRST gate 不变。
4. 全 Reactor 和 U5/U6 退役守卫通过，并形成单独 acceptance 记录。

## 8. 后续切片

- `DomainEventDataSnapshot` / `GenericDomainEventData` 等实现类的历史 `Data` 命名整理。
- U6-S3/S4：共享 local/broker receipt、consumer identity、缺仓储启动 fail-fast、broker-only handler 与
  LOCAL_FIRST 安全开闸。
