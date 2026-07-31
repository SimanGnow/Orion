# Orion 重构方案（总纲）

> 本文档是 Orion 2.0 重构方案的**索引**。详细内容拆分为 `project-refactor-plan/` 目录下的 8 个子文档。
> 文档结合 [`project-architecture-analysis.md`](./project-architecture-analysis.md) 与 [`project-optimization-report.md`](./project-optimization-report.md)
> 的现状结论，参考 **eventuate-tram-core**（Java，DDD + 多 Broker Outbox）、**eventuate-cdc**（独立 CDC 进程）、
> **Wow**（Kotlin，DDD + CQRS + EventSourcing）三个生产级项目的设计经验，给出 Orion 的目标架构与分阶段落地路径。
>
> 适用范围：Orion 1.x → 2.x 主版本重构。

---

## 1. 文档导航

| # | 文档 | 内容 |
| --- | --- | --- |
| 01 | [`参考项目核心抽取`](./project-refactor-plan/01-references.md) | eventuate-tram / Wow / eventuate-cdc 各项设计的借鉴方向与 2.0 / 2.1+ 归属 |
| 02 | [`架构、模块与 Starter`](./project-refactor-plan/02-architecture.md) | 2.0 模块清单、依赖方向图、CI 强制约束、Starter 拆分细节、配置示例 |
| 03 | [`关键抽象设计`](./project-refactor-plan/03-abstractions.md) | `orion-api` 契约、Filter 链、`OutboxEventStore`、`EventBusImplementation`、`EventTypeRegistry` |
| 04 | [`数据层调整与代码迁移`](./project-refactor-plan/04-data-layer.md) | 表结构变更、关键 SQL 模式、Flyway 升级与回滚、字段双写期 |
| 05 | [`路线图与验证标准`](./project-refactor-plan/05-roadmap.md) | P0 → P3 分阶段 Gantt 图、阶段交付物、验证基线 |
| 06 | [`关键问题对照表`](./project-refactor-plan/06-issue-mapping.md) | 优化报告 25 条问题与本方案落地章节一一对照 |
| 07 | [`风险与对策`](./project-refactor-plan/07-risks.md) | 范围蔓延、API 同步签名、字段闲置等主要风险 |
| 08 | [`2.1+ 演进附录`](./project-refactor-plan/08-future-evolution.md) | CDC / Polling / LeaderElection / NamedAggregate / APT 等高阶能力的演进预案 |
| 09 | [`实施计划（P0/P1 可执行任务清单）`](./project-refactor-plan/09-execution-plan.md) | P0（9 个）+ P1（9 个）共 18 个可分派 todo 任务（含影响文件、验收标准、依赖图）；P2+ 仅保留里程碑 |
| 09-P2 | [`P2 实施计划`](./project-refactor-plan/09-execution-plan-p2.md) | P2 可执行任务清单（事件元数据 + Filter 链统一） |
| 09-P3 | [`P3 实施计划（窗口期 additive 开局）`](./project-refactor-plan/09-execution-plan-p3.md) | P3 本期任务清单（topic 解析收口 / `@Published` + headers / 契约校验）+ 受控步骤 §7.1 + 门禁后里程碑 §7.2；承接 [ADR-0003](./project-refactor-plan/adr/0003-event-metadata-window.md) |
| 09-P3-1a | [`P3-1a 实施计划（受控类型合并）`](./project-refactor-plan/09-execution-plan-p3-1a.md) | 受控半破坏步骤：`IntegrationEvent extends DomainEvent` 类型合并（4 任务，含前置路由审计 + `default` 兜底 + converter 降级）；承接 09-P3 §7.1 + [ADR-0004](./project-refactor-plan/adr/0004-event-type-hierarchy-merge.md) Accepted |
| 09-2.1 | [`2.1 实施计划（Kafka adapter 主线）`](./project-refactor-plan/09-execution-plan-2.1.md) | 2.1 主线任务清单（`orion-event-bus-kafka` 适配器 K0~K6，additive / 零 SPI 改动）；承接 [ADR-0005](./project-refactor-plan/adr/0005-kafka-event-bus-adapter.md) Accepted |
| 09-2.1-CQRS | [`2.1 实施计划（CQRS 投影主线）`](./project-refactor-plan/09-execution-plan-2.1-cqrs.md) | 与 Kafka adapter 平行的 2.1 additive 主线（`orion-projection-core`/`-jpa` 投影抽象 C0~C6，双通道参考实现 / 不做 rebuild / 前向兼容单总线）；承接 [ADR-0006](./project-refactor-plan/adr/0006-cqrs-projection-abstraction.md) Accepted |
| 09-2.3-U | [`2.3 统一事件总线执行计划`](./project-refactor-plan/09-execution-plan-2.x-unified-bus.md) | U0～U7：per-channel Outbox、事务内单入口、中性消费/receipt、Integration 退役、LOCAL_FIRST 与终态门禁；承接 [ADR-0008](./project-refactor-plan/adr/0008-unified-event-model-and-bus.md) |
| 10 | [`领域事件 vs 集成事件 — 三家对比与 Orion 取舍`](./project-refactor-plan/10-event-model-comparison.md) | Wow / eventuate-tram / Orion 三种事件模型与历史决策；当前 2.3 路径 B+ 结论 |

