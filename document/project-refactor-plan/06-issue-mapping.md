# 06 · 关键问题对照表

> 上级文档：[`../project-refactor-plan.md`](../project-refactor-plan.md)
> 相关：[`../project-optimization-report.md`](../project-optimization-report.md) · [`03-abstractions.md`](./03-abstractions.md) · [`04-data-layer.md`](./04-data-layer.md)

本表把 [`../project-optimization-report.md`](../project-optimization-report.md) 中识别出的 25 条问题逐一对位到本次重构方案的落地章节，确保没有遗漏。

| 编号 | 报告问题 | 本方案落地位置 |
| --- | --- | --- |
| 3.1 | Redis Stream auto-ack 丢失重试 | [`03-abstractions.md`](./03-abstractions.md) §4 EventBus SPI + 手动 ACK + DLQ |
| 3.2 (P0) | InMemoryEventBus 未使用 `EventProcessingStrategy` | **P0 直接修复**：在现有 `InMemoryEventBus.publish` 中按 `EventProcessingMode` 选择 strategy（SYNC/ASYNC/AUTO），补单元测试；不引入 Filter 抽象 |
| 3.2 (P2) | 事件分发缺少统一拦截位 | **P2 统一重构**：[`03-abstractions.md`](./03-abstractions.md) §2 Filter 链覆盖命令/查询/事件，`DispatcherFilter` 内根据元数据决策派发模式，`EventProcessingStrategy` 退化为 Filter 内部实现细节 |
| 3.3 | Outbox 缺组合索引 | [`04-data-layer.md`](./04-data-layer.md) §1 `idx_outbox_state_retry` + `idx_outbox_state_time` |
| 3.4 | Outbox 状态迁移并发抢占 | [`03-abstractions.md`](./03-abstractions.md) §3 + [`04-data-layer.md`](./04-data-layer.md) §2 条件更新 + `worker_id` 抢占 + lease 过期重 claim |
| 3.5 | Redis 锁释放未判持有线程 | `orion-lock-redis` 改用 `isHeldByCurrentThread()` |
| 3.6 | `JpaDomainEventStore` 未接入主链 | [`03-abstractions.md`](./03-abstractions.md) §3 + [`02-architecture.md`](./02-architecture.md) §4：`DomainEventStore` 改为 starter-jpa 可选开关 `orion.event-store.enabled` |
| 4.1 | infrastructure → outbox-jpa 反向依赖 | [`02-architecture.md`](./02-architecture.md) §1 + [`03-abstractions.md`](./03-abstractions.md) §3：`OutboxEventStore` 定义在 `orion-outbox-core`（非 `orion-api`） |
| 4.2 | Starter 全家桶 | [`02-architecture.md`](./02-architecture.md) §4 拆 starter，新增 starter-all 保持兼容 |
| 4.3 | Command/Query 抽象不对称 | [`03-abstractions.md`](./03-abstractions.md) §1：`@QueryHandler` 注解 + 运行期反射注册（2.0）；APT 注册推迟到 2.1+ |
| 5.1 | 查询工具污染 core | [`02-architecture.md`](./02-architecture.md) §1 拆 `orion-query-jpa` / `orion-query-mongo` |
| 5.2 | Outbox 抽象分散 | [`03-abstractions.md`](./03-abstractions.md) §3 统一到 `orion-outbox-core` |
| 6.1 | MongoQueryBuilder / QuerydslWrapper 体积大 | 拆模块后逐步收敛 API（详见 [`04-data-layer.md`](./04-data-layer.md) §3） |
| 6.2 | `ReadDb`/`QueryDslHelper` 废弃却注册 | 拆模块后默认不注册，提供迁移指南 |
| 6.3 | 反射读取版本号 | [`03-abstractions.md`](./03-abstractions.md) §3 把版本通过 `OutboxRecord.schemaVersion()` 与 `OutboxRecord.eventType()` 一等字段显式传递（不再反射，也不塞进 payload） |
| 7.1 | 表索引缺失 | [`04-data-layer.md`](./04-data-layer.md) §1 |
| 7.2 | find + save 状态迁移 | [`03-abstractions.md`](./03-abstractions.md) §3 + [`04-data-layer.md`](./04-data-layer.md) §2 |
| 8.1 | Redis 发布端忽略 properties | EventBus SPI 默认从 `RedisStreamProperties` 构造 stream key |
| 8.2 | `LockConfig` 缺 leaseTime | 抽象 `LockSpec(waitTime, leaseTime, unit, fair)`；默认 lease 30s |
| 9.1 | 示例明文密码 / ddl-auto:update | `orion-example` 改用 `${ORION_DB_PASSWORD}`，`ddl-auto=validate` |
| 9.2 | JSON 反序列化绑定类名 | [`03-abstractions.md`](./03-abstractions.md) §5 `EventTypeRegistry` + `allowed-packages` |
| 10.1 | 缺完整事件链路集成测试 | `orion-integration-test` 模块 + Testcontainers（详见 [`05-roadmap.md`](./05-roadmap.md) §1 P0） |
| 10.2 | 缺并发与故障注入测试 | 同上，配合 `Awaitility` + 注入失败 EventBus |
| 11 | 性能瓶颈 | 索引 + 条件更新 + Snowflake 压测纳入 `orion-integration-test` |
| 12 | 事务/缓存/并发风险 | 保留 [`../project-optimization-report.md`](../project-optimization-report.md) §3.3 中事务约束，新增"非事务保存"显式 fast-fail |
| 13 | 命名规范（`constans` 等） | 重构窗口统一改名，并通过 `package-info` 标注废弃 |
