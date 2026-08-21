# 03 · 关键抽象设计

> 上级文档：[`../project-refactor-plan.md`](../project-refactor-plan.md)
> 相关：[`02-architecture.md`](./02-architecture.md) · [`04-data-layer.md`](./04-data-layer.md)
> **2.3 后续裁决**：本文 §1/§4 的 Integration 类型与早期 EventBus SPI 是 2.0～2.2 历史目标；
> [ADR-0008](./adr/0008-unified-event-model-and-bus.md) 已裁决 U5 删除 Integration 家族、U6-S4b 删除
> 最后的 EventBus facade，并以事务内 `DurableEventPublisher + DeliveryPlanner + OutboxDelivery`
> 作为当前目标。现行目标汇总见文末 §6。

> 2.0 主线所有 SPI **保持同步签名**（同步方法 + 异常 + `CompletionStage` 为可选异步原语），
> 避免把 Reactor 拽到基础 API 层。响应式适配统一交给 2.1+ 的 `orion-reactive-*` 通过 `Mono/Flux` 包装。

---

## 1. `orion-api` 关键接口（仅业务契约）

```java
// 消息基础（POJO，无 Reactor / Spring）
public interface Message<H extends MessageHeaders, P> {
    String id();
    H headers();
    P payload();
}

// 命令 / 查询 / 事件契约（业务 POJO 即可，无强制基类）
public interface Command {}
public interface Query<R> {}
public interface DomainEvent { String eventType(); int schemaVersion(); }
public interface IntegrationEvent extends DomainEvent { String topic(); }

// Handler 注解
@Target(TYPE) @Retention(RUNTIME) public @interface CommandHandler {}
@Target(TYPE) @Retention(RUNTIME) public @interface QueryHandler {}
@Target(METHOD) @Retention(RUNTIME) public @interface OnEvent { String value() default ""; }
```

