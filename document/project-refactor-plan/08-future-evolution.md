# 08 · 2.1+ 演进附录

> **2026-07-31 状态更新**：[ADR-0008](./adr/0008-unified-event-model-and-bus.md) 已把单总线从
> “未来候选”提升为 2.3 U 线；本文 Polling/CDC 等发布源演进仍是后续范围。下文凡把
> `IntegrationEvent` 写作 OutboxPublisher 目标的内容均是 2.0 历史草案，2.3 应改为读取
> `OutboxDelivery` 快照并调用中性 broker adapter。

> 上级文档：[`../project-refactor-plan.md`](../project-refactor-plan.md)
> 相关：[`02-architecture.md`](./02-architecture.md) §1.1 · [`05-roadmap.md`](./05-roadmap.md) §1

> ⚠️ **本文档为 2.1+ 演进预案，所有接口、配置、模块均不在 2.0 主线交付**。
> 接口草案与配置示例仅作为未来立项时的设计参考，**不会进入 2.0 任何模块**。
> 等到真实业务需求出现时再以独立模块形式落地（如 `orion-outbox-publisher-pipeline`、`orion-leader-election`）。

---

## 1. 发布通道演进路线（CDC / Polling / AFTER_COMMIT）

### 1.1 三种发布模式对比

| 模式 | 描述 | 优点 | 缺点 | 适用 Orion 阶段 |
| --- | --- | --- | --- | --- |
| **A. AFTER_COMMIT 同进程发布** | 业务事务提交后，`EventPublisherListener` 直接调用 `EventBus`，`CompensationScheduler` 兜底重试 | 简单、延迟低；无外部依赖；2.0 已通过启动回放 + lease 过期重 claim 解决"PROCESSING 卡住"问题（见 [`04-data-layer.md`](./04-data-layer.md) §2.1） | 与业务进程共命运（业务部署窗口期间没有发布能力） | **2.0 默认且唯一交付模式** |
| **B. 进程内 Polling Publisher** | 不依赖 AFTER_COMMIT 钩子，专用线程轮询 `outbox_event` 表 | 与业务事务解耦；可水平扩多调度实例 | 延迟 ≥ 轮询间隔；轮询有 DB 压力 | 2.1+ 演进，需立项 `orion-outbox-publisher-pipeline` + `orion-leader-election` |
| **C. 独立 CDC 进程（binlog/WAL）** | 业务进程只写 Outbox 表，独立 CDC 进程读 binlog/WAL 投递 | 业务零负担；毫秒级延迟；天然解耦应用语言/框架 | 部署复杂；需 leader election；offset 管理；要求 DBA 配合开 binlog | 2.2+ 长期演进，仅大规模生产建议 |

> 关键判断：Orion 作为内部框架，**2.0 仅交付 A，不暴露任何 B/C 相关接口**。

### 1.2 演进时的接口草案（2.1+ 立项时再定稿）

下列接口**仅记录设计思路**，不进入 2.0 任何模块；2.1+ 立项时落到独立模块 `orion-outbox-publisher-pipeline`（端口）+ `orion-leader-election`（选举端口）+ 各自适配实现。

```java
// 发布管道入口（2.1+）
public interface OutboxPublisher {
    void publish(OutboxRecord record) throws EventPublishException;
}

// 发布源 Reader 抽象（2.1+，同步签名）
public interface OutboxSourceReader extends AutoCloseable {
    List<OutboxRecord> poll(int batchSize, Duration timeout) throws InterruptedException;
    void acknowledge(String recordId);
    void nack(String recordId, Throwable cause);
    HealthStatus health();
}
// 计划实现：
//   JdbcPollingSourceReader  —— B 模式：定时扫描 outbox_event 表
//   MysqlBinlogSourceReader  —— C 模式：监听 MySQL binlog
//   PostgresWalSourceReader  —— C 模式：监听 Postgres WAL

// CDC 位点存储抽象（2.2+，仅 C 模式需要）
public interface OutboxCursorStore {
    Optional<OutboxCursor> load(String readerId);
    void save(String readerId, OutboxCursor cursor);
}

// Leader 选举抽象（2.1+，B/C 模式启用）
public interface LeaderElection {
    void participate(String role, Runnable onLeaderAcquired, Runnable onLeaderLost);
    boolean isLeader(String role);
    void resign(String role);
}
// 计划实现：Redisson / DB Row Lock / Zookeeper（各自独立模块）
```

