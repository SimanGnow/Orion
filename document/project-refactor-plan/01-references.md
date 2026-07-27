# 01 · 参考项目核心抽取

> 上级文档：[`../project-refactor-plan.md`](../project-refactor-plan.md)
> 相关：[`02-architecture.md`](./02-architecture.md) · [`03-abstractions.md`](./03-abstractions.md) · [`08-future-evolution.md`](./08-future-evolution.md)

本文档总结三个参考项目的可借鉴点，并明确每条**进入 2.0 主线**还是**推迟到 2.1+/2.2+**。
- **eventuate-tram-core**：Java，DDD + 多 Broker Outbox
- **Wow**：Kotlin，DDD + CQRS + EventSourcing
- **eventuate-cdc**：独立 CDC 进程，配套 eventuate-tram

---

## 1. eventuate-tram-core

| 设计 | 关键载体 | 借鉴方向 |
| --- | --- | --- |
| 三段式模块拆分 | `tram-messaging`（纯接口）→ `tram-events/commands`（业务语义）→ `tram-spring-*` + `*-starter`（框架集成） | Orion 引入 `orion-api`/`orion-core`/`orion-spring`/`orion-starter-*` 同构分层 |
| Broker × Storage 笛卡尔积模块 | `eventuate-tram-jdbc-kafka`、`eventuate-tram-jdbc-rabbitmq`、`eventuate-tram-jdbc-redis` | Orion 后续以 `orion-jpa-redis`、`orion-jpa-kafka` 形式组合 starter |
| Producer/Consumer SPI | `MessageProducerImplementation` / `MessageConsumerImplementation` + `@ConditionalOnMissingBean` | 抽象 `EventBusImplementation` SPI，切 broker 业务零改动 |
| 装饰器链顺序常量 | `BuiltInMessageHandlerDecoratorOrder` (100→PrePost / 150→OptimisticLock / 200→Duplicate / 300→Handler) | Orion 引入 `EventHandlerDecorator` 抽象，统一处理幂等、加锁、指标 |
| 一致性三层保障 | 发送层 Outbox + CDC + 消费端 `received_messages` 主键去重 | Orion 沿用 outbox + 唯一索引去重，但增加 `received_event` 主键升级 |
| 多 Starter 拆分 | `*-messaging-starter`、`*-events-publisher-starter`、`*-events-subscriber-starter` 等 | Orion 拆出 `starter-core`、`starter-jpa`、`starter-redis`、`starter-outbox-jpa` 等 |
| 测试支撑模块 | `testing-support-outbox`、`testing-support-test-consumer`、`integration-test-common` | Orion 新增 `orion-test-support`，提供命令/事件 DSL 与 Outbox 验证 |

---

## 2. Wow

> 标注列说明 2.0 主线是否纳入。**Wow 是完整 CQRS+ES 框架，Orion 当前不是强 ES**，因此只在 2.0 吸收"低门槛、即时受益"的几项，其余推迟到 2.1+ 由真实需求驱动。

| 设计 | 关键载体 | 借鉴方向 | 2.0 状态 |
| --- | --- | --- | --- |
| 纯 API 契约层 | `wow-api`（零实现），业务工程仅依赖该 jar | 抽出 `orion-api`，**仅含业务契约**（command/query/domain/event/messaging/annotation），基础设施端口归 `orion-*-core` | ✅ 2.0 |
| Filter 链统一抽象 | 命令/事件/Saga/查询都走 `FilterChain<T>` | 把 `PipelineBehavior` 升级为通用 `Filter`，覆盖命令 + 查询；基础签名保持**同步** | ✅ 2.0 |
| Properties 可插拔 | `wow.eventsourcing.store.storage=mongo` 一行切换 EventStore | `orion.event.bus.type`、`orion.outbox.storage` 切换实现 | ✅ 2.0 |
| 事件元数据扩展 | `eventType` + `schemaVersion` 解耦 Java 类名 | 落到 `event_type` + `schema_version` 两列；同时预留 `stream_id` + `sequence_no` 为未来 stream 化留位 | ✅ 2.0（轻量版） |
| `DomainEventStream` 作为持久化单位 | 一次命令的多个事件原子提交 + 版本单调递增 | 2.0 仅落 `stream_id` + `sequence_no` 元数据，**保留单事件发布语义**；完整 stream + atomic batch 待真实需求 | ⏸ 2.1+ |
| `NamedAggregate` 四元组 | `contextName + aggregateName + tenantId + id` | 当前无多 BC / 多租户场景；2.0 暂不引入 | ⏸ 2.1+ |
| 编译期元数据 | `wow-compiler`（KSP）生成 `META-INF/wow-metadata.json`，零反射启动 | 2.0 用稳定的 `EventTypeRegistry` 解决类名耦合即可；APT 推迟 | ⏸ 2.1+ |
| 命令等待策略 | `CommandWaitStrategy.SENT / PROCESSED / SNAPSHOT / PROJECTED` | Mediator 增加 `send` 与 `sendAndWait` 两种返回模式即可；多级策略等 saga / 投影到位后再加 | ⏸ 2.1+ |
| 补偿子系统 + Dashboard | `wow-compensation-domain` + React 前端用 OpenAPI 生成 TS Client | 长期目标：先靠日志 + Metrics，UI 由运维痛点驱动 | ⏸ 2.2+ |

