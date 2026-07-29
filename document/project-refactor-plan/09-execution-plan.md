# 09 · 实施计划（P0/P1 可执行任务清单）

> 上级文档：[`../project-refactor-plan.md`](../project-refactor-plan.md)
> 相关：[`05-roadmap.md`](./05-roadmap.md)（路线图与验证标准） · [`06-issue-mapping.md`](./06-issue-mapping.md)（问题对照）

**Goal:** 完成 Orion 2.0-M1：可靠性闭环 + 模块边界拆分。

**Architecture:** 两阶段推进——**P0** 在不重构模块前提下修可靠性 bug 并建立测试支撑（产出 1.x 小版本 / 2.0-M0）；**P1** 抽出 `orion-api` 与三个 `*-core` 端口、拆分 starter（产出 2.0-M1）。P2+ 仅作里程碑跟踪。

**Tech Stack:** Java 21、Spring Boot 3.3.6、Maven multi-module、JUnit 5 + AssertJ + Mockito、**Testcontainers**（P0 引入）、Redisson、Spring Data JPA、Spring Data Redis。

**任务粒度约定：**
- P0/P1 每条 = 1 个可分派 todo（预估 1-3 天工作量），含**影响文件、验收标准、依赖、引用文档**。
- **不**包含具体 commit 步骤、TDD 单步指令——实施时由开发者自行采用 TDD。
- P2+ 仅保留里程碑级别描述，待业务信号确认后再细化。

> **2.1 主线（已确认）**：Kafka adapter（A）——任务清单 K0~K6 见 [`09-execution-plan-2.1.md`](./09-execution-plan-2.1.md)，承接 [`adr/0005-kafka-event-bus-adapter.md`](./adr/0005-kafka-event-bus-adapter.md) Accepted。

> **2.x 壳退役（SR-0 已裁决·ADR-0007）**：`@Deprecated` 兼容壳整批退役（`orion-redis` / `orion-infrastructure` 壳模块 + `orion-core` 别名集群 + jpa/query 残留壳）——任务清单 SR-0/SR-1(可并行)→ SR-2 → SR-3a/3b → SR-4a → SR-4c → SR-4b-a → SR-4b-b 见 [`09-execution-plan-2.x-shim-retirement.md`](./09-execution-plan-2.x-shim-retirement.md)。破坏性变更，**不入 2.1 additive 主线**，SR-1 可启动，SR-2+ 须 2.1 GA 后。

---

## Chunk 1: P0 测试骨架 + 可靠性止血（~5 周，2026-06-01 起）

> **关键约束**：测试支撑（P0-1 / P0-2）必须先于可靠性改造（P0-3+）落地，保证后续改造有回归保护。
> 所有改动在**现有模块**内完成，**不**新建模块、**不**移动文件。

### P0-1 引入 Testcontainers + 新建 `orion-integration-test` 模块骨架

- **范围**：在父 pom 注册新模块 `orion-integration-test`；引入 Testcontainers BOM；提供 MySQL + Redis 容器 fixture 与一个 smoke test，验证容器化基础可用。
- **影响文件**：
  - 修改 `pom.xml`（父 pom）：`<modules>` 增加 `orion-integration-test`
  - 修改 `orion-bom/pom.xml`：增加 Testcontainers BOM 版本管理
  - 新建 `orion-integration-test/pom.xml`（依赖 `orion-spring-boot-starter` + Testcontainers + JUnit 5）
  - 新建 `orion-integration-test/src/test/java/com/orion/it/fixture/MySqlContainerFixture.java`
  - 新建 `orion-integration-test/src/test/java/com/orion/it/fixture/RedisContainerFixture.java`
  - 新建 `orion-integration-test/src/test/java/com/orion/it/smoke/ContainerSmokeTest.java`
- **验收标准**：
  - `mvn -pl orion-integration-test test` 通过；MySQL + Redis 容器各被拉起一次。
  - 容器 fixture 支持 `@Container` 静态字段复用（避免每测试一次容器开销）。
  - 提供 `Testcontainers` Maven profile（默认开启，CI 可关）。
- **依赖**：无。
- **引用**：[`05-roadmap.md`](./05-roadmap.md) Gantt `p01`。

---

### P0-2 新建 `orion-test-support-core` + `orion-test-support-jpa` 双层模块骨架

- **范围**：测试支撑 DSL 拆为两层，避免**仅需 `FakeEventBus`** 的业务测试被迫拉入 JPA：
  - `orion-test-support-core`：纯 EventBus / Mediator / Awaitility DSL，**不依赖** JPA / Redis；
  - `orion-test-support-jpa`：Outbox 状态断言、`OutboxEvent` 实体辅助；依赖 `orion-test-support-core` + `orion-jpa`。
- **影响文件**：
  - 修改 `pom.xml`：注册 `orion-test-support-core` + `orion-test-support-jpa`
  - 新建 `orion-test-support-core/pom.xml`（依赖：`orion-core` + AssertJ + Awaitility + JUnit 5；**禁止** JPA/Spring Data）
  - 新建 `orion-test-support-core/src/main/java/com/orion/test/eventbus/FakeIntegrationEventBus.java`
  - 新建 `orion-test-support-core/src/main/java/com/orion/test/eventbus/FakeDomainEventBus.java`
  - 新建 `orion-test-support-core/src/main/java/com/orion/test/wait/OrionAwaitility.java`
  - 新建 `orion-test-support-jpa/pom.xml`（依赖：`orion-test-support-core` + `orion-jpa` + `orion-outbox-jpa` + AssertJ）
  - 新建 `orion-test-support-jpa/src/main/java/com/orion/test/jpa/outbox/OutboxAssertions.java`
  - 新建 `orion-test-support-jpa/src/main/java/com/orion/test/jpa/outbox/OutboxRowFixtures.java`
- **验收标准**：
  - **P0 阶段（本任务）**：`orion-test-support-core/pom.xml` **直接依赖列表**不出现 `spring-data-jpa` / `spring-data-redis` / `mysql` / `h2` / `jakarta.persistence-api` / `jakarta.persistence-jakarta`；源码不 import `jakarta.persistence.*` / `org.springframework.data.*` 包（通过简单 grep 校验）。
  - **P1 阶段（P1-3 之后追加验收）**：`mvn -pl orion-test-support-core dependency:tree` 中**不出现** `jakarta.persistence` / `spring-data-jpa` / `mysql` / `h2` / `spring-data-redis` 任何 transitive 节点。（当前 `orion-core/pom.xml` 仍把 `spring-data-commons` / `jakarta.persistence-api` / `querydsl-jpa` 作为 `provided` 引入，需等 P1-5 抽出 `orion-query-jpa` + P1-3 抽出 `orion-event-core` 等步骤完成后，core 的 provided 依赖才会真正瘦身。）
  - `OutboxAssertions.assertEventually(eventId).reachesState(SUCCEED, within(5s))` 在 `orion-test-support-jpa` 中可用。
  - 自我测试覆盖 ≥ 80%（两个模块各自的单元测试）。
- **依赖**：P0-1（Testcontainers 已就位，可在 jpa 子模块自测中验证）。
- **引用**：[`05-roadmap.md`](./05-roadmap.md) Gantt `p00`。

---

### P0-3 Outbox 状态机迁移 + 条件更新 + `worker_id`/`claim_at`

