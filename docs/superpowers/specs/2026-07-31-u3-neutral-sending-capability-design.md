# U3 中性发送能力设计补充

> 状态：已批准（2026-07-31）<br>
> 分支：`refactor/2x-u3-neutral-sending-capability`<br>
> 基线：`0273a40`（U1 已验收并快进 `main`）<br>
> 授权：owner 确认采用严格 capability-only 方案；U3 不产生新的生产发布调用点。

## 1. 目的

本补充解决 ADR-0008 与 U3 执行段之间的实现歧义。ADR-0008 已确定
`U1 → U3 → U4 → U2` 的“能力先行、激活断后”顺序，但原 U3 文字同时要求：

- 聚合收集与 `EventBus.publish(E)` 接入 `DeliveryPlanner`、具备提交后补偿；
- U3 路由保持关闭，而 U2 才改造 batch processor、committed listener、补偿与
  `(event_id, channel)` 状态键。

当前 listener/补偿仍按 `event_kind + eventId` 分派。若 U3 提前写入按 `@Published` 规划的
DISTRIBUTED 行，旧 listener 会把它当 DOMAIN 投到本地，因此两项要求不能同时实现。

U3 据此收紧为**可独立验证、但没有生产调用点的发送能力构件**。U2 才把聚合路径、显式
`EventBus.publish`、统一提交事件、listener 和补偿一次性接到快照链。

## 2. U3 交付边界

### 2.1 交付

- `DefaultDeliveryPlanner`：唯一的声明解析与扇出纯实现。
- `PublishedEventEnvelope<T extends DomainEvent>`：Redis/Kafka 共用的中性发送 envelope。
- `EventBusImplementation`：同步 broker 发布 SPI。
- Redis/Kafka 在保留原 `IntegrationEventBus` 的同时实现新 SPI；旧方法、旧 wire 格式和旧装配保持不变。
- `OutboxDeliveryWriter` 端口与 JPA 实现：验证快照可在调用方事务中整体提交/回滚。
- planner、writer、wire parity、adapter fidelity、同步 Kafka ack、target mismatch 与生产零接线测试。

### 2.2 不交付

- 不修改 `EventBus.domain()/integration()`，也不新增或激活 `EventBus.publish(E)`。
- 不修改 `DomainEventBatchProcessor`、事务 committed event、`EventPublisherListener` 或
  `CompensationExecutor`。
- 不落 V062，不修改 `UNIQUE(event_id)`，不把 claim/mark 改为 `(eventId, channel)`。
- 不启用 `@Published(DISTRIBUTED)` 或 `LOCAL_FIRST` 的生产扇出。
- 不做 U4 的反序列化、typed dispatch、handler、position 或 receipt 中性化。
- 不删除 Integration 类型、旧 bus 或 `TopicResolver`；这些仍按 U4/U5 的既定顺序处理。

## 3. DeliveryPlanner 契约

`DefaultDeliveryPlanner` 保持纯 Java、零 Spring。构造参数接收 U2 将来由在场
`EventBusImplementation.type()` 提供的可空 `transportTarget`；U3 不新增选择 broker 的 Spring bean，
避免在路由关闭期制造生产接线。

规划规则固定如下：

| 声明 | 输出 |
| --- | --- |
| 无 `@Published` 或 `delivery=LOCAL` | 单条 LOCAL |
| `delivery=DISTRIBUTED` | 单条 DISTRIBUTED |
| `delivery=LOCAL_FIRST` | 按 LOCAL、DISTRIBUTED 顺序输出两条 |

字段来源与校验：

- `eventData.getEventId()` 是 envelope、Outbox 与 wire 的事件 ID 权威值；它必须非空且与
  `payload.getId()` 相等，不一致立即失败。
- `partitionKey = payload.getArId()`（非空白）否则回退 eventId，复用 `stream_id` 口径。
- LOCAL 的 `transportTarget/topic/originConsumerId` 均为 null。
- DISTRIBUTED 必须有非空白 `@Published.topic`、`@RegisteredEvent` 和非空白 transport target；
  不回退 `@Subscribe`、类名或当前 adapter 配置。
- `eventType/schemaVersion` 来自 `@RegisteredEvent`；LOCAL 未注册时兼容回退 payload FQCN / 1。
- U3 的 `originConsumerId` 始终为 null；U6 才在统一 consumer 注册面完成后启用该字段。

planner 必须完整表达 LOCAL_FIRST 双腿；但 U1 仍是 `UNIQUE(event_id)`。因此 U3 writer 在任何 SQL
执行前检测同 eventId 多条快照并确定性失败。U2 的 V062 完成前不允许持久化双腿，U6 前也不存在
生产 LOCAL_FIRST 调用点。

## 4. Outbox 快照写入能力

新增端口：

```java
public interface OutboxDeliveryWriter {
    void appendAll(List<OutboxDelivery> deliveries);
}
```

JPA 实现属于 `orion-outbox-jpa`，直接把快照映射为 `OutboxEvent`：

