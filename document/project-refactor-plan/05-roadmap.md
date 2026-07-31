# 05 · 路线图与验证标准

> 上级文档：[`../project-refactor-plan.md`](../project-refactor-plan.md)
> 相关：[`02-architecture.md`](./02-architecture.md) · [`04-data-layer.md`](./04-data-layer.md) · [`07-risks.md`](./07-risks.md)

本文档定义 2.0 GA 的分阶段交付节奏与必须达成的验证标准。
2.1+/2.2+ 演进时间见 [`08-future-evolution.md`](./08-future-evolution.md)。

---

## 1. 分阶段落地路径

> 评审共识：**先测试再改链路**。测试支撑骨架放 P0，可靠性改造必须在测试可回归的前提下进行。
> APT / NamedAggregate / Kafka / CDC / Dashboard 等高阶能力推到 2.0 GA 之后。

```mermaid
gantt
    title Orion 2.0 重构路线
    dateFormat YYYY-MM-DD
    section P0 测试骨架 + 可靠性止血
    orion-test-support 初版 (Fake EventBus + Outbox DSL)  :p00, 2026-06-01, 10d
    orion-integration-test 骨架 (Testcontainers)          :p01, after p00, 7d
    故障注入测试：发布失败、锁失效、消费失败、PROCESSING 卡住 :p02, after p01, 10d
    Outbox 条件更新 + 索引 + lease 过期 claim               :p03, after p02, 10d
    PROCESSING 启动恢复 + worker_registry 表                :p03b, after p02, 7d
    Redis Stream 手动 ACK + DLQ                            :p04, after p02, 10d
    Redisson 锁 isHeldByCurrentThread                      :p05, 2026-06-08, 3d
    InMemoryEventBus 接入现有 EventProcessingStrategy       :p06, after p01, 7d

    section P1 模块切分（兼容旧 starter）
    抽出 orion-api（仅业务契约）                            :p11, after p03, 10d
    抽出 orion-event-core / outbox-core / lock-core         :p12, after p11, 10d
    Starter 拆分 + starter-all 兼容                         :p13, after p12, 14d
    orion-query-{jpa,mongo} 抽出                            :p14, after p11, 14d

    section P2 事件元数据 + Filter 统一
    Filter 链同步抽象（覆盖命令 + 查询）                    :p21, after p13, 14d
    OutboxRecord 增加 event_type / schema_version           :p22, after p13, 7d
    OutboxRecord 增加 stream_id / sequence_no （仅落库）    :p23, after p22, 5d
    EventTypeRegistry + EventUpgrader                       :p24, after p22, 10d
    集成测试加固：版本升级、消费幂等、并发抢占                :p25, after p24, 10d

    section P3 总线合并窗口期 additive 开局（ADR-0003）
    立 ADR-0003 + 回写 ADR-0002（非编码）               :p3a, after p25, 1d
    topic 迁出构造函数 → TopicResolver（接生产点）       :p3b, after p3a, 3d
    @Published 注解 + headers 载体 + 默认值红线           :p3c, after p3b, 3d
    对外事件契约校验（ArchUnit + 启动扫描）               :p3d, after p3c, 3d

    section P3 2.0 GA 收尾
    示例工程拆分 + 业务方升级指南                            :p31, after p25, 10d
    ArchUnit / maven-enforcer 强制依赖方向                  :p32, after p13, 7d
    性能基线 + 文档（架构 / 迁移 / 配置参考）                :p33, after p31, 10d

    section 2.1+ 演进（不阻塞 2.0 GA）
    orion-compiler APT                                      :2026-12-01, 21d
    orion-aggregate-naming (NamedAggregate + 多租户)        :2026-12-22, 21d
    orion-event-stream (完整 DomainEventStream + batch)     :2027-01-12, 21d
    orion-reactive-* (Mono/Flux 适配)                       :2027-01-12, 14d
    orion-event-bus-kafka                                   :2027-02-01, 14d
    orion-projection-* (CQRS 投影抽象 + 双通道参考实现)      :2027-02-01, 21d
    OpenTelemetry 接入                                      :2027-02-01, 14d

    section 2.2+ 长期演进
    orion-outbox-cdc-service (独立 CDC 进程)                :2027-03-01, 30d
    orion-compensation-dashboard                            :2027-04-01, 30d
```

> **2.1 进展**：`orion-event-bus-kafka` 已立项（[ADR-0005](./adr/0005-kafka-event-bus-adapter.md) Accepted，2.1 主线 A），任务清单见 [`09-execution-plan-2.1.md`](./09-execution-plan-2.1.md)；`orion-projection-*`（CQRS 投影抽象）已立项（[ADR-0006](./adr/0006-cqrs-projection-abstraction.md) Accepted，与 Kafka adapter 平行的 additive 主线），任务清单见 [`09-execution-plan-2.1-cqrs.md`](./09-execution-plan-2.1-cqrs.md)；gantt 日期为初版预估，以实际执行为准。

### 阶段交付物