- **范围**：把 `JpaOutboxEventService` 从 "find + save + @Version" 改为条件 UPDATE。状态枚举 `PREPARED → PROCESSING` 同步重命名，对齐 [`03-abstractions.md`](./03-abstractions.md) 的 `OutboxState`。新增 `worker_id`、`claim_at` 列与 `OutboxAdmin` 抢占接口。
- **影响文件**：
  - 修改 `orion-core/src/main/java/com/orion/core/outbox/OutboxEventEntity.java`（枚举 `PREPARED` → `PROCESSING`）
  - 修改 `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/entity/OutboxEvent.java`（新增 `workerId`、`claimAt` 字段）
  - 修改 `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/repository/OutboxEventRepository.java`（增加 `@Modifying` 条件 UPDATE 方法：`claim(...)`、`markSucceed(...)`、`markFailed(...)`、`recoverStaleProcessing(...)`）
  - 修改 `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/service/JpaOutboxEventService.java`（去掉 find + save，改为调 repository 条件 UPDATE，依据返回行数判断成功）
  - 修改 `orion-outbox/orion-outbox-core/src/main/java/com/orion/outbox/core/service/OutboxEventService.java`（接口签名增加 `workerId` 参数 + `recoverStaleProcessing`）
  - 新建 `orion-outbox/orion-outbox-jpa/src/main/resources/db/migration/V2_0_0_010__outbox_processing_state.sql`（重命名状态值 + ADD COLUMN worker_id / claim_at）
  - 修改 `orion-outbox/orion-outbox-jpa/src/test/...`（补全 service 层并发 / 状态迁移测试）
- **验收标准**：
  - 并发场景：2 个线程同时 `claim` 同一 outbox id，仅 1 个返回 `1`，另一个返回 `0`。
  - 历史 `PREPARED` 数据通过 Flyway 自动迁移为 `PROCESSING`。
  - 取消 `@Version`（不再使用 JPA 乐观锁）；改为 SQL 条件 + worker_id 抢占。
  - 集成测试覆盖：保存聚合 → outbox INIT → claim 成功 → markSucceed → 状态 SUCCEED。
- **依赖**：P0-1（Testcontainers）、P0-2（断言 DSL）。
- **引用**：[`03-abstractions.md`](./03-abstractions.md) §3、[`04-data-layer.md`](./04-data-layer.md) §2、[`06-issue-mapping.md`](./06-issue-mapping.md) 3.4 / 7.2。

> **注意**：本任务包含状态枚举重命名，是一处 breaking change。`orion-spring-boot-starter` 文档需说明升级时业务自定义 handler 中如使用了 `EventState.PREPARED` 需替换。

---

### P0-4 PROCESSING 卡住的恢复闭环（启动回放 + lease 过期重 claim + `worker_registry`）

- **范围**：实现 [`04-data-layer.md`](./04-data-layer.md) §2.1 描述的三条恢复路径：①启动期回放；②运行期 lease 过期重 claim；③`OutboxAdmin.recover(workerId)` 手工恢复。
- **影响文件**：
  - 修改 `orion-outbox/orion-outbox-jpa/src/main/resources/db/migration/V2_0_0_020__worker_registry.sql`（建表）
  - 新建 `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/entity/WorkerRegistryRecord.java`
  - 新建 `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/repository/WorkerRegistryRepository.java`
  - 新建 `orion-core/src/main/java/com/orion/core/outbox/WorkerIdGenerator.java`（生成 `${HOSTNAME}#${UUID}`）
  - 新建 `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/recovery/CompensationStartupRecovery.java`（`@PostConstruct` 执行启动回放；`@PreDestroy` 标记 exited_at）
  - 修改 `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/scheduler/CompensationScheduler.java`（调用带 `leaseExpiredBefore` 参数的 claim）
  - 修改 `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/scheduler/OutboxSchedulerProperties.java`（增加 `leaseMs` 默认 30000）
  - 新建 `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/admin/OutboxAdmin.java`（暴露手工 `recover(workerId)`）
- **验收标准**（须在 `orion-integration-test` 内验证）：
  - kill -9 强杀场景：原 PROCESSING 记录在重启后 5s 内被本机重新发布。
  - 双实例并发场景：worker A 持有 lease 后 30s 不动作，worker B 在第 31s 能成功 claim 同一记录。
  - lease 未过期：worker B 在第 25s claim 同一记录返回 `0`（不被抢占）。
  - `OutboxAdmin.recover(workerId)` 调用后，指定 workerId 名下 PROCESSING 全部转 FAILED。
- **依赖**：P0-3。
- **引用**：[`04-data-layer.md`](./04-data-layer.md) §2.1 / §2.2、[`05-roadmap.md`](./05-roadmap.md) §2 「可靠性（PROCESSING 恢复）」行。

---

### P0-5 Outbox 补偿查询索引补齐

- **范围**：补 `idx_outbox_state_retry`、`idx_outbox_state_time`、`idx_outbox_state_claim` 三个 outbox_event 复合索引，并对 `event_record.event_id` 升级唯一索引。
  > 注：`idx_outbox_state_claim (state, claim_at, id)` 由 review followup 补入，专门支撑 P0-4 lease-aware findNextRetry 中 `state = PROCESSING AND claim_at < lease_expired_before` 分支；原计划仅列两索引，但 `idx_outbox_state_time` 不含 `claim_at` 列，不能真正支撑 lease 过期扫描。
- **影响文件**：
  - 新建 `orion-outbox/orion-outbox-jpa/src/main/resources/db/migration/V2_0_0_030__outbox_indexes.sql`
  - 修改 `orion-jpa/src/main/resources/db/migration/V2_0_0_040__event_record_unique.sql`（如未存在则建立；DROP INDEX 用 information_schema 探测 + PREPARE 兼容「索引存在 / 索引不存在」两种历史环境）
  - 修改 `OutboxEvent.java` 实体的 `@Index` 注解，与 Flyway 对齐
- **验收标准**：
  - 真实补偿查询 `EXPLAIN` 烟囱：能正确产出 plan（验证 SQL 与 schema 兼容），不强制断言优化器选择（小数据集下 MySQL 可能选 ALL）。
  - 三个复合索引各自由 `FORCE INDEX` 测试证明可被优化器实际使用（避免「索引存在但优化器永不选」的死指标）。
  - `event_record` 重复 `event_id` 插入抛 `DataIntegrityViolationException`。
  - 索引添加使用 `ALGORITHM=INPLACE, LOCK=NONE`（MySQL）；脚本 header 注明 Postgres 应改为 `CONCURRENTLY`。
  - 迁移脚本真实执行 IT（`ScriptUtils.executeSqlScript` + `ddl-auto=none` baseline schema），验证脚本真升级路径而非仅实体注解 ddl-auto 结果。
- **依赖**：P0-3（先有 `state` 字段语义稳定再加复合索引）。
- **引用**：[`04-data-layer.md`](./04-data-layer.md) §1、[`06-issue-mapping.md`](./06-issue-mapping.md) 3.3 / 7.1。

---

### P0-6 Redisson 锁释放修复 `isHeldByCurrentThread`

- **范围**：`RedisDistributedLock.release()` 改为 `rLock.isHeldByCurrentThread()` 判断；释放非持有锁时抛 `OrionLockException`（不再静默吞）。
- **影响文件**：
  - 修改 `orion-redis/src/main/java/com/orion/redis/lock/RedisDistributedLock.java`（line 46-56）
  - 新建 `orion-redis/src/test/java/com/orion/redis/lock/RedisDistributedLockReleaseTest.java`
- **验收标准**：
  - 线程 A 加锁、线程 B 调 release → 抛 `OrionLockException("锁未被当前线程持有")`。
  - 线程 A 加锁、A 自己 release → 正常释放。
  - 锁过期后再 release → 不抛异常但记录 WARN 日志。
- **依赖**：P0-1（Testcontainers Redis 已就位）。
- **引用**：[`06-issue-mapping.md`](./06-issue-mapping.md) 3.5、[`../project-optimization-report.md`](../project-optimization-report.md) §3.5。

---

### P0-7 Redis Stream 手动 ACK + XPENDING/XAUTOCLAIM 恢复 + DLQ