---

## 2. 重构目标

> **2.0 主线明确收窄**：聚焦「可靠性止血 + 模块边界拆分 + 事件元数据扩展 + 测试支撑前置」四件事。
> 编译期元数据、`NamedAggregate` 多租户、`DomainEventStream` 原子事件流、多 Broker、独立 CDC 进程、补偿 Dashboard
> 等高阶能力一律放到 **2.1+ 演进路线**（详见 [`08-future-evolution.md`](./project-refactor-plan/08-future-evolution.md)），
> 由真实业务需求驱动，不阻塞 2.0 GA。

| 维度 | 当前痛点 | 2.0 重构目标 |
| --- | --- | --- |
| 模块边界 | `infrastructure` 反向依赖 `outbox-jpa`，`core` 因 QueryDSL 携带技术依赖 | 严格依赖倒置：业务契约入 `orion-api`，每类基础设施端口入各自 `*-core`，技术实现位于叶子节点 |
| 业务接入 | starter 全家桶聚合，业务必须引入全部实现 | 按 feature 拆分 starter，可只用 Mediator/JPA/Redis |
| 抽象一致性 | `Command` 有 `@CommandHandler`，`Query` 无对应注解；事件链路与 EventStore 半接 | 命令/查询/事件三类请求统一抽象，`@QueryHandler` 补齐，事件链路与事件存储清晰二选一或并存 |
| 可靠性 | Outbox find+save、Redis auto-ack、lock release 未判持有线程 | 条件更新、手动 ACK + pending retry、锁释放校验 |
| 多 Broker / 多存储 | 仅 Redis Stream + JPA，扩展需大改 | SPI 模式 + Properties 切换；2.0 仍只交付 Redis + JPA，但接口层为后续 Kafka/Mongo 留位 |
| 事件元数据 | 反射读取版本号、ClassName 强绑定 | 显式 `event_type` + `schema_version` + `stream_id` + `sequence_no` 四字段；解耦 Java 类名；不引入完整 DomainEventStream/APT |
| 可观测 | 缺补偿可视化、事件流追踪 | 标准化 metrics 命名（`orion.outbox.*` 等），HealthIndicator 拆分；Dashboard 留到 2.2+ |
| 测试 | 单元测试为主，无完整事件链路集成测试 | **P0 优先**交付 `orion-test-support` 与 `orion-integration-test`，先建测试再改链路 |

### 2.1 2.0 不做什么（防止范围蔓延）