- **P0（测试骨架 + 可靠性止血）**：交付 `orion-test-support` + `orion-integration-test` 骨架，先有回归保护再修 Outbox/Redis/Lock。仅修 bug、补索引、修锁释放，**不影响业务依赖**；可在 1.x 小版本发布。
- **P1（模块切分）**：发布 2.0-M1，新增 `orion-api`（仅业务契约）、`orion-event-core` / `orion-outbox-core` / `orion-lock-core`、`orion-spring-boot-starter-core/jpa/redis`；`orion-spring-boot-starter` 聚合壳（starter-all 角色，保留旧 artifactId）保持兼容。
- **P2（事件元数据 + Filter）**：发布 2.0-M2，OutboxRecord 元数据扩展 + Filter 同步抽象 + EventTypeRegistry；提供从 1.x 到 2.0 的 Outbox 数据迁移脚本。
- **P3 总线合并窗口期 additive 开局**（[ADR-0003](./adr/0003-event-metadata-window.md) Accepted）：承接 ADR-0002 §4 阶段一 additive 部分 + 阶段二——topic 解析收口（P3-1b）+ `@Published` + headers 载体（P3-2a）+ 对外契约校验（P3-2b），全 additive + opt-in，0 DB 迁移、0 类型层级变更。类型合并移出窗口期为受控步骤（[`09-execution-plan-p3.md`](./09-execution-plan-p3.md) §7.1），破坏性阶段三/四保留门禁后里程碑（§7.2）。
- **P3（GA 收尾）**：发布 2.0-GA（双总线），示例工程拆分（已由 P1-8 提前交付）、依赖方向强制约束（已由 P1-1/P1-9 提前交付）、性能基线 harness、迁移指南 / 配置参考 / Lint 排查、文档齐全。**2.0-GA 含 P3-1a 类型合并**（`IntegrationEvent extends DomainEvent`，纯 API 层级、不动发布模型，[ADR-0004](./adr/0004-event-type-hierarchy-merge.md)）；**单总线合并主线（P3-3/P3-4）不并入 2.0-GA**、维持 ADR-0002 §5 门禁。细化执行计划见 [`09-execution-plan-ga.md`](./09-execution-plan-ga.md)。
- **2.1+**：APT、`NamedAggregate`、完整 `DomainEventStream`、Reactor 适配、Kafka 适配，由真实需求驱动单独立项。
- **2.2+**：独立 CDC 进程、补偿 Dashboard，仅大规模生产场景需要时启动。
- **2.2**：SR 线完成全部兼容壳、Query-JPA 与最终 Deprecated 契约退役，作为破坏性退役终点。
- **2.3 U 线**（[ADR-0008](./adr/0008-unified-event-model-and-bus.md) Accepted）：按
  `U0→U1→U3→U4→U2→U5→U6→U7` 交付 per-channel Outbox、单一事务内 publish、中性消费与
  receipt、Integration 家族退役和 LOCAL_FIRST；执行计划见
  [`09-execution-plan-2.x-unified-bus.md`](./09-execution-plan-2.x-unified-bus.md)。

---

## 2. 验证标准

| 类别 | 必须达到 |
| --- | --- |
| 模块依赖 | ArchUnit / `maven-enforcer` 强制 `orion-api` 不依赖 Spring / JPA / Redis；`orion-core` 不依赖任何具体 broker / 存储 |
| 可靠性 | Testcontainers 集成测试：保存聚合 → Outbox INIT → 提交后 SUCCEED；模拟发布失败 → FAILED → 补偿 SUCCEED；Redis stream 消费失败保留 pending |
| 可靠性（PROCESSING 恢复） | kill -9 强杀场景：原 PROCESSING 记录在 5s 内被本机重新发布（启动回放）；双实例场景：worker A lease 过期后 worker B 接管；lease 内 PROCESSING 不被抢占 |
| 并发 | 两个 `CompensationScheduler` 并行运行 1k 条 Outbox，不允许重复发布；分布式锁释放在非持有线程时给出明确异常 |
| 启动 | `starter-core` 启动应用不依赖任何外部中间件；`starter-jpa` 单跑 H2 通过；`starter-redis` 单跑 Redis Testcontainer 通过 |
| 性能基线 | Outbox 补偿 1 万条耗时 < 5s（H2）；命令发起到 AFTER_COMMIT < 50ms（基线由 P0 阶段建立） |
| 兼容性 | 业务代码不改、仅切换 starter artifactId 即可在 2.0-GA 上启动；事件历史数据按 `event_type` 反序列化成功 |
| 文档 | 提供：架构总览、模块依赖图、事件生命周期、Outbox 状态机、Starter 接入指南、迁移指南、配置参考、Lint 报错排查 |

### 2.3 U 线附加验证

| 类别 | 必须达到 |
| --- | --- |
| 事务 | `EventBus.publish` 无活动事务 fail-fast；提交/回滚与全部通道快照同生共死 |
| 迁移 | U2 前旧实例清场，非终态 DISTRIBUTED 快照缺失数为 0；唯一键切换后 roll-forward only |
| 契约 | 所有跨服务事件显式 topic/type/version；无兄弟 application API/Command 依赖 |
| 消费 | 纯 DomainEvent 可经 Redis/Kafka typed dispatch 并按 consumerId 记 receipt |
| LocalFirst | 本地先到、broker 先到、本地失败兜底、异 consumerId 四类反例全部通过 |
| 终态 | Integration 类型/双总线/converter/legacy fallback/生产 `@Deprecated` 全部为零 |
