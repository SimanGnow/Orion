# 项目架构分析文档

## 1. 项目概览

Orion 是一个基于 Java 21 与 Spring Boot 3.3.6 的 DDD/CQRS 风格基础框架。项目以多 Maven 模块组织，核心目标是提供：

- 领域模型基础抽象：聚合根、实体 ID、领域仓储、领域事件。
- 应用层调度：Command/Query 请求模型、Mediator、Pipeline Behavior。
- 事件基础设施：领域事件收集、Outbox 持久化、事务后发布、集成事件转换与消费幂等。
- 持久化适配：JPA 仓储工厂、事件记录表、已消费事件表。
- 消息与锁适配：Redis Stream 集成事件总线、Redisson 分布式锁。
- Spring Boot Starter：自动装配上述核心组件。

当前代码量约 154 个 Java 源文件，主要集中在 `orion-core`、`orion-infrastructure`、`orion-jpa`、`orion-outbox`、`orion-redis`、`orion-spring-boot-starter` 与 `orion-example`。

## 2. 技术栈

| 分类 | 技术 |
| --- | --- |
| 语言与构建 | Java 21, Maven multi-module |
| 应用框架 | Spring Boot 3.3.6, Spring Framework 6.1.x |
| 持久化 | Spring Data JPA, Hibernate 6.5.x, H2 test, MySQL example |
| 查询 | QueryDSL Core/JPA, Spring Data MongoDB, Criteria API |
| 消息 | Redis Stream via Spring Data Redis |
| 分布式锁 | Redisson |
| 序列化 | Gson |
| 工具库 | Lombok, Guava, Apache Commons |
| 测试 | JUnit 5, AssertJ, Mockito, Spring Boot ApplicationContextRunner |

## 3. 系统分层

```mermaid
flowchart TB
    API["API Layer\norion-example/api"]
    APP["Application Layer\nCommand / Query / Mediator"]
    DOMAIN["Domain Layer\nAggregateRoot / DomainEvent / DomainRepository"]
    INFRA["Infrastructure Layer\nEvent collector / Event bus / Query helpers"]
    JPA["Persistence Adapter\norion-jpa"]
    OUTBOX["Outbox Adapter\norion-outbox-core / orion-outbox-jpa"]
    REDIS["Messaging and Lock Adapter\norion-redis"]
    STARTER["Spring Boot Starter\norion-spring-boot-starter"]
    DB[("MySQL/H2\norders, event_record, outbox_event, received_event")]
    STREAM[("Redis Stream")]

    API --> APP
    APP --> DOMAIN
    DOMAIN --> INFRA
    INFRA --> JPA
    INFRA --> OUTBOX
    INFRA --> REDIS
    JPA --> DB
    OUTBOX --> DB
    REDIS --> STREAM
    STARTER -. auto configure .-> APP
    STARTER -. auto configure .-> INFRA
    STARTER -. auto configure .-> JPA
    STARTER -. auto configure .-> OUTBOX
    STARTER -. auto configure .-> REDIS
```

分层意图比较清晰：`orion-core` 定义稳定抽象，`orion-infrastructure` 组合核心机制，`orion-jpa` 与 `orion-redis` 负责技术适配，`orion-spring-boot-starter` 对业务项目暴露自动配置入口。

## 4. Maven 模块职责

| 模块 | 职责 | 关键代码 |
| --- | --- | --- |
| `orion-bom` | 统一依赖版本管理 | `orion-bom/pom.xml` |
| `orion-core` | DDD 核心抽象、Mediator、事件接口、锁接口、ID 生成 | `AggregateRoot`, `DomainRepository`, `DomainEvent`, `Mediator`, `QuerydslWrapper` |
| `orion-infrastructure` | 领域事件收集与发布、事件处理器注册、集成事件转换、Mongo 查询工具、Mediator 行为 | `DefaultDomainEventCollector`, `DomainEventBatchProcessor`, `EventPublisherListener`, `TopicRegistry`, `MongoQueryBuilder` |
| `orion-outbox/orion-outbox-core` | Outbox 抽象、补偿模板方法 | `CompensationExecutor`, `EventCompensator`, `OutboxEventService` |
| `orion-outbox/orion-outbox-jpa` | Outbox JPA 实现、状态流转、补偿调度 | `OutboxEvent`, `JpaOutboxEventService`, `JpaOutboxFindNextRetry`, `CompensationScheduler` |
| `orion-jpa` | DomainRepository 的 JPA 适配、事件存储、已消费事件仓储 | `BaseRepository`, `BaseRepositoryFactoryBean`, `JpaDomainEventStore`, `ReceivedEvent` |
| `orion-redis` | Redis Stream 发布/订阅、Redisson 分布式锁 | `RedisEventBus`, `RedisStreamConsumerAutoConfig`, `RedisDistributedLock` |
| `orion-spring-boot-starter` | 聚合自动配置 | `OrionAutoConfig`, `DomainEventAutoConfig`, `EventBusConfig`, `MediatorAutoConfig` |
| `orion-example` | 订单示例应用 | `OrderController`, `Order`, `OrderCreateCmdHandler` |