- payload JSON、eventId、raisedAt 来自 `eventData`；
- `event_kind` 在 2.3 迁移窗口仍写 DOMAIN，只作历史兼容判别，绝不决定新路由；
- channel、transport target、topic、event type、schema version、origin consumer ID 原样写入；
- `stream_id` 精确写入 `partitionKey`；状态仍从 INIT 开始。

writer 不创建事务、不使用 `REQUIRES_NEW`，并在没有实际活动事务时立即失败。调用方事务 commit 时全部
落行，rollback 时全部撤销。U3 只通过端口与事务集成测试验证该能力，不把它注入当前生产发布链。

## 5. 中性 wire envelope

新发送路径的 canonical JSON 根字段固定为：

```text
eventId
timestamp
eventType
schemaVersion
topic
partitionKey
originConsumerId   # nullable，仅诊断；不得作为 receipt skip 权威
payload
```

`channel` 与 `transportTarget` 是发送侧状态/适配器选择信息，不进入跨服务契约。Redis 与 Kafka 对同一
`OutboxDelivery` 必须编码出语义等价的 envelope；字段值只复制快照，不重新读取注解、
`RegisteredEvent` 或 `TopicResolver`。

- Redis：`properties.buildStreamKey(delivery.topic())` 只增加物理 stream 前缀，消息体为 canonical envelope。
- Kafka：`properties.buildTopic(delivery.topic())` 只增加物理 topic 前缀，record key 等于
  `delivery.partitionKey()`，消息体为同一 canonical envelope；新路径不再另造一份 type/version 真相源。
- 旧 `IntegrationEventBus` 方法继续使用原 wire 格式和 Kafka headers，U3 不改变 2.2 消费兼容性。

`EventJsonCodec` 保持序列化库中立，继续只暴露字符串/对象边界；禁止从零 Gson 的 event-core 暴露
`JsonElement`。遗留 #10 的消费端双解析优化移到 U4 或独立 codec 任务，#12 亦不在 U3 顺带处理。

## 6. Broker SPI 与失败语义

```java
public interface EventBusImplementation {
    String type();                         // canonical lowercase id: redis / kafka
    void publish(OutboxDelivery delivery); // 同步：成功返回，失败抛出
}
```

两个 adapter 在任何序列化或 broker I/O 前验证：

- channel 必须是 DISTRIBUTED；
- `transportTarget` 必须按大小写精确等于 `type()`；
- topic、partition key、event type 非空白，schema version 为正数；
- eventData、payload、eventId、timestamp 均存在。

target mismatch 抛专用 `TransportTargetMismatchException`，并保证零 broker 写入、绝不改投当前 adapter。
U3 尚无状态机调用方，因此这里的“park”只完成 fail-loud 边界；U2 接线时必须将该异常映射到终态、
不可自动补偿的 `PARKED`，保留原快照并报警，只有显式 reconcile 才可解除。

Kafka 新方法必须等待 send future 的 broker ack；ack 失败或中断均同步抛出。旧异步
`IntegrationEventBus.publish(...)` 不变。

## 7. 装配与零路由证明

Redis/Kafka 现有 adapter bean 可以同时暴露旧、新 SPI，但 U3 不在 starter-core/JPA 中注入或调用
`EventBusImplementation`、`DeliveryPlanner`、`OutboxDeliveryWriter`。这不是 feature flag：没有 shadow
listener、没有备用补偿分支，也没有默认关闭后还需删除的临时生产路径。

U3 必须以 ArchUnit/调用点扫描证明以下类对新能力无依赖：

- `EventBus` / `SimpleEventBusManager`
- `DomainEventBatchProcessor`
- `TransactionCommittedEventPublisher` 及其实现
- `EventPublisherListener`
- `CompensationExecutor`

## 8. 验收 seam

1. planner 单测覆盖三种声明、字段快照、运行期契约校验和 LOCAL_FIRST 顺序。
2. writer 单测覆盖精确实体映射、无事务失败、同 eventId 双行 pre-write 失败。
3. 真实事务测试覆盖 commit 有行、rollback 无行，且 writer 不创建独立事务。
4. Redis/Kafka adapter 单测证明只读快照、target mismatch 零 I/O、Kafka 等待 ack。
5. 真 Redis/Kafka Testcontainers 证明 logical topic、物理前缀、partition key、type/version 与 payload
   fidelity；两条新路径的 envelope 语义对拍一致。
6. 既有 2.2 发布/消费、Outbox 状态机与模块边界回归保持通过。
7. 生产调用点守卫证明新能力在 U3 路由关闭。

## 9. U2 移交

U2 在 U3、U4 均验收且部署 preflight 完成后，才负责：

- V062 与 `(event_id, channel)`；
- aggregate 与 `EventBus.publish(E)` 共用 planner/writer；
- 统一 committed event、按快照 listener/补偿与 ChannelPublisher；
- `@Published(DISTRIBUTED)` 开闸、LOCAL_FIRST pre-write gate；
- target mismatch 到持久化 PARKED 的状态机映射。

因此 U3 的“成功”只代表中性发送和事务写入能力可用，不代表任何领域事件已经改走新总线。