- **范围**：消费成功才 `XACK`；失败保留 pending 不 ACK；新增独立 `RedisStreamPendingRecoveryScheduler`，周期性 `XAUTOCLAIM` 接管 idle 时间过长的 pending entry 重新投递；投递次数 ≥ `maxDeliveryCount` 时写 DLQ 并 ACK。
- **关键设计点**：
  - Redis Consumer Group 不会让普通 `receive` 自动重投 PEL（Pending Entries List）中的旧消息——必须通过 `XPENDING` + `XCLAIM` / `XAUTOCLAIM` 显式抢回。
  - 不依赖单个 listener 线程恢复 pending，而是引入**独立调度**（`@Scheduled`，可关）：
    - 扫描周期由 `orion.redis.stream.recovery.scan-interval-ms` 控制（默认 30s）；
    - `min-idle-time-ms`（默认 60s）：仅恢复 idle 超过该时长的 pending entry，避免与活跃 consumer 抢消息；
    - 每次最多接管 `batch-size`（默认 100）条。
  - 投递次数读自 `XPENDING` 返回的 `deliveryCount`；超过阈值的 entry 在 recovery scheduler 内直接转 DLQ stream + `XACK`，不再返还给 listener。
- **影响文件**：
  - 修改 `orion-redis/src/main/java/com/orion/redis/config/RedisStreamConsumerAutoConfig.java`（line 73：`receiveAutoAck` → `receive`）
  - 修改 `orion-redis/src/main/java/com/orion/redis/bus/RedisStreamListener.java`（增加 `acknowledge(messageId)` 调用，仅在业务返回成功后执行）
  - 新建 `orion-redis/src/main/java/com/orion/redis/bus/RedisStreamPendingRecoveryScheduler.java`（`@Scheduled` 周期任务，调用 `StreamOperations.claim` / `xautoClaim`）
  - 新建 `orion-redis/src/main/java/com/orion/redis/bus/DeadLetterPublisher.java`（封装 DLQ stream 写入 + 原 entry XACK）
  - 修改 `orion-redis/src/main/java/com/orion/redis/config/properties/RedisStreamProperties.java`（增加 `maxDeliveryCount=5`、`dlqSuffix=.dlq`、`recovery.scanIntervalMs=30000`、`recovery.minIdleTimeMs=60000`、`recovery.batchSize=100`、`recovery.enabled=true`）
  - 新建 `orion-redis/src/test/java/com/orion/redis/bus/RedisStreamPendingRecoveryTest.java`（mock RedisTemplate，验证 XAUTOCLAIM 调用与 DLQ 转出逻辑）
- **验收标准**（Testcontainers Redis 实测，写入 `orion-integration-test`）：
  - 业务消费成功 → `XPENDING` 计数为 0；DLQ 长度 0。
  - 业务消费抛异常 → 消息保留在 PEL；recovery scheduler 在 `min-idle-time-ms` 之后通过 `XAUTOCLAIM` 接管并重新投递（同一 listener 再次接收到该消息）。
  - 投递次数累计达到 `maxDeliveryCount` → 消息出现在 `{streamKey}.dlq`，原 stream `XPENDING` 中该消息清空。
  - **Consumer 崩溃场景**：kill listener 容器后重启，原 PEL 中消息在 `min-idle-time-ms + scan-interval-ms` 内被自动接管，不需要人工干预。
  - recovery scheduler 关闭（`orion.redis.stream.recovery.enabled=false`）时，pending 不会被自动接管（提供给业务方退路）。
- **依赖**：P0-1（Redis 容器）。
- **引用**：[`03-abstractions.md`](./03-abstractions.md) §4、[`06-issue-mapping.md`](./06-issue-mapping.md) 3.1、[`../project-optimization-report.md`](../project-optimization-report.md) §3.1。

> **背景说明**：Redis Streams 的 PEL 模型与 Kafka 不同——未 ACK 消息**不会**因为 consumer 重新 poll 而自动重投，只能由当前 consumer 或其他 consumer 通过 `XCLAIM` / `XAUTOCLAIM` 显式接管。
> 因此「不 ACK + 等待重投」这种 Kafka 风格的简化模型在 Redis Streams 上**不成立**，必须配套 recovery scheduler。

---

### P0-8 InMemoryEventBus 接入现有 `EventProcessingStrategy`

- **范围**：`InMemoryEventBus.publish` 当前忽略 `mode`，直接调 invoker；改为按 `mode` 查 `strategies` map 派发。**不**引入 Filter 抽象（Filter 在 P2 统一）。
- **影响文件**：
  - 修改 `orion-infrastructure/src/main/java/com/orion/infrastructure/event/bus/InMemoryEventBus.java`（line 24-26）
  - 修改 `orion-infrastructure/src/test/java/com/orion/infrastructure/event/bus/InMemoryEventBusTest.java`（覆盖 SYNC / ASYNC / AUTO 三种 mode）
- **验收标准**：
  - SYNC mode：调用线程直接 invoke handler，断言 handler 在调用栈内执行完成。
  - ASYNC mode：handler 在 ExecutorService 线程执行；publish 调用方立即返回。
  - AUTO mode：依事件元数据中的 hint 决策（沿用当前 `AsyncEventBusProperties` 配置）。
  - 三个 mode 的策略 bean 注入失败时启动 fail-fast。
- **依赖**：无（独立于 Outbox/Redis 改造）。
- **引用**：[`06-issue-mapping.md`](./06-issue-mapping.md) 3.2 (P0)、[`../project-optimization-report.md`](../project-optimization-report.md) §3.2。

---

### P0-9 故障注入集成测试套件

- **范围**：在 `orion-integration-test` 内编写覆盖 P0-3~P0-7 关键失败路径的 end-to-end 测试。**这是 P0 阶段的回归基线**，后续 P1/P2 改造必须保持这套测试通过。
- **影响文件**：
  - 新建 `orion-integration-test/src/test/java/com/orion/it/outbox/OutboxConcurrencyIT.java`（多实例 claim）
  - 新建 `orion-integration-test/src/test/java/com/orion/it/outbox/OutboxStartupRecoveryIT.java`（kill -9 + 重启）
  - 新建 `orion-integration-test/src/test/java/com/orion/it/redis/RedisStreamFailureRetryIT.java`（pending list 重试）
  - 新建 `orion-integration-test/src/test/java/com/orion/it/lock/RedisLockReleaseSafetyIT.java`（非持有线程释放）
- **验收标准**：
  - 全部测试在 CI 上稳定通过（连跑 5 次零 flaky）。
  - 覆盖 [`05-roadmap.md`](./05-roadmap.md) §2 「可靠性」、「可靠性（PROCESSING 恢复）」、「并发」三行所有断言。
  - 性能基线：Outbox 补偿 1 万条 < 5s（H2）；命令发起到 AFTER_COMMIT < 50ms。
- **依赖**：P0-3 至 P0-7 全部完成。
- **引用**：[`05-roadmap.md`](./05-roadmap.md) §2。

---

## Chunk 2: P1 模块切分（~6 周，P0 完成后）

> **关键约束**：所有切分必须**保持业务语义不变**。P0-9 集成测试在每个 P1 任务完成后必须仍然通过。
> 切分采用「先建新模块 + 双写 + 切流量 + 删旧」节奏，避免一次性大破坏。
> **依赖边界守卫前置**：P1-1 先建 ArchUnit + enforcer 初版规则，后续 P1 任务每次新增模块时同步追加规则；P1-9 收尾时做一次完整规则强化（含 bannedDependencies、循环依赖检查、单元测试稳定性）。
> 阶段交付物：2.0-M1。

### P1-1 前置边界守卫基线（ArchUnit + maven-enforcer，baseline + no-new-violations 模式）