## 5. 目录结构与代码组织

```text
Orion/
├── orion-core/
│   └── src/main/java/com/orion/core/
│       ├── application/          # Request, Command, Query, Mediator
│       ├── domain/               # AggregateRoot, EntityId, DomainRepository
│       ├── event/                # DomainEvent, EventStore, EventBus abstractions
│       ├── lock/                 # DistributedLock abstraction
│       ├── outbox/               # Outbox shared abstractions
│       └── uid/                  # ID generation
├── orion-infrastructure/
│   └── src/main/java/com/orion/infrastructure/
│       ├── event/                # Event collector, event bus, handler registry
│       ├── extension/query/      # Mongo query helpers
│       └── mediator/behavior/    # Pipeline behaviors
├── orion-jpa/
│   └── src/main/java/com/orion/jpa/
│       ├── config/               # JPA auto configuration
│       ├── entity/               # event_record, received_event
│       ├── extension/            # BaseRepository, ReadDb
│       ├── repository/           # Internal JPA repositories
│       └── store/                # JpaDomainEventStore
├── orion-outbox/
│   ├── orion-outbox-core/
│   └── orion-outbox-jpa/
├── orion-redis/
│   └── src/main/java/com/orion/redis/
│       ├── bus/                  # RedisEventBus, Stream listener/service
│       ├── config/               # Redis auto config
│       └── lock/                 # Redisson lock adapter
├── orion-spring-boot-starter/
└── orion-example/
```

## 6. 模块依赖关系

```mermaid
flowchart LR
    BOM["orion-bom"]
    CORE["orion-core"]
    OUTBOX_CORE["orion-outbox-core"]
    OUTBOX_JPA["orion-outbox-jpa"]
    INFRA["orion-infrastructure"]
    JPA["orion-jpa"]
    REDIS["orion-redis"]
    STARTER["orion-spring-boot-starter"]
    EXAMPLE["orion-example"]

    INFRA --> CORE
    INFRA --> OUTBOX_CORE
    INFRA --> OUTBOX_JPA
    OUTBOX_CORE --> CORE
    OUTBOX_JPA --> OUTBOX_CORE
    OUTBOX_JPA --> CORE
    JPA --> CORE
    JPA --> OUTBOX_JPA
    REDIS --> CORE
    STARTER --> CORE
    STARTER --> INFRA
    STARTER --> JPA
    STARTER --> REDIS
    STARTER --> OUTBOX_CORE
    STARTER --> OUTBOX_JPA
    EXAMPLE --> STARTER
```

当前值得注意的是：`orion-infrastructure` 直接依赖 `orion-outbox-jpa`，`orion-jpa` 也依赖 `orion-outbox-jpa`。这让基础设施层对 JPA Outbox 实现产生了反向耦合，后续如果要替换 Mongo/Kafka/其他 Outbox 实现，会增加改造成本。

## 7. 核心业务流程

### 7.1 命令调用链路

订单示例中，HTTP 请求进入 `OrderController`，控制器只负责创建命令对象并调用 `IMediator`。

```mermaid
sequenceDiagram
    participant Client
    participant Controller as OrderController
    participant Mediator as IMediator/Mediator
    participant Registry as HandlerRegistry
    participant Handler as OrderCreateCmdHandler
    participant Aggregate as Order
    participant Repository as OrderRepository/BaseRepository

    Client->>Controller: POST /api/orders
    Controller->>Mediator: send(OrderCreateCmd)
    Mediator->>Registry: getHandler(OrderCreateCmd.class)
    Registry-->>Mediator: OrderCreateCmdHandler
    Mediator->>Handler: exec(cmd)
    Handler->>Aggregate: Order.create(...)
    Aggregate->>Aggregate: raiseEvent(OrderCreatedEvent)
    Handler->>Repository: save(order)
    Repository-->>Handler: saved Order
    Handler-->>Mediator: OrderId
    Mediator-->>Controller: OrderId
    Controller-->>Client: 200 OK
```

