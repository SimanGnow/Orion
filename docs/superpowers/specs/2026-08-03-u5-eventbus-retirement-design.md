# U5 EventBus 兼容窗口收口设计

## 目标

将 `DurableEventPublisher` 确立为唯一生产发布端口，`EventBus` 仅保留为短期源码兼容面并标记
`@Deprecated(forRemoval = true)`。同时把分布式发送 SPI 从 `EventBusImplementation` 收敛为
`com.orion.event.transport.EventTransport`，消除 `com.orion.event.bus` 包的运行时依赖。

## 设计

### 发布路径

生产代码和测试 fake 不再依赖 `EventBus`。显式领域事件发布统一调用
`DurableEventPublisher`，继续通过 `DomainEventDataSnapshot`、`DeliveryPlanner`、Outbox 和
AFTER_COMMIT 链路完成持久化与投递。`EventBusConfig.eventBus()` 暂时保留，仅为旧调用方提供兼容
facade，并与 `EventBus` 接口、`EventPublisherListener` 的两个兼容构造器一起标记
`@Deprecated(forRemoval = true)`。

### 分布式发送 SPI

`EventBusImplementation` 重命名为 `EventTransport`，迁移到 `com.orion.event.transport`；
`TransportTargetMismatchException` 同包迁移。方法同步改为表达角色的名称：

```java
String transportTarget();
void send(OutboxDelivery delivery);
```

发送成功返回、失败抛出；adapter 继续只消费已持久化的 `OutboxDelivery`，不重新规划路由。

### 测试替身

删除 `FakeEventBus`，新增 `FakeDurableEventPublisher`，实现 `DurableEventPublisher` 的批量
发布契约并记录传入的 `EventData`。不引入 JPA、Redis 或 Spring 依赖；本批次不为测试 fake 引入
真实 Outbox 实现。

### 兼容边界

本批次不改 `orion-event-bus-*` 模块名，也不重命名 Kafka/Redis 具体 adapter 类；这些名称不再
承担应用侧发布端口语义。U5/U6 兼容窗口关闭时删除旧 `EventBus` 接口、bean 和两个构造器，
同时删除本设计中的 deprecated 标记，终态保持零 `@Deprecated`。

## 验证

- 退役守卫验证旧 SPI 源文件/FQN 不再存在，新 `EventTransport` 包和方法形状存在。
- 生产代码除兼容声明点外不引用 `EventBus`。
- fake 通过 `DurableEventPublisher.publishAll` 可观察到批量事件。
- 定向测试、模块测试和全量 reactor 测试通过。