- **范围**：动 `orion-core` 之前先建立**基线快照**——锁定当前依赖状态、防止新增违规，但**不**立即强制 `orion-core` 满足终态规则（因为 `orion-core/pom.xml` 当前已存在 `spring-data-commons` / `jakarta.persistence-api` / `querydsl-jpa` 三处违规，需等 P1-5（抽 query-jpa）+ P1-3（抽 *-core）完成后才能清空）。规则随每次新模块加入**增量扩展**；硬性 `orion-core` `bannedDependencies` 在 P1-9 收口时打开。
- **影响文件**：
  - 新建 `orion-integration-test/src/test/java/com/orion/it/arch/ArchitectureRules.java`（封装规则常量）
  - 新建 `orion-integration-test/src/test/java/com/orion/it/arch/ModuleBoundaryTest.java`（ArchUnit 规则集 v1，使用 `FreezingArchRule.freeze(rule)` 包装基线规则）
  - **配置 ArchUnit freeze store 路径**：在 `orion-integration-test/src/test/resources/archunit.properties` 中设置 `freeze.store.default.path=arch-violations-store`；该目录为 ArchUnit 自动生成与维护，**作为 baseline 唯一权威来源**提交进 git
  - 新建 `orion-integration-test/src/test/resources/arch-violations-store/README.md`（**仅人读说明**，列出当前已知 baseline 违规摘要 + 清理责任人 + 预期消除任务，**不参与校验**；该 README 在每次 P1-3/P1-5/P1-9 清理后同步更新）
  - 修改父 `pom.xml`：注册 `maven-enforcer-plugin` 与初版 `bannedDependencies`（仅对 `orion-api` 与新建模块硬性启用）
- **初版规则集**（v1，本任务交付）：
  - **硬性规则**（违反即 CI 失败）：
    - `orion-api` **禁止依赖**：`org.springframework.*`、`jakarta.persistence.*`、`io.lettuce.*`、`org.redisson.*`、`org.springframework.data.*`、`com.querydsl.*`、`io.projectreactor.*`、`reactor.core.*`。允许：JDK + `jakarta.validation.*`。
    - 任何**新建**模块（P1-2 ~ P1-8 落地的 `orion-event-core` / `orion-outbox-core` / `orion-lock-core` / `orion-event-bus-redis` / `orion-event-bus-inmemory` / `orion-lock-redis` / `orion-spring` / `orion-query-mongo` / `orion-query-jpa`）必须满足其规约的 banned list。
  - **基线规则**（baseline + no-new-violations 模式，**权威来源 = `arch-violations-store/`**）：
    - `orion-core` 当前已有违规（`spring-data-commons` / `jakarta.persistence-api` / `querydsl-jpa` 三项）由 `FreezingArchRule.freeze(rule)` 在首次运行时自动写入 `arch-violations-store/`，**允许存在但禁止新增**。
    - 任何对 `orion-core/pom.xml` 的修改若引入**新的** banned 依赖 → CI 失败。
    - 任何新增的 `orion-core` 源文件若 import `org.springframework.data.*` / `com.querydsl.*` / `jakarta.persistence.*` 包 → CI 失败。
    - **baseline 收窄而非扩大**：开发者**禁止**手工编辑 `arch-violations-store/` 内的 freeze 记录扩大违规集合；只有"消除一项违规"时才能通过 `freeze.refreeze=true` 重新生成（CI 上该开关默认关闭，仅本地清理任务时短暂启用）。
  - （当后续任务新建 `*-core` 模块时，规则集追加：「`orion-event-core` / `orion-outbox-core` / `orion-lock-core` 之间相互禁止依赖；仅允许依赖 `orion-api` + `slf4j`」。）
- **验收标准**：
  - 故意在 `orion-api` 加 `spring-context` 依赖 → `mvn verify` 失败并指明违反规则。
  - 故意在 `orion-core/pom.xml` **新增** `spring-data-redis` 依赖 → CI 失败（新增违规）。
  - 现有 `orion-core` 的三处 baseline 违规 → 不阻塞 CI，但 `ModuleBoundaryTest` 输出 WARN 日志列出 baseline 项，提醒 P1-3 / P1-5 / P1-9 阶段清理。
  - 故意在 `orion-api` import `org.springframework.beans.factory.annotation.Autowired` → ArchUnit 失败并指出具体类。
  - **P1-9 启用硬性 `orion-core` banned 后**，三处 baseline 项应已被 P1-3 / P1-5 清空；若未清空，P1-9 失败提醒补做。
- **依赖**：P0 全部完成。
- **引用**：[`02-architecture.md`](./02-architecture.md) §3、[`05-roadmap.md`](./05-roadmap.md) §2「模块依赖」行。

> **关键设计点**：用 ArchUnit 的 `FreezingArchRule.freeze(rule)` 模式实现 "baseline + no-new-violations"——已有违规清单冻结在 `arch-violations-store/`（**ArchUnit 自动生成与维护、提交进 git，作为 baseline 唯一权威来源**），任何新增违规导致测试失败，已存在违规不阻塞。`README.md` 仅作为给人看的清理路线图，**不参与 CI 校验**；维护时只更新 README 不动 freeze 文件，避免漂移。这是工业级遗留代码改造的标准做法，避免大爆炸式重构与日常 PR 冲突。
> **后续任务的隐式义务**：P1-2 ~ P1-8 每个任务的"影响文件"中**默认包含**对应模块的 ArchUnit 规则补充——不再在每个任务重复列出。每完成一个清理任务（如 P1-3 抽出 `orion-event-core`，可消除 `spring-data-commons` baseline 项），开发者在本地以 `-Dfreeze.refreeze=true` 重新生成 freeze store + 同步更新 README，提 PR 让 CI 验证违规真的消失。

---

### P1-2 抽出 `orion-api`（去 Spring 注解化）+ 新建 `orion-spring` 最小版（落地 registrar）

- **范围**：本任务**双交付**：
  1. 抽出 `orion-api` 模块（仅业务契约，零 Spring）：`Command` / `Query` / `DomainEvent` / `IntegrationEvent` / `AggregateRoot` 接口及 `@CommandHandler` / `@QueryHandler` / `@OnEvent` 注解。新注解**不再**通过 `@Service` 元注解触发 Spring 扫描。
  2. **同时**创建 `orion-spring` 模块的**最小版**——仅含 `OrionHandlerBeanDefinitionRegistrar`，**主动扫描两套包路径**（新 `com.orion.api.command.annotation.*` 与旧 `com.orion.core.application.annotation.*`）注册为 Spring Bean。这样**旧别名也不需要保留 `@Service` 元注解**，彻底切断 `orion-core` 对 Spring stereotype 的绑定。
- **影响文件**：
  - **(1) 抽 orion-api**
    - 新建 `orion-api/pom.xml`（依赖仅：JDK + `jakarta.validation:jakarta.validation-api`）
    - 迁移 `orion-core/src/main/java/com/orion/core/application/*` 中接口类 → `orion-api/src/main/java/com/orion/api/command/*` 等
    - 迁移 `orion-core/src/main/java/com/orion/core/domain/AggregateRoot.java`（接口部分）→ `orion-api/src/main/java/com/orion/api/domain/AggregateRoot.java`
    - **改造 `orion-api/src/main/java/com/orion/api/command/annotation/CommandHandler.java`**：删除 `import org.springframework.stereotype.Service;` 与类型上的 `@Service` 元注解；只保留 `@Target` + `@Retention` 标记
    - **改造 `QueryHandler.java`**：同上
    - **改造 `OnEvent.java`**：同上
    - 修改 `orion-core/pom.xml`：依赖 `orion-api`
    - 修改 `orion-core` 中所有 import 引用旧路径的代码 → 新路径
    - 在 `orion-core` 原位置保留 `@Deprecated` 类型别名指向新注解（**不**保留 `@Service` 元注解）
  - **(2) orion-spring 最小版**
    - 修改 `pom.xml` 父：注册 `orion-spring` 模块
    - 新建 `orion-spring/pom.xml`（依赖：`orion-api` + `orion-core`（含 `@Deprecated` 别名）+ `spring-context`）—— 完整 `orion-event-core` / `orion-outbox-core` 依赖等到 P1-3 / P1-4 再加
    - 新建 `orion-spring/src/main/java/com/orion/spring/scan/OrionHandlerBeanDefinitionRegistrar.java`：实现 `ImportBeanDefinitionRegistrar` + `ClassPathScanningCandidateComponentProvider`；扫描以下两组 annotation：
      - 新路径：`com.orion.api.command.annotation.CommandHandler` / `com.orion.api.query.annotation.QueryHandler`
      - 旧路径：`com.orion.core.application.annotation.CommandHandler` / `com.orion.core.application.annotation.QueryHandler`（兼容期持续支持，P1-9 / 下一小版本设置删除门禁）
    - 新建 `orion-spring/src/main/java/com/orion/spring/scan/EnableOrionHandlers.java`：注解触发器 `@Import(OrionHandlerBeanDefinitionRegistrar.class)`，配合 `@ComponentScan(basePackages = ...)` 使用
    - **修改 `orion-spring-boot-starter/pom.xml`**：直接依赖 `orion-spring`，保证业务工程升级到本任务后 Handler 仍被自动注册（即便业务工程不显式引入 `@EnableOrionHandlers`，starter 内 AutoConfiguration 也会 `@Import(OrionHandlerBeanDefinitionRegistrar.class)`）
    - 修改 `orion-spring-boot-starter/src/main/.../OrionAutoConfig.java`（或新增 `@Configuration` 类）：`@Import(OrionHandlerBeanDefinitionRegistrar.class)`