真实代码入口：

- `orion-example/src/main/java/com/orion/example/api/OrderController.java`
- `orion-core/src/main/java/com/orion/core/application/mediator/impl/Mediator.java`
- `orion-core/src/main/java/com/orion/core/application/mediator/impl/HandlerRegistry.java`
- `orion-example/src/main/java/com/orion/example/application/command/OrderCreateCmdHandler.java`

`Mediator.send` 会从缓存或 `HandlerRegistry` 找到 `RequestHandler`，再按注册顺序倒序包裹 `PipelineBehavior`。`HandlerRegistry` 目前只识别带 `@CommandHandler` 的处理器，日志里仍提到 `@QueryHandler`，但代码中没有 QueryHandler 注解实现。

### 7.2 领域事件与 Outbox 数据流

聚合根继承 `AggregateRoot`，领域行为通过 `raiseEvent` 暂存事件。JPA 保存聚合时，`BaseRepository.save` 会：

1. 读取聚合根临时事件列表。
2. `super.save(entity)` 保存聚合。
3. `super.flush()` 回写 JPA `@Version`。
4. 将版本号写入事件。
5. 调用 `DomainEventCollector.collectFrom(savedEntity)`。

```mermaid
flowchart TB
    Aggregate["AggregateRoot.events"]
    BaseRepo["BaseRepository.save/delete"]
    Collector["DefaultDomainEventCollector"]
    Bucket["Transaction bucket"]
    Batch["DomainEventBatchProcessor"]
    Outbox["outbox_event"]
    SpringEvent["DomainEventTransactionCommittedEvent / IntegrationEventTransactionCommittedEvent"]
    Listener["EventPublisherListener AFTER_COMMIT"]
    DomainBus["DomainEventBus"]
    IntegrationBus["IntegrationEventBus"]
    Handler["DomainEventHandler / IntegrationHandler"]

    Aggregate --> BaseRepo
    BaseRepo --> Collector
    Collector --> Bucket
    Bucket -->|beforeCommit| Batch
    Batch --> Outbox
    Batch --> SpringEvent
    SpringEvent -->|after commit| Listener
    Listener --> DomainBus
    Listener --> IntegrationBus
    DomainBus --> Handler
    IntegrationBus --> Handler
```

关键代码：

- `orion-core/src/main/java/com/orion/core/domain/AggregateRoot.java`
- `orion-jpa/src/main/java/com/orion/jpa/extension/BaseRepository.java`
- `orion-infrastructure/src/main/java/com/orion/infrastructure/event/DefaultDomainEventCollector.java`
- `orion-infrastructure/src/main/java/com/orion/infrastructure/event/process/DomainEventBatchProcessor.java`
- `orion-infrastructure/src/main/java/com/orion/infrastructure/event/EventPublisherListener.java`

### 7.3 Outbox 状态流转

```mermaid
stateDiagram-v2
    [*] --> INIT: DomainEventBatchProcessor saveAll
    INIT --> PREPARED: EventPublisherListener markAsPrepared
    FAILED --> PREPARED: retry or compensation
    PREPARED --> SUCCEED: publish success
    PREPARED --> FAILED: publish failure
    INIT --> FAILED: compensation publish failure
    FAILED --> [*]: maxRetries exceeded
```

`OutboxEvent` 保存事件类型、事件类名、事件 JSON、状态、重试次数、下次重试时间。`CompensationScheduler` 通过分布式锁定时触发 `EventCompensator.compensate`，由 `JpaOutboxFindNextRetry` 分页拉取 `INIT/FAILED` 事件，`CompensationExecutor` 使用模板方法完成状态标记、事件还原、发布与失败记录。

### 7.4 Redis Stream 集成事件流程

```mermaid
sequenceDiagram
    participant EPL as EventPublisherListener
    participant Bus as RedisEventBus
    participant Stream as Redis Stream
    participant Container as StreamMessageListenerContainer
    participant Listener as RedisStreamListener
    participant Consumer as IntegrationEventHandlerInvoker
    participant DB as received_event

    EPL->>Bus: integration().publish(eventData)
    Bus->>Stream: XADD event:stream:{topic}
    Container->>Listener: receiveAutoAck(...)
    Listener->>Consumer: consume(eventData)
    Consumer->>DB: save received_event
    Consumer->>Consumer: dispatch IntegrationHandler
```

`RedisStreamConsumerAutoConfig` 使用 `IntegrationEventTopicProvider` 得到 topic，构建 stream key、consumer group、consumer name，然后注册 `receiveAutoAck`。