> 设计原则备忘：
> 1. 全部接口保持**同步签名**；响应式包装统一交给 `orion-reactive-*`。
> 2. 多实例并发安全已通过 `outbox_event.worker_id + claim_at + claim()` 在 2.0 解决；2.1+ 引入 LeaderElection 是为了"只让一个实例做 Polling/CDC"，与多实例 claim 不重叠。
> 3. C 模式以 binlog/WAL 位点为水位，独立于 `outbox_event.state`，因此需要 `OutboxCursorStore`。
> 4. 立项时同步评估是否把 `OutboxPublisher` 与 `EventBusImplementation` 合并——大概率独立保留，因为它们的失败语义不同（Publisher 关心 Outbox 状态迁移，EventBus 关心 broker ack）。

### 1.3 演进时的配置草案（2.1+ 立项时再定稿）

```yaml
# 仅 2.1+ 演进预案，2.0 不识别这些 key
orion:
  outbox:
    publisher:
      mode: after-commit          # 2.1+：增加 polling；2.2+：增加 external-cdc
      polling:
        interval-ms: 1000
        batch-size: 200
      external-cdc:
        enabled: false
    leader-election:
      provider: redisson          # 2.1+：redisson；可插拔 db-row-lock / zookeeper
      role: orion-outbox-publisher
```

切换路径预案：

- 1.x → 2.0：默认 `after-commit`，行为与 1.x 兼容；`CompensationScheduler` 仍兜底。**2.0 GA 仅支持此模式，配置层无 `publisher.mode` 字段**。
- 2.0 → 2.1（可选）：立项 `orion-outbox-publisher-pipeline` + `orion-leader-election`，加入 `polling` 模式与 `JdbcPollingSourceReader`，应用挂掉不影响其他实例发布。
- 2.1+ → 大规模生产（可选）：立项 `orion-outbox-cdc-service`，加入 `external-cdc` 模式 + 独立 CDC 进程。

### 1.4 与 EventBus SPI 的关系

| 层 | 责任 | 2.0 状态 |
| --- | --- | --- |
| `OutboxSourceReader` | 把"已落库的待发布事件"按顺序产出 | ⏸ 2.1+ |
| `OutboxPublisher` | 把事件转 `IntegrationEvent` + 调用 `EventBus` | ⏸ 2.1+（2.0 由 `EventPublisherListener` 直接调用 `EventBus`，不抽象专门的 Publisher） |
| `EventBusImplementation` | 真正写到 Redis Stream / Kafka / RabbitMQ | ✅ 2.0 |

2.0 形态简化为：`EventPublisherListener`（AFTER_COMMIT 回调）→ `EventBusImplementation.publish()`。
2.1+ 引入 Polling 后才会出现独立的 `OutboxPublisher` 与 `OutboxSourceReader` 分层。

### 1.5 监控指标命名约定（2.0 即落地）

| 指标 | 类型 | 含义 | 2.0 是否使用 |
| --- | --- | --- | --- |
| `orion.outbox.records.published` | Counter | 已成功投递事件数 | ✅ |
| `orion.outbox.records.failed` | Counter | 投递失败事件数 | ✅ |
| `orion.outbox.records.duplicates` | Counter | 启动回放/重试时去重命中数 | ✅ |
| `orion.outbox.record.age` | Timer | 事件从入库到发布的耗时 | ✅ |
| `orion.outbox.compensation.scanned` | Counter | 补偿调度扫描行数 | ✅ |
| `orion.outbox.reader.lag` | Gauge | Reader 待处理事件积压量 | ⏸ 2.1+（需 Polling Reader） |
| `orion.outbox.leader.elected` | Gauge | 当前实例是否持有 leader（0/1） | ⏸ 2.1+（需 LeaderElection） |