- **验收标准**：
  - `orion-api` 编译产物中无 Spring / JPA / Redis / QueryDSL / Reactor 类引用（**由 P1-1 ArchUnit 规则自动校验**）。
  - `mvn -pl orion-api dependency:tree` 显示仅 JDK + jakarta.validation。
  - 新路径下 `@CommandHandler` / `@QueryHandler` / `@OnEvent` 三个注解源码不出现 `org.springframework.*` import。
  - **`orion-core` 源码同样不再 import `org.springframework.stereotype.*`**（验证：grep `orion-core/src/main/java/.../application/annotation/*.java`，确认无 `@Service` 残留）。
  - 业务工程**不改 import**且**不显式引入** `@EnableOrionHandlers`，通过引入 `orion-spring-boot-starter` 启动后：① 标注**旧路径** `@CommandHandler` 的类被 Spring 容器注册为 Bean（验证 `applicationContext.getBeansOfType(...)` 返回非空）；② 标注**新路径** `@CommandHandler` 的类同样被注册。
  - P0-9 测试套件全部通过。
- **依赖**：P1-1。
- **引用**：[`02-architecture.md`](./02-architecture.md) §1 + §3、[`03-abstractions.md`](./03-abstractions.md) §1。

> **关键设计点**：
> 1. 把 registrar 落地从 P1-4 提前到 P1-2，避免在 P1-2 与 P1-4 之间出现「`orion-core` 旧别名上保留 `@Service`」的临时绑定窗口——一步到位切断 Spring stereotype 与 `orion-core` 的耦合。
> 2. `orion-spring` 此时只是**最小版**——仅含 registrar；`EventPublisherListener` 与其他 Spring TX 适配类的迁入在 **P1-4** 继续完成，届时也同步补全 `orion-spring` 对 `orion-outbox-core` / `orion-event-core` 的显式依赖。
> 3. 旧 `@Deprecated` 类型别名兼容期支持到 P1-9 收口（同步删除门禁）；业务方升级窗口为 2.0-M1 → 2.0-GA。

---

### P1-3 抽出 `orion-event-core` / `orion-outbox-core` / `orion-lock-core`

- **范围**：把基础设施端口接口从 `orion-core` 拆出到三个并列 `*-core` 模块。每个模块仅依赖 `orion-api` + Slf4j。
- **影响文件**：
  - 新建 `orion-event-core/`、`orion-outbox-core/`、`orion-lock-core/` 三个模块（注意：当前 `orion-outbox/orion-outbox-core` 路径要平迁到顶级，避免与新 `orion-event-core` 命名风格冲突）
  - 迁移 `EventBus` / `EventBusImplementation` / `EventTypeRegistry` → `orion-event-core`
  - 迁移 `OutboxRecord` / `OutboxState` / `OutboxEventStore` / `CompensationExecutor` → `orion-outbox-core`
  - 迁移 `DistributedLock` / `LockHandle` / `LockSpec` → `orion-lock-core`
  - 修改 `orion-core/pom.xml`：依赖三个 `*-core`
  - 修改 `orion-redis` / `orion-outbox-jpa` / `orion-lock-redis`（如已分）依赖目标，指向对应 `*-core` 而非 `orion-core`
  - 扩展 P1-1 的 ArchUnit 规则：三个 `*-core` 之间互不依赖
- **验收标准**：
  - 三个 `*-core` 之间无相互依赖（ArchUnit 自动校验）。
  - `orion-event-bus-redis`（P1-6 之后存在）不依赖 `orion-outbox-core` 或 `orion-lock-core`。
  - P0-9 测试套件全部通过。
  - 父 pom `<modules>` 列表中可见 `orion-event-core` / `orion-outbox-core` / `orion-lock-core`。
- **依赖**：P1-2。
- **引用**：[`02-architecture.md`](./02-architecture.md) §1 + §3。

> **P1-4 补记**：`orion-event-core`（曾因循环依赖遗留未建）已由分支 `refactor/p1-4-extract-event-core` 创建并独立（仅 orion-api + slf4j + lombok），事件契约/数据接口上移 `orion-api`。`orion-lock-core` / `orion-event-core` 已互不依赖且不依赖 orion-core；`orion-outbox-core` 摘 orion-core 受 P1-3 遗留的 `WorkerIdGenerator` 接口重复阻塞，顺延后续（见 [`acceptance/p1-4-extract-event-core.md`](./acceptance/p1-4-extract-event-core.md)）。

---

### P1-4 拆解 `orion-infrastructure`：纯事件逻辑入 `orion-core/event`，Spring 适配补全 `orion-spring`，Mongo 查询独立

- **范围**：当前 `orion-infrastructure` 同时承载「纯事件链路逻辑 + Spring 事务监听适配 + Mongo 查询工具 + Mediator 行为」四类内容。**P1-4 精确拆分**为：
  - **入 `orion-core/event`**：仅**纯逻辑**（无 Spring 强绑定）——`DefaultDomainEventCollector` 主体逻辑、`event/data/*` POJO、`event/process/*` 中不带 Spring 注解的策略类、`DomainEventBatchProcessor` 的算法部分。
  - **补全 `orion-spring`**（P1-2 已创建最小版含 registrar）：迁入 Spring 事务监听适配类——`EventPublisherListener`（`@TransactionalEventListener`）、`DomainEventTransactionCommittedEvent` / `IntegrationEventTransactionCommittedEvent`；同步补全 `orion-spring/pom.xml` 对 `orion-event-core` / `orion-outbox-core` 的显式依赖。
  - **入新建 `orion-query-mongo`**：`extension/query/*` 全部 Mongo 查询工具。
  - **入 `orion-core/mediator`**：`mediator/behavior/*` 中纯 Mediator 行为（`ValidationBehavior` / `LoggingBehavior` 等）；**`CommandLockBehavior`**（依赖 `DistributedLock`）入 `orion-core/mediator`，但锁实例化逻辑通过 `orion-lock-core` 抽象注入。
  - **明确排除（由其他任务接管）**：`event/bus/InMemoryEventBus.java`（由 **P1-6** 迁到 `orion-event-bus-inmemory`，本任务不动）；`event/bus/NoOpIntegrationEventBus.java`（同上，由 P1-6 接管）。