> **父子签名延后到受控步骤（[ADR-0003](./adr/0003-event-metadata-window.md) §2.4 范围红线 + §3 回写要点）**：上方 `IntegrationEvent extends DomainEvent` 是**目标签名**，P3 本期**不动类型层级**——`IntegrationEvent` 仍 sibling（P1-4 实际落地，见下段）。父子合并移出窗口期为受控半破坏步骤（[`09-execution-plan-p3.md`](./09-execution-plan-p3.md) §7.1），前置审计 N1（`isAssignableFrom` 误分类）/N3（签名口径：理想 `eventType/schemaVersion` vs 实际 `getArId/getVersion`，聚合版本 ≠ schema 版本）。`schemaVersion()` 上提事件契约的方案与类型合并一并评估，窗口期不动。
>
> **2026-06-28 回写**（[ADR-0004](./adr/0004-event-type-hierarchy-merge.md) Accepted）：受控类型合并已立项落地中——**合并实际层级 `getArId/getVersion`，`IntegrationEvent` 以 `default ...{return null;}` 兜底**（语义 null=非聚合集成事件）；**`schemaVersion()` 维持 `@RegisteredEvent` 锚点不上提**（[ADR-0003](./adr/0003-event-metadata-window.md) §2.3 + [09-P3 §8 #7](./09-execution-plan-p3.md) 裁决，本步骤不反转）；**只合 api 接口层级、不合 core 抽象基类**。落地任务 P3-1a-0/-1/-2/-3 见 [`09-execution-plan-p3-1a.md`](./09-execution-plan-p3-1a.md)。上方 `eventType/schemaVersion` 仍为理想签名，不在本步骤兑现。

> **不放入 orion-api 的内容**：`EventBus`、`OutboxRecord`、`DistributedLock` 等基础设施端口分别归 `orion-event-core` / `orion-outbox-core` / `orion-lock-core`。
> `NamedAggregate`、`AggregateId` 多租户四元组属于 2.1+ 内容，2.0 仍使用现有 `EntityId`。

> **P1-4 实际落地**（`refactor/p1-4-extract-event-core`）：上方 `DomainEvent`/`IntegrationEvent` 为**目标签名**（父子 + `eventType`/`schemaVersion`），父子合并延后到受控步骤（[`09-execution-plan-p3.md`](./09-execution-plan-p3.md) §7.1，[ADR-0003](./adr/0003-event-metadata-window.md) §2.4 范围红线），**P2/P3 本期均不动类型层级**。2.0 为兼容现存抽象类，按**接口/抽象类拆分**落地（复刻 `api.domain.AggregateRoot` 先例）：
> - `orion-api` 新增纯接口 `event.DomainEvent`（`getArId`/`getVersion`）、`event.IntegrationEvent`（`getTopic`），二者均 `extends event.Event`——**保持 sibling，不合并父子**（合并移到受控步骤 [`09-execution-plan-p3.md`](./09-execution-plan-p3.md) §7.1，不再提「留 P2」）；方法名沿用现有抽象类 getter，避免改动 ~31 个事件子类。
> - `orion-core` 抽象类 `event.DomainEvent` / `event.integration.IntegrationEvent` 原地保留，改 `implements` 指向 api 接口（兼容旧 `core.event.Event`）。
> - 事件数据接口 `EventData`/`DomainEventData`/`IntegrationEventData` 上移 `com.orion.api.event.data`；旧 `core.event.data.*` 降级为 `@Deprecated` dual-extends shim（同时继承 api 版与旧 `EventData`，保住旧层级）。
> - 总线端口 `EventBus`/`DomainEventBus`/`IntegrationEventBus` 抽到 `orion-event-core`（`com.orion.event.bus`），旧 `core.event.bus.*` 降级为 shim。

---

## 2. 命令 / 查询统一 Filter 链（同步版本，来自 Wow 思想）

```java
// 同步签名：执行成功返回，失败抛异常；Filter 顺序由 order 决定
public interface Filter<T extends Exchange<?>> {
    void filter(T exchange, FilterChain<T> next) throws Exception;
    default int order() { return 0; }
}

public interface FilterChain<T extends Exchange<?>> {
    void next(T exchange) throws Exception;
}

public interface Exchange<REQ> {
    ExchangeType type();       // COMMAND / QUERY / EVENT
    REQ request();
    <V> V attribute(String key);
    void setAttribute(String key, Object value);
    Object result();           // Dispatcher 写入 handler 返回值
    void setResult(Object result);
}

@Target(TYPE) @Retention(RUNTIME)
public @interface FilterType { ExchangeType[] value(); }

// 内置 Filter（按 order 排序）
//   100  TracingFilter      OpenTelemetry / MDC span 入口
//   150  ValidationFilter   Jakarta Validation
//   200  LockFilter         分布式锁（CommandExchange 专属）
//   250  IdempotencyFilter  幂等校验
//   300  DispatcherFilter   实际 handler 调用
```

> **P2-2 落地口径**：本任务先把命令/查询链路打通，并将既有 `LoggingBehavior` / `ValidationBehavior` / `CommandLockBehavior`
> 分别固定到 order 100/150/200。真正 OpenTelemetry/MDC `TracingFilter`、命令侧 `CommandIdempotencyFilter`
> 与具名 `DispatcherFilter` 不在 P2-2 内硬塞：前者随事件链与观测规范完善，幂等需先定义命令幂等键契约，命令/查询派发当前由 `Mediator` 终结 lambda 表达。

> 现在的 `PipelineBehavior` 是命令专属、阻塞式；升级后 Filter 同时覆盖命令、查询、事件三类 `Exchange`，**API 仍是同步签名**，业务方不需要引入 Project Reactor。
> 异步处理通过 Filter 内部线程池或 `CompletableFuture.supplyAsync` 实现；如需端到端响应式，统一从 2.1+ `orion-reactive-*` 模块订阅同步 SPI 包装后的版本。

> **覆盖边界已冻结（[ADR-0001](./adr/0001-event-bus-topology.md)）**：Filter 链只覆盖**进程内分发**——命令/查询/`DomainEvent`。其中**事件链默认仅挂 `TracingFilter` + `EventDispatcherFilter`**（事件是既成事实，不复用 `ValidationFilter`；需事件校验时另起 `EventGuardFilter`）。**`IntegrationEvent` 的 Outbox→Redis 发布路径不进 Filter 链**（维持 AFTER_COMMIT，[`08-future-evolution.md`](./08-future-evolution.md) §1.1 模式 A）。有副作用的 filter（Lock/CommandIdempotency）经 `@FilterType` 声明单一类型，不跨类型复用。

---

## 3. 事件链路与元数据扩展（轻量版）

2.0 **不引入完整 `DomainEventStream` 原子事件流**，避免下游消费格式破坏；仅在元数据层增加四个字段，
为未来事件流化、版本升级、补偿回放预留扩展位：

| 字段 | 含义 | 2.0 是否使用 |
| --- | --- | --- |
| `event_type` | 业务事件类型（如 `order.created`） | ✅ 替代 Java className 做反序列化路由 |
| `schema_version` | 事件 schema 版本 | ✅ 配合 `EventTypeRegistry` 选择反序列化器 |
| `stream_id` | 同一次命令产生的事件归并键 | ✅ 写入但发布端仍逐条投递；2.1+ 可启用 batch 发布 |
| `sequence_no` | stream 内序号 | ✅ 写入但 2.0 未消费；2.1+ 用于乱序检测/聚合版本递增 |

```java
// orion-event-core
public interface DomainEventCollector {
    void collect(AggregateRoot<?> aggregate, DomainEvent event);
}

// orion-outbox-core
public interface OutboxEventStore {
    void saveAll(List<OutboxRecord> records);                      // 业务事务内

    List<OutboxRecord> findNextRetry(int batchSize, Instant now);  // 补偿调度

    // 抢占：接纳 INIT / FAILED / 以及租约过期的 PROCESSING（claim_at < leaseExpiredBefore）
    int claim(List<String> outboxIds, String workerId, Instant leaseExpiredBefore);

    int markSucceed(List<String> outboxIds, String workerId);
    int markFailed(List<String> outboxIds, String workerId, String reason, Instant nextRetryAt);

    // 启动期一次性恢复：把指定 workerId 名下的 PROCESSING 行重置为 FAILED，交给常规补偿流程
    int recoverStaleProcessing(List<String> previousWorkerIds);
}

public interface OutboxRecord {
    String id();
    String eventId();
    String eventType();         // 元数据
    int schemaVersion();
    String streamId();          // 同一次命令的归并键，2.0 仅落库
    long sequenceNo();          // stream 内序号，2.0 仅落库
    String aggregateId();
    OutboxState state();
    int retryCount();
    Instant timestamp();
    byte[] payload();           // JSON / Protobuf 编码后的事件数据
    Map<String, String> headers();
}

public enum OutboxState { INIT, PROCESSING, SUCCEED, FAILED }
```

> **P2-4 实际落地**（[`acceptance/p2-4-event-type-registry-flyway.md`](./acceptance/p2-4-event-type-registry-flyway.md)）：上方 `OutboxRecord` / `OutboxEventStore` 为**目标 SPI，2.0-M2 尚未实现**（属本节变化点 2 的持久化端口重构，推迟 P2+）。P2-4 把 `event_type`/`schema_version` 元数据落在**现有持久化端口** `OutboxEventEntity`（`orion-outbox-core` 端口 + `orion-core` shim）与 `OutboxEvent` 实体：新增 `getEventTypeName()`（业务事件类型，列 `event_type`）+ `getSchemaVersion()`。`getEventType()`（DOMAIN/INTEGRATION 枚举）**保留为抽象兼容主入口**（`@Deprecated` 引导迁移，旧自定义实现零破坏）；新增的 `getEventKind()`（别名）/`getEventTypeName()`（默认回退 `getEventClass()`）/`getSchemaVersion()`（默认 1）均为 **default 方法**，避免给外部实现新增抽象方法。事件契约（`api.event.Event`）暂未声明自身 `eventType`/`schemaVersion`，故写入端**双写默认 `event_type = event_class`（FQCN，列宽 255 对齐 `event_class`）、`schema_version = 1`**，读端优先 `event_type` 经 `EventTypeRegistry` 解析、回退 `event_class`。

> **P2-6 实际落地**（[`acceptance/p2-6-outbox-stream-meta.md`](./acceptance/p2-6-outbox-stream-meta.md)）：`stream_id` / `sequence_no` 落 `outbox_event`（`V2_0_0_052`），端口 `OutboxEventEntity.getStreamId()`（默认回退 `getEventId()`）/`getSequenceNo()`（默认 0）为 default 方法。**write-only reservation**：2.0 仅落库、不消费、**不提供 stream 内排序语义**（变化点 1），发布端仍逐条投递。写入端 `stream_id` 取聚合 ID（`DomainEvent.arId`），无则回退 `event_id`；`sequence_no` 固定 0。`aggregateType` 不在写入端 `EventData` 可达元数据内（在上游 `DomainEventEnvelope`，已展平），类型前缀推迟 2.1+。

变化点：

1. Outbox 写入粒度**仍然是「单条事件」**，但额外携带 `stream_id + sequence_no`，发布端仍逐条投递。2.1+ 如启用 stream 化，新增 `BatchOutboxPublisher` 即可，**不影响业务消费方**。
2. `OutboxEventStore` 定义在 `orion-outbox-core`（不在 `orion-api`），`orion-outbox-jpa` 实现条件更新；`orion-infrastructure → orion-outbox-jpa` 这条反向依赖在 2.x 消失。
3. 状态迁移走条件更新 SQL：`UPDATE outbox_event SET state = ? WHERE id IN (?) AND state IN (?, ?)`，返回行数决定是否成功。
4. 补偿前 `claim` 抢占（带 `worker_id`、`claim_at`），避免多调度并发处理同一条。

---

## 4. 历史 EventBus SPI（2.0～2.2，同步签名）

```java
// orion-event-core
public interface EventBusImplementation {
    String type();                                                  // "redis" / "kafka" / "rabbitmq"

    // 同步发布：成功返回，失败抛 EventPublishException；调用方决定是否包装 CompletionStage
    void publish(IntegrationEvent event, MessageHeaders headers);

    // 订阅返回 Subscription（自定义类型，非 Reactor Disposable）
    Subscription subscribe(String topic, MessageConsumer consumer);
}

@FunctionalInterface
public interface MessageConsumer {
    // 同步 ack 语义：返回值决定 broker 行为
    Acknowledgement consume(Message<MessageHeaders, byte[]> msg) throws Exception;
}

public enum Acknowledgement { ACK, RETRY, DEAD_LETTER }

public interface Subscription extends AutoCloseable {
    void close();   // 取消订阅
    boolean active();
}
```

- 调用方需要异步的，使用 `CompletableFuture.runAsync(() -> bus.publish(...))`，**不强制响应式**。
- `orion-event-bus-redis`：`receiveAutoAck` 替换为 `receive`，业务成功才 `xack`；失败保留 pending 进入 `XPENDING` 扫描；超过 `maxDeliveryCount` 写入 DLQ。
- 发布端注入 `RedisStreamProperties`，与消费端共享 `buildStreamKey(topic)`。
- 未来加入 `orion-event-bus-kafka`（2.1+）时仅需新增模块 + `@ConditionalOnMissingBean(EventBusImplementation.class)`。
- 响应式版本 `ReactiveEventBusImplementation`（返回 `Mono<Void>`、`Flux<Subscription>`）由 2.1+ 的 `orion-reactive-event-bus-*` 提供，**与同步 SPI 互不依赖**。

---

## 5. 事件类型注册表（替代 className 强绑定）

```java
// orion-event-core
public interface EventTypeRegistry {
    void register(String eventType, int version, Class<?> javaType);
    Class<?> resolve(String eventType, int version);
    Optional<EventUpgrader> findUpgrader(String eventType, int fromVersion, int toVersion);
}
```

- `OutboxRecord` 持久化字段从 `eventClass` 改为 `(eventType, schemaVersion)`，旧字段保留一个版本周期用于灰度。
- 反序列化时仅允许从 `orion.event.allowed-packages` 配置的包加载，避免反序列化漏洞。
- 增加 `EventUpgrader` 接口（来自 Wow），用于历史事件 Schema 升级。
- 2.0 `EventTypeRegistry` 由业务方在 `@Configuration` 中**手动注册**或通过 Spring `BeanPostProcessor` 扫描注解（运行期反射），**不依赖 APT**。2.1+ 引入 `orion-compiler` 后改为编译期生成元数据自动注入。

> **P2-4 实际落地**：`EventTypeRegistry` + `DefaultEventTypeRegistry`（纯 Java，`ConcurrentHashMap`，零 Spring，ArchUnit 验证）落在 `orion-event-core.registry`。`register(type,version,class)` / `resolve(type,version)` + `orion.event.allowed-packages` 白名单（仅约束 FQCN 回退路径；白名单为空时放行以兼容历史）已实现；`findUpgrader` 暂返回 `Optional.empty()`（升级链 P2-5）。Spring 装配在 `orion-spring-boot-starter-core`：`EventTypeRegistryConfig` 提供 bean，`RegisteredEventRegistrar` 扫描 `@RegisteredEvent`（`orion.event.scan-packages`）。`EventUpgrader` 当前仅占位接口，完整契约由 P2-5 细化。

> **P2-5 实际落地**（[`acceptance/p2-5-event-upgrader-chain.md`](./acceptance/p2-5-event-upgrader-chain.md)）：`EventUpgrader` 契约定型——声明 `eventType()` + `fromVersion()`（单步模型，升 `fromVersion → fromVersion+1`）+ `upgrade(json)` 作用于 JSON 中间态。`EventUpgraderFactory`（`orion-event-core`，纯 Java，按 `eventType→fromVersion` 分组）把 `from→to` 的单步升级器按 `(version, order)` 串成复合链；`EventTypeRegistry.findUpgrader` 委托之（无升级器返回空，调用方原样使用旧 JSON）。Spring 侧 `EventTypeRegistryConfig` 从所有 `EventUpgrader` bean 构造工厂。时序照搬 Wow：**先按 `schema_version` 升级 JSON、再 `resolve` 反序列化**；P2-5 用 `orion-test-support-core` 的 `FakeEventJsonCodec` + `EventUpgradeAssert` 端到端验证，**生产 codec 接入升级链由 P2-8 完成**。

---

## 6. 2.3 当前目标抽象（ADR-0008）

业务事件只实现 `DomainEvent`；默认 LOCAL，跨进程必须显式 `@Published`。对外事件类自身携带稳定
type/version/topic 契约，schema 演进继续复用 §5 的 `EventTypeRegistry + EventUpgrader`。

```java
public interface DurableEventPublisher {
    default void publish(Object source, DomainEventEnvelope<? extends DomainEvent> event) { ... }
    void publishAll(Object source,
                    List<? extends DomainEventEnvelope<? extends DomainEvent>> events);
}

public interface DeliveryPlanner {
    List<OutboxDelivery> plan(DomainEventEnvelope<? extends DomainEvent> event);
}

public interface EventTransport {
    String transportTarget();
    void send(OutboxDelivery delivery);
}

public interface ReceivedEventRepository {
    void save(DomainEventEnvelope<? extends DomainEvent> event, String consumerId);
    boolean exists(String consumerId, String eventId);
}
```

- `DurableEventPublisher.publish` 必须在活动事务内；planner 生成的所有通道行随调用方事务提交/回滚。
- `OutboxDelivery` 固化 channel/target/topic/partition/type/version；提交后发布与补偿都只读快照。
- broker 元数据由实现 `DomainEventEnvelope<T>` 的中性 `ReceivedEventEnvelope<T extends DomainEvent>` 承载。
- api/core `IntegrationEvent`、`IntegrationEventData`、Integration handler/consumer/invoker 和双总线接口
  全部在 U5 直接删除，无 shim。
- U6-S4b 已删除 `EventBus` 发布 facade、starter bean 与 listener 兼容构造器；生产发布端口只保留
  `DurableEventPublisher`，生产 `@Deprecated` 清单为空。
- `LOCAL_FIRST` 的两条腿共享 `(consumerId,eventId)` receipt，但不建立跨通道顺序屏障。
- U7 将内置 Gson 实现集中到 `orion-event-codec-gson`；该模块依赖 `orion-event-core + orion-api + Gson`，
  Redis/Kafka adapter 都依赖它，`orion-event-core` 继续零 Gson。
- canonical 接收采用共享 `CanonicalReceivedEventDecoder.parse/decode` 两阶段：adapter 仅在中间执行
  broker topic/key 校验，并在成功后派生 `BrokerPosition`。公共字段、typed payload、origin 与 cause
  语义由共享层统一。
- `com.orion.event.codec.gson` 属内置实现包；package-private `TreeEventJsonCodec` 只优化默认实现。
  对外可实现的序列化扩展点仍且仅有 `EventJsonCodec`，没有新增 tree SPI。

详细签名以 U3/U4 设计与代码验收为准；任何细化都不得改变
[ADR-0008](./adr/0008-unified-event-model-and-bus.md) 的可靠性和兼容策略。