| 推迟到 | 能力 | 推迟原因 |
| --- | --- | --- |
| 2.1 | `orion-compiler`（APT 生成 `META-INF/orion-metadata.json`） | 当前规模反射扫描成本可接受；先用稳定的 EventTypeRegistry 解决类名耦合即可 |
| 2.1 | `NamedAggregate` 四元组 + 多租户路由 | Orion 现无多 BC / 多租户场景，提前引入会拖累简单业务 |
| 2.1 | `DomainEventStream` 原子事件流 | 当前业务事件多为「一次命令一个事件」，原子流收益不显著；2.0 用 `stream_id + sequence_no` 元数据预留扩展位 |
| 2.1（在建） | `orion-event-bus-kafka` | 已由 [ADR-0005](./project-refactor-plan/adr/0005-kafka-event-bus-adapter.md) Accepted 作 2.1 技术验证立项（技术验证 ≠ 真实需求，见 ADR-0005 §2.2） |
| 2.1+ | `orion-event-bus-rabbitmq` | 业务尚未真实提需求；SPI 准备好即可 |
| 2.1 | `orion-reactive-*` 适配模块 | 2.0 基础 API 保持同步签名，避免 Reactor 成为强依赖 |
| 2.1 | `OutboxSourceReader` / `OutboxCursorStore` / `LeaderElection` 抽象 | 2.0 仅交付 AFTER_COMMIT 模式，不暴露 CDC/Polling 接口；2.1+ 立项 `orion-outbox-publisher-pipeline` 时再定义 |
| 2.2 | 独立 CDC 进程（`orion-outbox-cdc-service`） | 仅大规模生产需要；2.0 默认 AFTER_COMMIT + 补偿调度 |
| 2.2 | 补偿 Dashboard | 先用日志 + Metrics 排查，UI 由真实运维痛点驱动 |

---

## 3. 关键里程碑概览

> 详细 Gantt 图与阶段交付物见 [`05-roadmap.md`](./project-refactor-plan/05-roadmap.md)。

| 阶段 | 时间窗口 | 主线交付物 | 版本 |
| --- | --- | --- | --- |
| **P0** 测试骨架 + 可靠性止血 | 2026-06-01 起 ~5 周 | `orion-test-support` / `orion-integration-test` 骨架；Outbox 条件更新；Redis 手动 ACK；Lock 修复 | 1.x 小版本 |
| **P1** 模块切分 | P0 之后 ~6 周 | `orion-api` 抽出；`orion-event-core` / `orion-outbox-core` / `orion-lock-core` 抽出；Starter 拆分 | 2.0-M1 |
| **P2** 事件元数据 + Filter 统一 | P1 之后 ~5 周 | OutboxRecord 元数据扩展；Filter 同步抽象；EventTypeRegistry | 2.0-M2 |
| **P3** GA 收尾 | P2 之后 ~3 周 | 示例工程拆分；依赖方向强制约束；性能基线；文档齐全 | **2.0-GA** |
| **2.1+** | 2026 Q4 起 | APT、NamedAggregate、完整 EventStream、Reactor、Kafka、OpenTelemetry（按需立项） | 2.1+ |
| **2.2** | 2026-07 | SR 破坏性退役终态：壳、Query-JPA 与生产 Deprecated 清零 | 2.2 |
| **2.3 U 线** | 2026-07-31 起 | 统一 DomainEvent + `@Published`、单一事务内 EventBus、per-channel Outbox、中性消费/receipt、LOCAL_FIRST | 2.3 |
| **后续** | 按需 | 独立 CDC 进程、补偿 Dashboard（仅大规模生产场景） | 2.3+ |

---

## 4. 配套文档

- [`project-architecture-analysis.md`](./project-architecture-analysis.md) —— 当前架构梳理（输入材料）
- [`project-optimization-report.md`](./project-optimization-report.md) —— 25 条优化建议（输入材料）

---

## 5. 一句话总结

> Orion **2.0 主线**通过「**API/实现分离 + 三段端口拆分（event-core/outbox-core/lock-core） + 同步 SPI + 事件元数据扩展 + 测试支撑前置**」五条主干，
> 在保持现有业务语义的前提下，把"事件可靠性"、"模块边界"、"按需接入"、"回归保护"四件事一次性补齐；
> **2.1+ 主线**再按真实需求引入 NamedAggregate、完整 DomainEventStream、APT、Reactor 适配、Kafka 适配；
> **2.2** 已完成兼容债退役；**2.3** 按 ADR-0008 收敛统一事件模型与单一总线；
> 后续仍保留独立 CDC 进程与补偿 Dashboard 的演进位。