- **影响文件**：
  - **修改 `orion-spring/pom.xml`**（由 P1-2 创建的最小版）：补全依赖列表 → `orion-api` + `orion-core` + `orion-event-core` + **`orion-outbox-core`**（因 `EventPublisherListener` 调用 `OutboxEventService` 的 `markAsPrepared` / `markSucceed` / `markFailed`，这些端口在 P1-3 已迁入 `orion-outbox-core`）+ `spring-context` + `spring-tx`；**禁止**依赖 `orion-outbox-jpa` / `orion-event-bus-redis` / `orion-event-bus-inmemory` / `orion-jpa` / `orion-redis` 等具体技术实现
  - 新建 `orion-spring/src/main/java/com/orion/spring/event/SpringTxEventPublisherListener.java`（迁自 `orion-infrastructure/.../EventPublisherListener.java`，保留 `@TransactionalEventListener`；构造函数注入 `EventBus` + `OutboxEventService`）
  - 新建 `orion-spring/src/main/java/com/orion/spring/event/DomainEventTransactionCommittedEvent.java`、`IntegrationEventTransactionCommittedEvent.java`（迁自 `infrastructure/event/domain|integration/*TransactionCommittedEvent.java`）
  - 新建 `orion-query-mongo/pom.xml` + 源码（仅依赖 `orion-api` + Spring Data MongoDB）
  - 迁移 `orion-infrastructure/src/main/java/com/orion/infrastructure/extension/query/*` → `orion-query-mongo/src/main/java/com/orion/query/mongo/*`
  - 迁移 `orion-infrastructure/src/main/java/com/orion/infrastructure/event/DefaultDomainEventCollector.java`（如有 `@Component` 标注，移除并交由 starter-core `@Bean` 注册）→ `orion-core/src/main/java/com/orion/core/event/`
  - 迁移 `orion-infrastructure/src/main/java/com/orion/infrastructure/event/data/*` → `orion-core/src/main/java/com/orion/core/event/data/`
  - 迁移 `orion-infrastructure/src/main/java/com/orion/infrastructure/event/process/*`（剔除 Spring 注解）→ `orion-core/src/main/java/com/orion/core/event/process/`
  - 迁移 `orion-infrastructure/src/main/java/com/orion/infrastructure/mediator/behavior/*` → `orion-core/src/main/java/com/orion/core/mediator/behavior/*`
  - **不迁移**：`event/bus/InMemoryEventBus.java`、`event/bus/NoOpIntegrationEventBus.java`、`event/bus/SimpleEventBusManager.java`（留在 `orion-infrastructure` 等待 P1-6 接管）
  - 改造 `orion-infrastructure`：仅余 `event/bus/*` 与 `@Deprecated` 类型转发壳（P1-6 完成后才能完全清空）
  - 修改 `orion-spring-boot-starter` 依赖：移除对 `orion-infrastructure` 的 TX listener 依赖路径，由 `orion-spring` 完整提供
  - 扩展 P1-1 ArchUnit 规则：
    - `orion-core/event` 包**禁止** import `org.springframework.*`、`@TransactionalEventListener`、`@Transactional`
    - **`orion-spring` 允许依赖** `spring-context` / `spring-tx` / `orion-api` / `orion-core` / `orion-event-core` / `orion-outbox-core` / `orion-lock-core`
    - **`orion-spring` 禁止依赖** `orion-outbox-jpa` / `orion-event-bus-redis` / `orion-event-bus-inmemory` / `orion-lock-redis` / `orion-jpa` / `orion-redis` / `org.springframework.boot.*`（保持与 Boot Starter 解耦）
- **验收标准**：
  - `orion-core` 完整模块 import 不出现 `org.springframework.transaction.event.*` / `org.springframework.transaction.annotation.Transactional`（ArchUnit 自动校验）。
  - `orion-query-mongo` 不引入 JPA / Redis / Mediator 依赖。
  - `orion-spring` 仍能让现有 `EventPublisherListener` 逻辑跑通——业务保存聚合 → outbox → AFTER_COMMIT 触发 publisher → outbox 状态推进。
  - `orion-infrastructure` 此时仍含 `event/bus/*`（P1-6 之前不可清空），但其他子包已经清空。
  - P0-9 测试套件全部通过；业务测试无需改动（兼容性）。
- **依赖**：P1-3。
- **引用**：[`02-architecture.md`](./02-architecture.md) §1（`orion-spring` 与 `orion-query-mongo` 定义） + §3.1、[`06-issue-mapping.md`](./06-issue-mapping.md) 4.1 / 5.1。

> **关键设计取舍**：
> 1. 把 `EventPublisherListener` 留在 `orion-spring` 而不是上推到 `starter-core`，原因是它包含**业务核心语义**（事务提交后状态推进），并非启动配置。`orion-spring` 是「Spring 框架适配层」，独立于 Boot Starter，业务工程可直接依赖 `orion-spring` 而不引入 Starter（如 SOA / 自定义启动场景）。
> 2. `InMemoryEventBus` 留给 P1-6 处理而不是本任务一起拆走——避免与 P1-6 "拆 orion-redis + 独立 inmemory bus" 争抢同一批文件；P1-4 GA 时 `orion-infrastructure` 还存活，最终在 P1-6 完成后才完全退化为 `@Deprecated` 壳。
> 3. **明确范围**：`orion-persistence-mongo`（聚合根 Mongo 仓储）**不在本任务范围**——见 [`02-architecture.md`](./02-architecture.md) §1 Mongo 边界说明，推到 2.1+。

---

### P1-5 抽出 `orion-query-jpa`（QueryDSL 工具）

- **范围**：把 `QuerydslWrapper` 等 QueryDSL/JPA 查询工具从 `orion-core` / `orion-jpa` 中剥离，落到独立模块。`orion-core` 不再依赖 QueryDSL。
- **影响文件**：
  - 新建 `orion-query-jpa/pom.xml`（依赖 `orion-api` + QueryDSL JPA）
  - 迁移 `orion-core/src/main/java/com/orion/core/.../QuerydslWrapper.java` 及相关类 → `orion-query-jpa/`
  - 迁移 `orion-jpa` 中 QueryDSL 相关辅助类
  - 处理 `orion-jpa` 中的 `ReadDb` / `QueryDslHelper` 废弃路径（标 `@Deprecated`、默认不再 `@Component` 注册，提供迁移日志提示）
- **验收标准**：
  - `mvn -pl orion-core dependency:tree` 中无 QueryDSL 依赖（**由 P1-1 ArchUnit 规则自动校验**）。
  - `orion-query-jpa` 不依赖 `orion-core` 或 `orion-jpa` 主类。
  - P0-9 测试套件全部通过；业务测试如使用 `QuerydslWrapper` 需改 import（提供迁移日志说明）。
- **依赖**：P1-2。
- **引用**：[`06-issue-mapping.md`](./06-issue-mapping.md) 5.1 / 6.1 / 6.2。

---

### P1-6 拆分 `orion-redis` → `orion-event-bus-redis` + `orion-lock-redis`（+ `orion-event-bus-inmemory`）

- **范围**：当前 `orion-redis` 同时承担「Redis Stream EventBus」与「Redisson 分布式锁」两类技术职责，违反单一职责。拆分后：
  - `orion-event-bus-redis`：仅 Redis Stream 发布/消费/pending recovery，依赖 `orion-event-core`；
  - `orion-lock-redis`：仅 Redisson 锁实现，依赖 `orion-lock-core`；
  - `orion-event-bus-inmemory`：独立模块（**不**留在 `orion-core`），仅依赖 `orion-event-core` + JDK；用于测试/轻量场景。
- **关键设计点**：
  - `orion-event-bus-inmemory` 独立的原因：① 让 `orion-core` 保持「无 EventBus 实现」纯逻辑层；② 业务可单独引入 inmemory bus 做本地调试，不必拉 `orion-redis`。
  - `orion-redis` 模块名保留，但内容仅为聚合两个新模块依赖的过渡壳，下一大版本删除。
  - P0-3 ~ P0-7 改动的 Java 类按职责拆到对应新模块；包名也分离：`com.orion.eventbus.redis.*` / `com.orion.lock.redis.*` / `com.orion.eventbus.inmemory.*`（与现有 `com.orion.redis.*` 经 `@Deprecated` 类型别名过渡）。