命名风格直接对齐 eventuate-cdc 的 `eventuate.cdc.events.sent / duplicates / event.age`，便于已熟悉该生态的运维迁移。

---

## 2. 后续工作（不在 2.0 强约束内）

### 2.1 2.1 演进路线（由真实需求驱动单独立项）

1. **`orion-compiler`（APT）**：编译期生成 `META-INF/orion-metadata.json`，启动期零反射；前置条件为 2.0 `EventTypeRegistry` 稳定后。
2. **`orion-aggregate-naming`（NamedAggregate）**：四元组聚合标识 + 多租户路由；前置条件为存在 ≥2 个 BC 或多租户业务接入。
3. **`orion-event-stream`（完整 DomainEventStream）**：原子事件流 + 批量发布；前置条件为业务需要"一次命令多个事件原子可见"语义。
4. **`orion-reactive-*` 适配模块**：基于 2.0 同步 SPI 的 Reactor 包装，提供 `Mono`/`Flux` API；前置条件为业务侧引入 WebFlux。
5. **`orion-event-bus-kafka` / `-rabbitmq`**：基于 2.0 EventBus SPI 增加适配。**`-kafka` 已由 [ADR-0005](./adr/0005-kafka-event-bus-adapter.md) Accepted 作为 2.1 技术验证立项**（2.1 主线 A，任务清单 [`09-execution-plan-2.1.md`](./09-execution-plan-2.1.md)；技术验证 ≠ 真实多 broker 需求，见 ADR-0005 §2.2）；`-rabbitmq` 仍 2.1+，前置条件为业务侧真实需要 RabbitMQ。
6. **`OpenTelemetry` 接入**：Filter 链自动埋点；前置条件为运维要求统一可观测平台。
7. **`Saga` 模块**：参考 Wow 的 `StatelessSagaDispatcher`，新增 `orion-saga` 支持长事务编排。
8. **`CQRS 投影`**：抽象 `Projection` + `ProjectionStore`，与 `orion-query-*` 配套。**已由 [ADR-0006](./adr/0006-cqrs-projection-abstraction.md) Accepted 作为 2.1 additive 技术验证立项**（与 Kafka adapter 平行的 2.1 主线，任务清单 [`09-execution-plan-2.1-cqrs.md`](./09-execution-plan-2.1-cqrs.md) C0~C6b（+ backlog **C6c** Redis Stream 异步投影 Fidelity）；技术验证 ≠ 真实读写分离需求，见 ADR-0006 §1.1；本期不做 rebuild、前向兼容路径 B 单总线而不触发，见 ADR-0006 §2.5/§2.8）。

### 2.2 2.2+ 长期演进

1. **独立 CDC 进程（`orion-outbox-cdc-service`）**：参考 eventuate-cdc，仅大规模生产需要时启动。
2. **补偿 Dashboard（`orion-compensation-dashboard`）**：补偿可视化、手动重试、死信处理；基于 OpenAPI 自动生成前端。
3. **多语言客户端生成**：基于 OpenAPI / `orion-compiler` 元数据生成 TypeScript / Go 客户端。
4. **数据仓库同步**：参考 `wow-bi`，把 Outbox / EventRecord 投递到数据仓库的标准模板。

### 2.3 2.3 已立项能力与后续边界

2.3 统一事件总线不引入新的 Outbox source mode；仍使用 AFTER_COMMIT happy path + compensation。
它只统一事件模型、发布入口、per-channel 快照和消费类型边界。未来 Polling/CDC 接入时：

- source reader 直接产出已持久化的 `OutboxDelivery`，不得把事件重新转换为 IntegrationEvent；
- publisher 只按快照 channel/target 调用 adapter，不能重新解析 `@Published` 或当前 TopicResolver；
- CDC/Polling 的 offset/leader/部署语义仍需独立 ADR；
- 多 broker 并存、严格 `LOCAL_THEN_DISTRIBUTED` 和 ExternalContractFilter 均不由 U 线顺带实现。