> **取舍说明**：2.0 只借鉴「**API/实现分离**」「**Filter 链同步抽象**」「**事件元数据轻量版**」三项；
> `DomainEventStream` 在 2.0 退化为「元数据字段预留」而不是「原子事件流」；`NamedAggregate`、编译期元数据、命令等待策略、Dashboard 全部推迟。

---

## 3. eventuate-cdc

eventuate-cdc 是 eventuate-tram 配套的**独立 CDC 进程**，负责把业务库中的 `MESSAGE` 表（Outbox）变更投递到 Kafka/RabbitMQ/ActiveMQ/Redis。Orion 当前形态是「应用进程内 **AFTER_COMMIT 同步发布 + `CompensationScheduler` 兜底**」（见 [`08-future-evolution.md`](./08-future-evolution.md) §模式 A），与独立 CDC 进程模式相比是同一思路在「事务感知钩子 + 表轮询补偿」上的退化实现。未来如果业务规模/可靠性要求升级，可以渐进演进到「专用 Polling 线程」乃至「独立 CDC 进程」。无论是否拆进程，eventuate-cdc 中以下设计都值得 Orion 在抽象层借鉴。

| 设计 | 关键载体 | 借鉴方向 |
| --- | --- | --- |
| Reader SPI 抽象 | `BinlogEntryReader` 基类 + MySQL Binlog / Postgres WAL / Polling 三个子类，由 Factory 自动选择 | **2.0 不引入**任何 Reader 接口；2.1+ 立项 `orion-outbox-publisher-pipeline` 时定义 `OutboxSourceReader`（同步签名），届时再增加 `JdbcPollingReader`，2.2+ 再增加 binlog/WAL Reader |
| Publisher SPI + `@Profile` 切 broker | `DataProducer.send(topic,key,body): CompletableFuture` 一个接口，四个 `@Profile` Configuration | 与 eventuate-tram 的 EventBus SPI 合并；Orion 不引入 Spring Profile，改用 `orion.event.bus.type` 属性 |
| Offset 存储与启动恢复 | `OffsetStore` 抽象（Kafka topic / JDBC `offset_store` 表两套实现），发布成功后才保存偏移 | **2.0 不涉及 Reader/Cursor**；2.0 的发布水位即 `outbox_event.state` 字段；2.1+ 引入 Polling 后再考虑 `OutboxCursorStore` |
| 启动回放去重 | `PublishingFilter.shouldBePublished(offset, topic)` 在重启后回放近端消息，跳过已发布 offset | Orion 当前用 `received_event` 主键做消费端幂等；发布端在 2.0 引入「**PROCESSING 恢复闭环**」——①启动时 `CompensationStartupRecovery` 把本机历史 worker_id 名下 `PROCESSING` 行重置为 `FAILED`；②运行期 `claim` SQL 接纳 `claim_at < now - lease` 的过期 `PROCESSING` 行；③`worker_registry` 表记录每次启动；详见 [`04-data-layer.md`](./04-data-layer.md) §2.1 |
| Leader Election | `BinlogEntryReaderLeadership` 通过 ZK / Kafka 选主，多实例热备，崩溃自动让位 | **2.0 不引入 `LeaderElection` 抽象**；Redisson 锁仅作为 `DistributedLock` 实现存在于 `orion-lock-redis`；2.1+ 立项 `orion-leader-election` 时再抽象，并独立提供 Redisson / DB 行锁 / ZK 适配 |
| 端到端 Metrics 命名 | `eventuate.cdc.events.sent`/`duplicates`/`event.age`、`replication.lag` | Orion 指标命名采用 `orion.outbox.*` / `orion.event.bus.*` / `orion.compensation.*` 三类，对齐 Micrometer 风格 |
| 健康检查聚合 | `/actuator/health` 聚合 Reader / Publisher / Broker / Leader 状态 | Orion 在 `starter-jpa` / `starter-redis` 中各自提供 `HealthIndicator`，由 starter-all 聚合 |

**不抄部分**（避免过度工程化）：

1. **独立 CDC 进程的 docker-compose 矩阵**：eventuate-cdc 维护 15 个 compose 文件覆盖 Database × Reader × Broker，Orion 内部框架无须如此重的部署矩阵。
2. **Debezium 兼容回退**：`debeziumBinlogOffsetKafkaStore` 是历史包袱，新项目无需。
3. **Binlog/WAL 双协议序列化**：Tram 协议 + Local 协议双向兼容，Orion 单一事件协议即可。
4. **ZK + Curator**：对小规模内部框架过重，Redisson / DB 行锁足够。

> 现阶段 Orion 暂不分拆 CDC 进程，但**抽象上要兼容这条演进路径**。详见 [`08-future-evolution.md`](./08-future-evolution.md)。