- **影响文件**：
  - 修改 `pom.xml`：注册 `orion-event-bus-redis` / `orion-lock-redis` / `orion-event-bus-inmemory`
  - 新建三个模块的 `pom.xml`（依赖如上）
  - 迁移 `orion-redis/src/main/java/com/orion/redis/bus/*` → `orion-event-bus-redis/`（含 P0-7 的 PendingRecoveryScheduler / DeadLetterPublisher）
  - 迁移 `orion-redis/src/main/java/com/orion/redis/lock/*` → `orion-lock-redis/`
  - 迁移现 `orion-infrastructure/src/main/java/com/orion/infrastructure/event/bus/InMemoryEventBus.java`（P0-8 修改过的版本）→ `orion-event-bus-inmemory/`
  - `orion-redis/src/main/java/com/orion/redis/config/*` 的 `AutoConfiguration` 类按职责拆到 `orion-event-bus-redis/config/` 与 `orion-lock-redis/config/`
  - 保留 `orion-redis` 作为聚合壳：`pom.xml` 仅依赖 `orion-event-bus-redis` + `orion-lock-redis`；Java 类全部转 `@Deprecated` 别名
  - 扩展 P1-1 的 ArchUnit 规则：`orion-event-bus-redis` 不允许依赖 `orion-lock-core`；`orion-lock-redis` 不允许依赖 `orion-event-core`；`orion-event-bus-inmemory` 仅依赖 `orion-event-core` + JDK
- **验收标准**：
  - 业务工程仅引入 `orion-event-bus-redis`（不引入 `orion-lock-redis`），启动时**没有** Redisson Bean 注入。
  - 业务工程仅引入 `orion-lock-redis`（不引入 `orion-event-bus-redis`），启动时**没有** Redis Stream container。
  - 业务工程仅引入 `orion-event-bus-inmemory`，启动应用**不需要** Redis 连接、不需要 Redisson 客户端。
  - 旧 `orion-redis` 依赖路径仍能编译运行（兼容性，启动日志打印 deprecation warning）。
  - P0-9 测试套件全部通过。
- **依赖**：P1-3（`orion-event-core` / `orion-lock-core` 已存在）+ P0-7 + P0-8（先有完整 Redis ACK + InMemoryEventBus 逻辑再拆）。
- **引用**：[`02-architecture.md`](./02-architecture.md) §1（"orion-event-bus-redis / orion-event-bus-inmemory / orion-lock-redis" 三模块定义）。

---

### P1-7 Starter 拆分：`starter-core` / `starter-jpa` / `starter-redis`，`starter-all` 兼容

- **范围**：把当前 `orion-spring-boot-starter`（全家桶）拆为四个 starter：core 最小集、jpa、redis、all（聚合 jar，与旧 starter 等价）。`starter-redis` 依赖 `orion-event-bus-redis` + `orion-lock-redis`（由 P1-6 提供），**不再**依赖整体 `orion-redis`。
- **影响文件**：
  - 新建 `orion-spring-boot-starter-core/pom.xml`（依赖 `orion-core` + `orion-spring` + `orion-event-bus-inmemory`）
  - 新建 `orion-spring-boot-starter-jpa/pom.xml`（依赖 `orion-spring-boot-starter-core` + `orion-jpa` + `orion-outbox-jpa` + `orion-query-jpa`）
  - 新建 `orion-spring-boot-starter-redis/pom.xml`（依赖 `orion-spring-boot-starter-core` + `orion-event-bus-redis` + `orion-lock-redis`）
  - 改造 `orion-spring-boot-starter`（保留名字，内容 → 仅依赖以上三者）作为 `starter-all`
  - 拆分 `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` 到对应 starter
  - 在 `starter-core` 的 AutoConfiguration 中 `@Import(OrionHandlerBeanDefinitionRegistrar.class)`（由 P1-2 引入）
  - 在 `starter-jpa` 的 AutoConfiguration 中注册 `SpringTxEventPublisherListener` 为 `@Bean`（由 P1-4 引入，依赖 outbox-jpa + event-core）
  - 每个 starter 增加各自的 `*AutoConfigurationTest`（基于 `ApplicationContextRunner`）
- **验收标准**：
  - 业务工程仅依赖 `orion-spring-boot-starter`（旧名）启动行为与 1.x 完全一致。
  - 业务工程仅依赖 `orion-spring-boot-starter-core`，启动应用不需要 MySQL / Redis（仅有 inmemory bus）。
  - 业务工程仅依赖 `orion-spring-boot-starter-jpa`，启动应用需要 H2/MySQL 但不需要 Redis。
  - 业务工程仅依赖 `orion-spring-boot-starter-redis`，启动应用需要 Redis 但不需要 MySQL。
  - P0-9 测试套件全部通过。
- **依赖**：P1-2 ~ P1-6。
- **引用**：[`02-architecture.md`](./02-architecture.md) §4、[`06-issue-mapping.md`](./06-issue-mapping.md) 4.2。

---

### P1-8 拆分 `orion-example`：domain / application / api / bootstrap

- **范围**：把当前单模块 `orion-example` 拆为四个子模块，作为业务方接入参考；同时演示按需引入 starter。
- **影响文件**：
  - 改造 `orion-example/pom.xml` 为 pom 类型
  - 新建 `orion-example/example-domain/`（仅依赖 `orion-api`）
  - 新建 `orion-example/example-application/`（依赖 example-domain + `orion-spring-boot-starter-core`）
  - 新建 `orion-example/example-api/`（依赖 example-application + Spring Web）
  - 新建 `orion-example/example-bootstrap/`（依赖 example-api + `orion-spring-boot-starter-jpa` + `-redis`，含 `@SpringBootApplication`）
  - 迁移现有 Order 聚合 / Controller / Handler 到对应子模块
  - 修复 `application.yaml`：明文密码 → `${ORION_DB_PASSWORD}`、`ddl-auto: update` → `validate`
- **验收标准**：
  - `mvn -pl orion-example/example-bootstrap spring-boot:run` 成功启动并通过 `OrderController` smoke test。
  - 业务方按 README 接入指南，仅引入 `starter-core` 即可跑示例的 in-memory 部分。
  - 示例配置不含明文密码。
- **依赖**：P1-7。
- **引用**：[`04-data-layer.md`](./04-data-layer.md) §3、[`06-issue-mapping.md`](./06-issue-mapping.md) 9.1。

---

### P1-9 依赖边界守卫强化（完整规则集 + bannedDependencies 全覆盖）

- **范围**：在 P1-1 初版规则之上做最终强化：补全所有模块的 ArchUnit 规则、enforcer `bannedDependencies` 覆盖每个新模块、引入循环依赖检查、把规则纳入 CI 必跑步骤。
- **影响文件**：
  - 修改 `orion-integration-test/src/test/java/com/orion/it/arch/ModuleBoundaryTest.java`：补完所有模块的 `ArchRule`
  - 修改 父 `pom.xml` 的 `maven-enforcer-plugin`：`bannedDependencies` 列表覆盖 P1-3 ~ P1-6 新增模块
  - 新建 `orion-integration-test/src/test/java/com/orion/it/arch/CycleDetectionTest.java`（检测 jdeps 循环依赖）
  - 修改 `.github/workflows/*.yml` 或 `.circleci/config.yml`：`mvn verify` 之后强制运行 ArchUnit 套件
- **验收标准**：
  - 故意制造循环依赖（`orion-event-core` import `orion-outbox-core` 类）→ CI 失败。
  - 故意在 `starter-redis` 引入 `orion-outbox-jpa` 依赖 → enforcer 失败。
  - ArchUnit 套件在 CI 上连跑 5 次零 flaky。
- **依赖**：P1-1 ~ P1-8。
- **引用**：[`02-architecture.md`](./02-architecture.md) §3、[`05-roadmap.md`](./05-roadmap.md) §2「模块依赖」行。

---

## Chunk 3: P2+ 里程碑（不在本计划详细拆分）

> 以下里程碑**仅记录意图与触发条件**，待 P1 完成并收到业务/运维信号后再独立立项与拆解。

### P2 事件元数据 + Filter 链统一（~5 周，2.0-M2）