## 8. 核心实体与关键数据流转

| 实体/数据 | 来源 | 用途 | 关键字段 |
| --- | --- | --- | --- |
| `AggregateRoot` | 业务聚合 | 管理 ID、审计字段、乐观锁、领域事件暂存 | `id`, `_version`, `events` |
| `DomainEvent` | 聚合行为 | 描述领域内事实 | `id`, `arId`, `raisedAt`, `version` |
| `DomainEventRecord` | JPA event store | 领域事件历史记录 | `eventId`, `aggregateId`, `eventClass`, `eventData`, `eventVersion` |
| `OutboxEvent` | Outbox | 待发布/补偿事件 | `eventId`, `eventType`, `state`, `retryCount`, `nextRetryAt` |
| `ReceivedEvent` | 集成事件消费 | 消费幂等记录 | `eventId`, `eventClass`, `eventData` |
| `IntegrationEventData` | 集成事件包装 | Redis Stream 发布与消费 | `eventId`, `topic`, `payload`, `timestamp` |

## 9. 设计模式与架构设计

| 模式 | 代码位置 | 说明 |
| --- | --- | --- |
| DDD Aggregate Root | `AggregateRoot`, `Order` | 聚合根封装业务状态与行为，事件从聚合内部产生。 |
| Repository Pattern | `DomainRepository`, `BaseRepository` | 业务仓储依赖技术无关接口，JPA 通过工厂适配。 |
| Mediator Pattern | `Mediator`, `HandlerRegistry` | 控制器与命令处理器解耦。 |
| Pipeline/Chain of Responsibility | `PipelineBehavior`, `CommandLockBehavior` | 对命令执行增加横切逻辑，例如分布式锁。 |
| Transactional Outbox | `DomainEventBatchProcessor`, `OutboxEvent`, `EventPublisherListener` | 业务事务内写 Outbox，提交后发布，失败可补偿。 |
| Template Method | `CompensationExecutor`, `JpaEventCompensator` | 抽象补偿流程，JPA 子类实现查询和游标。 |
| Adapter | `RedisEventBus`, `JpaDomainEventStore`, `RedisDistributedLock` | 将核心抽象适配到 Redis/JPA/Redisson。 |
| Registry | `TopicRegistry`, `EventHandlerInvoker`, `IntegrationEventConversionManager` | 运行时注册 topic、handler、converter。 |

## 10. 现有文档与配置

项目现有文档较少，主要包括：

- `.claude/commands/openspec/*.md`：OpenSpec 提案、应用、归档流程。
- `.agent/rules/GEMINI.md`：协作与代码质量规则。
- `orion-jpa/src/main/resources/application-example.yml`：JPA 仓储扫描配置示例。
- `orion-redis/src/main/resources/application-redis-example.yml`：Redis Stream 配置示例。
- `orion-example/src/main/resources/application.yaml`：示例应用 MySQL、Redis、JPA 配置。
- `graphify-out/GRAPH_REPORT.md`：本次图谱分析产物。

文档整体偏工具配置，缺少面向框架使用者的架构说明、事件生命周期说明、Outbox 状态机、模块依赖约束与接入指南。

## 11. 架构观察摘要

1. 核心架构方向合理：`core` 抽象、`jpa/redis` 适配、`starter` 自动配置的分层方式符合框架工程常见组织。
2. 领域事件链路是系统主干：`AggregateRoot -> BaseRepository -> DomainEventCollector -> Outbox -> EventPublisherListener -> EventBus`。
3. 模块边界有侵蚀：`orion-infrastructure` 引入 `orion-outbox-jpa`，导致基础设施层与具体 JPA Outbox 实现耦合。
4. 异步事件策略尚未真正闭环：`EventBusConfig` 构造了 `EventProcessingStrategy` map，但 `InMemoryEventBus.publish` 当前直接调用 handler，未使用策略。
5. `JpaDomainEventStore` 虽然被自动配置，但正常聚合保存链路没有调用 `EventStore.append`，当前事件主链路更像 Outbox 发布链路，而不是完整事件存储链路。
6. Outbox 补偿机制具备雏形，但状态更新、查询索引、并发抢占、事件数据还原仍需加强。
7. Redis Stream 集成可用性需要提升：发布端 hard-code stream 前缀，消费端使用 auto-ack，失败重试语义较弱。
8. QueryDSL/Mongo 查询工具属于高连接度工具类，建议收敛 API、明确归属，并补齐性能与索引使用约束。