- **里程碑交付物**：`OutboxRecord` 引入 `event_type` / `schema_version` 一等字段；`stream_id` / `sequence_no` 仅落库；`EventTypeRegistry` + `EventUpgrader`；命令/查询统一同步 `Filter` 链，`PipelineBehavior` 退化为 Filter。
- **触发条件**：P1 全部完成 + P0-9 测试套件保持绿。
- **驱动文档**：[`03-abstractions.md`](./03-abstractions.md) §2 + §3 + §5、[`04-data-layer.md`](./04-data-layer.md) §1。
- **不在本计划拆分**：本里程碑包含状态机重命名兼容、Filter 链替换 PipelineBehavior 等多个细分任务，立项时单独写实施计划。

### P3 2.0 GA 收尾（~3 周）

- **里程碑交付物**：性能基线测试、迁移指南、配置参考、Lint 报错排查、对外发布 2.0-GA。
- **触发条件**：P2 完成 + 业务工程已在预发环境跑通。
- **驱动文档**：[`05-roadmap.md`](./05-roadmap.md) §2 验证标准。

> **总线合并窗口期 additive 开局（ADR-0003 Accepted，2.x 后置主线）**：P3 另起独立执行计划 [`09-execution-plan-p3.md`](./09-execution-plan-p3.md)，承接 [ADR-0003](./adr/0003-event-metadata-window.md)（窗口期 additive 决策）+ [ADR-0002](./adr/0002-unified-event-bus-design.md) §4 阶段一 additive 部分 + 阶段二。本期三任务：P3-1b topic 解析收口（`TopicResolver` 接生产点）+ P3-2a `@Published` + headers 载体 + 默认值红线 + P3-2b 对外契约校验（ArchUnit + 启动扫描），全 additive + opt-in，0 DB 迁移、0 类型层级变更。类型合并（`IntegrationEvent extends DomainEvent`）移出窗口期为受控步骤（§7.1），破坏性阶段三/四（单总线 + per-channel Outbox / LocalFirst）保留门禁后里程碑（§7.2）。**本「GA 收尾」条目不动**——2.0-GA 仍按双总线发布，总线合并为 2.x 后置主线。

### 2.1+ 演进路线

> 每项独立立项，触发条件参见 [`08-future-evolution.md`](./08-future-evolution.md) §2.1。

- `orion-compiler`（APT）—— 触发：业务规模导致启动反射扫描成本不可接受。
- `orion-aggregate-naming`（NamedAggregate + 多租户路由）—— 触发：存在 ≥2 个 BC 或多租户业务接入。
- `orion-event-stream`（完整 DomainEventStream + 原子批发布）—— 触发：业务需要「一次命令多个事件原子可见」语义。
- `orion-reactive-*`（Mono/Flux 适配）—— 触发：业务侧引入 WebFlux。
- `orion-event-bus-kafka` / `-rabbitmq` —— `-kafka` 已由 [ADR-0005](./adr/0005-kafka-event-bus-adapter.md) Accepted 作为 2.1 技术验证立项（见 [`09-execution-plan-2.1.md`](./09-execution-plan-2.1.md)）；`-rabbitmq` 触发：业务侧真实需要 RabbitMQ。
- `orion-outbox-publisher-pipeline` + `orion-leader-election`（Polling 发布）—— 触发：应用部署窗口期间需持续发布。
- `orion-persistence-mongo` + `starter-mongo` —— 触发：业务方明确使用 Mongo 持久化聚合。

### 2.2+ 长期演进

- `orion-outbox-cdc-service`（独立 CDC 进程）—— 触发：大规模生产 + binlog/WAL 接入授权。
- `orion-compensation-dashboard` —— 触发：运维补偿可视化痛点累积到值得做 UI。

---

## 任务依赖与并行机会

```mermaid
flowchart TD
    P01[P0-1 Testcontainers + IT 骨架]
    P02[P0-2 test-support-core/jpa DSL]
    P03[P0-3 Outbox 状态机 + 条件更新]
    P04[P0-4 PROCESSING 恢复闭环]
    P05[P0-5 Outbox 索引]
    P06[P0-6 锁释放修复]
    P07[P0-7 Redis 手动 ACK + XAUTOCLAIM]
    P08[P0-8 InMemoryEventBus 策略]
    P09[P0-9 故障注入测试套件]

    P11[P1-1 边界守卫骨架]
    P12[P1-2 抽 orion-api]
    P13[P1-3 抽三个 *-core]
    P14[P1-4 拆 infrastructure]
    P15[P1-5 抽 query-jpa]
    P16[P1-6 拆 orion-redis → event-bus-redis + lock-redis + inmemory]
    P17[P1-7 starter 拆分]
    P18[P1-8 example 拆分]
    P19[P1-9 边界守卫强化]

    P01 --> P02
    P01 --> P03
    P02 --> P03
    P03 --> P04
    P03 --> P05
    P01 --> P06
    P01 --> P07
    P03 --> P09
    P04 --> P09
    P05 --> P09
    P06 --> P09
    P07 --> P09

    P09 --> P11
    P11 --> P12
    P12 --> P13
    P12 --> P15
    P13 --> P14
    P13 --> P16
    P07 --> P16
    P08 --> P16
    P14 --> P17
    P15 --> P17
    P16 --> P17
    P17 --> P18
    P17 --> P19
    P18 --> P19

    P08 -.独立.-> P09
```

**并行机会：**
- **P0**：P0-6（锁修复）/ P0-7（Redis ACK + XAUTOCLAIM）/ P0-8（InMemoryEventBus）三者独立，可三线并行。
- **P0**：P0-3 完成后，P0-4 / P0-5 可并行。
- **P1**：P1-2 之后，P1-3 与 P1-5 可并行（不同模块）。
- **P1**：P1-3 之后，P1-4 与 P1-6 可并行（infrastructure 拆解与 Redis 拆解互不影响）。
- **P1**：P1-7 之后，P1-8（example）与 P1-9（守卫强化）可并行。

**关键路径：** P0-1 → P0-2 → P0-3 → P0-4 → P0-9 → P1-1 → P1-2 → P1-3 → P1-6 → P1-7 → P1-8 → P1-9（约 12 周）。

---

## 验收门禁

每完成一个 P0/P1 任务，必须满足以下条件方可推进下一任务。**门禁规则按阶段区分**：

### P0 阶段门禁（P0-9 之前 vs 之后）

| 阶段 | 测试要求 |
| --- | --- |
| **P0-1 ~ P0-8 完成时** | ① 当前任务新增的单元测试 + 集成测试全绿；② 已存在的历史回归测试（业务测试 + 自动配置 smoke test）全绿。**P0-9 尚不存在**，无需运行。 |
| **P0-9 合入后 → P0 结束** | ① 全部 P0 任务的单元/集成测试 + P0-9 故障注入套件全绿；② 连跑 5 次零 flaky。 |

### P1 阶段门禁

| 检查项 | 要求 |
| --- | --- |
| **测试通过** | P0-9 故障注入套件 + 本任务新增的 ArchUnit/AutoConfig 测试**全绿**。任一任务破坏 P0-9 → 不得 merge。 |
| **依赖方向** | 由 P1-1 引入的 ArchUnit + enforcer 规则自动校验；P1-9 收尾时增加完整规则集与循环依赖检查。 |
| **文档同步** | 如改动了 [`02-architecture.md`](./02-architecture.md) / [`03-abstractions.md`](./03-abstractions.md) / [`04-data-layer.md`](./04-data-layer.md) 描述的接口/SQL，文档需在同一 PR 内更新。 |
| **变更范围** | 单 PR 不跨阶段（P0 任务不混入 P1 模块切分；P1 任务不偷跑 P2 元数据）。 |
| **兼容性** | 旧依赖路径（如 `orion-redis`、旧 starter artifactId）仍能编译运行，仅打印 deprecation warning。 |

---

## 不在本计划范围

- **每个 commit 的具体步骤**：由开发者自行采用 TDD、按 PR 提交节奏决定。
- **代码实现细节**：本计划列出的是「做什么、改哪些文件、达到什么验收标准」；具体代码、SQL 调优、错误处理细节由实施时编写。
- **P2+ 任务的子拆解**：待对应里程碑触发条件满足后单独立项，重新走 writing-plans 流程。
