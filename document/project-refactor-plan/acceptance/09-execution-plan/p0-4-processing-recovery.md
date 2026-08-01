# P0-4 PROCESSING 卡住的恢复闭环 + `worker_registry`

> 分支：`refactor/p0-4-processing-recovery-lease` · 状态：✅ 已验收（review 已 followup）
> 计划章节：[`../09-execution-plan.md`](../../09-execution-plan.md) §P0-4
> 数据层规约：[`../04-data-layer.md`](../../04-data-layer.md) §2.1 / §2.2

## 任务摘要

实现 04-data-layer.md §2.1 描述的三条恢复路径：
1. **应用启动期回放**：通过 `CompensationStartupRecovery.@PostConstruct` 把本 hostname 下未优雅退出的历史 worker 名下的 PROCESSING 行重置为 FAILED；@PreDestroy 标记自身 exited_at。
2. **运行期 lease 过期重 claim**：`claim` 增加 `leaseExpiredBefore` 分支，活跃 worker 可窃取 `claim_at < NOW - leaseMs` 的卡顿 PROCESSING。
3. **手工运维介入**：`OutboxAdmin.recover(workerId)`（P0-3 已实现）。

## 实现摘要

主 commit：`cdee586 feat(outbox): P0-4 PROCESSING 卡住的恢复闭环 + worker_registry`
P1 review followup：`770a2d7 fix(outbox): P0-4 P1 修复 — 闭环 lease 发现、5s 内 republish、可靠事务边界`

| 影响文件 | 性质 |
| --- | --- |
| `orion-outbox-jpa/src/main/resources/db/migration/V2_0_0_020__worker_registry.sql` | 新建：建表 `(worker_id PK, hostname, boot_at, exited_at)` + idx_hostname_exit |
| `orion-outbox-jpa/.../entity/WorkerRegistryRecord.java` | 新建：JPA 实体 |
| `orion-outbox-jpa/.../repository/WorkerRegistryRepository.java` | 新建：`findByHostnameAndExitedAtIsNullAndWorkerIdNot` + `markExited` @Modifying |
| `orion-core/.../outbox/WorkerIdGenerator.java` | 新建：接口（无 Spring）`currentWorkerId()` + `currentHostname()` |
| `orion-core/.../outbox/DefaultWorkerIdGenerator.java` | 新建：默认实现，构造一次生成 `${HOSTNAME}#${UUID}` |
| `orion-outbox-jpa/.../recovery/CompensationStartupRecovery.java` | 新建：@PostConstruct 注册自身+回放预 worker；@PreDestroy markExited |
| `orion-outbox-jpa/.../repository/OutboxEventRepository.java` | 新增 `claimOrStealStale(eventId, workerId, now, leaseExpiredBefore)` @Modifying UPDATE |
| `orion-outbox-core/.../service/OutboxEventService.java` | 接口新增 `claim(eventId, workerId, leaseExpiredBefore)` 重载 |
| `orion-outbox-jpa/.../service/JpaOutboxEventService.java` | 实现新 claim 重载，委托给 `claimOrStealStale` |
| `orion-outbox-jpa/.../scheduler/OutboxSchedulerProperties.java` | 增加 `leaseMs = 30_000` 默认 |
| `orion-outbox-core/.../compensator/CompensationExecutor.java` | 移除 `"compensator-" + UUID` 自生成；改注入 `WorkerIdGenerator` + `leaseMs`；compensateEvents 用 lease-aware claim |
| `orion-outbox-jpa/.../compensator/JpaEventCompensator.java` | 构造增加 `(workerIdGenerator, leaseMs)` 转发 |
| `orion-infrastructure/.../event/EventPublisherListener.java` | 移除 `"publisher-listener-" + UUID`；改注入 `WorkerIdGenerator`；保持基本 claim（fresh INIT 无需 lease 分支） |
| `orion-outbox-jpa/.../config/OutboxJpaAutoConfig.java` | 注册 `WorkerIdGenerator` / `CompensationStartupRecovery` Bean；jpaEventCompensator 装配新参数 |
| `orion-spring-boot-starter/.../DomainEventAutoConfig.java` | eventPublisherListener Bean 装配 `WorkerIdGenerator` |
| `orion-core/pom.xml` | 添加 junit-jupiter + assertj 测试依赖（之前无单测基建） |

## 验收清单（来自 09-execution-plan.md §P0-4）

| 验收项 | 状态 | 验证测试 |
| --- | --- | --- |
| kill -9 强杀场景：原 PROCESSING 记录在重启后 5s 内被本机重新发布 | ✅ | `OutboxStartupAutoConfigIT#killDashNinePredecessorIsRecoveredAndRepublishedWithinFiveSeconds`（通过 data.sql + ApplicationReadyEvent 真实链路；Awaitility 5s 上限） |
| 双实例并发：worker A 持有 lease 后 30s 不动作，worker B 在第 31s 能 claim 同一记录 | ✅ | `OutboxLeaseRecoveryIT#workerBClaimsAfterLeaseExpired` + `OutboxSchedulerDiscoveryIT#compensateDiscoversAndProcessesLeaseExpiredProcessing`（scheduler/compensator 主动发现） |
| lease 未过期：worker B 在第 25s claim 同一记录返回 0 | ✅ | `OutboxLeaseRecoveryIT#workerBClaimWithinLeaseFails` + `OutboxSchedulerDiscoveryIT#compensateSkipsActiveLeasePotProcessing` |
| `OutboxAdmin.recover(workerId)` 调用后，指定 workerId 名下 PROCESSING 全部转 FAILED | ✅ | `OutboxStateMachineIT#outboxAdminRecoverRestoresStuckProcessingRowsAndClearsClaimFields`（P0-3） |

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `DefaultWorkerIdGeneratorTest` | 纯 JDK 单测 | 4 | ✅ |
| `JpaOutboxEventServiceTest`（+3 lease 测试） | H2 单测 | 20 | ✅ |
| `CompensationStartupRecoveryTest` | H2 + JPA 真实 bean | 6 | ✅ |
| `OutboxLeaseRecoveryIT` | MySQL 8.4 Testcontainers | 4 | ✅ |
| `OutboxSchedulerDiscoveryIT`（P1-1 新增） | MySQL Testcontainers + 完整 compensator stack | 2 | ✅ |
| `OutboxStartupAutoConfigIT`（P1-2/P1-3 新增） | MySQL Testcontainers + OutboxJpaAutoConfig 真实启动链路 | 1 | ✅ |
| `OutboxStateMachineIT`（P0-3） | MySQL Testcontainers | 4 | ✅ 持续通过 |
| `OutboxMigrationIT`（P0-3） | MySQL Testcontainers | 1 | ✅ 持续通过 |
| `ContainerSmokeTest`（P0-1） | MySQL+Redis Testcontainers | 1 | ✅ 持续通过 |
| **合计** | | **43** | ✅ |

## P1 review followup 修复对照

### P1-1 运行期 lease 过期重 claim 没有闭环

**问题**：原 `JpaOutboxFindNextRetry` 仅查 INIT/FAILED，过期 PROCESSING 不会被
`scheduler/compensator` 主动发现；原 IT 只通过 `service.claim(...)` 直接验 SQL 分支，
未走完整调度路径。

**修复**：
- `OutboxFindNextRetry.findNextRetry` 接口增加 `leaseExpiredBefore` 参数
- `JpaOutboxFindNextRetry` 的 JPQL WHERE 多 `PROCESSING + claim_at < leaseExpiredBefore` 分支；
  PROCESSING 行不走 `prepareForRetry`（state 校验会过滤），抢回由 `claimOrStealStale` 原子处理
- `CompensationExecutor`/`JpaEventCompensator` 签名一致更新；
  同一轮 compensate 共用一个 `leaseExpiredBefore` 保证 findNextRetry 与 claim 判定同步
- **新 IT** `OutboxSchedulerDiscoveryIT`（2 测试）通过 `compensator.compensate()` 入口完整跑
  `discover → claim → publish → markSucceed`，FakeIntegrationEventBus 收到事件 = 链路真闭环

### P1-2 kill -9 重启「5s 内重新发布」承诺未落地

**问题**：`CompensationStartupRecovery` 只把 PROCESSING 重置为 FAILED，没触发后续发布；
scheduler 默认 `initialDelay=10s` 也不满足 5s 承诺；测试只断言状态变 FAILED。

**修复**：
- 回放完成后立即调 `eventCompensator.compensate(batchSize, lookBackSeconds)`
  （与 scheduler 同一入口，但不依赖 initialDelay）
- **新 IT** `OutboxStartupAutoConfigIT`：通过 `data.sql` 注入 predecessor 残留 → 真实
  Spring 启动 → ApplicationReadyEvent 触发回放+立即 compensate → Awaitility 5s 内验证
  `FakeIntegrationEventBus.size() == 1` + `outbox.state == SUCCEED` + `worker_registry`
  状态正确

### P1-3 @PostConstruct + @Transactional 事务边界不可靠

**问题**：Spring AOP 不保证为生命周期回调上的 @Transactional 创建代理；原测试通过
TransactionTemplate 手工包事务，绕开了真实启动路径。

**修复**：
- 触发点 `@PostConstruct` → `@EventListener(ApplicationReadyEvent.class)`
  （所有 bean 初始化完毕后触发，事务边界清晰可靠）
- 事务边界从 `@Transactional` → 显式 `TransactionTemplate`（构造时基于
  `PlatformTransactionManager` 创建）
- `@PreDestroy` 同样改用 TransactionTemplate
- `OutboxJpaAutoConfig` 移除 `@ConditionalOnBean`（同 AutoConfig 类内不可靠，构造注入兜底）
- **真实启动链路验证**：`OutboxStartupAutoConfigIT` 通过 `@ImportAutoConfiguration(OutboxJpaAutoConfig.class)`
  让 Bean 走完整 Spring 自动配置路径，不再依赖测试手工 new + TransactionTemplate 包装

## 已知遗留

1. **V2_0_0_020 迁移依然依赖部署侧自启 Flyway**
   - 与 V2_0_0_010 同步，本任务未引入 Flyway-core 依赖。
   - 测试通过 ddl-auto=create-drop 自动建表（实体生成）+ IT 手动 INSERT `worker_registry` 行模拟历史数据。
   - **触发清理**：见 [README.md](../README.md) §跨任务通用遗留 #2。

2. **CompensationStartupRecovery 事务边界**（已在 P1 修复中重构）
   - ~~原 @PostConstruct + @Transactional 不可靠~~ → P1 已改为 @EventListener(ApplicationReadyEvent) + 显式 TransactionTemplate
   - 单测和 IT 都通过真实 Spring 启动路径验证。
   - **已彻底解决**。

3. **hostname 复用风险（不同物理实例同 hostname）**
   - 极少数 K8s 配置允许同 pod-name 跨节点重启；本设计会把前实例 PROCESSING 误回放。
   - 04-data-layer.md §2.2 已显式接受此 trade-off。
   - **保持现状**，可在 K8s 部署文档中提示设置唯一 pod-name。

4. **kill -9 场景测试模拟**
   - 实际 kill -9 + 重启需要进程级测试，本 IT 通过 worker_registry 数据状态 + data.sql 等价模拟（残留 exited_at=null + PROCESSING）。
   - 数据库可观察行为完全一致；ApplicationReadyEvent 触发的真实生命周期路径已验证。
   - 更严格的进程级验证待 P0-9 故障注入套件。

5. ~~**`OutboxFindNextRetry` 仍按 INIT/FAILED 状态查询**~~ — **P1 已修复**
   - lease-aware findNextRetry 支持 PROCESSING+claim_at 过期分支
   - scheduler/compensator 主动发现过期 PROCESSING 已闭环
   - 由 `OutboxSchedulerDiscoveryIT` 通过真实 compensate 入口验证

6. **Mockito self-attaching agent / `.idea`/`graphify-out` / OrionJpaAutoConfigTest** — 见 [README.md](../README.md) §跨任务通用遗留。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| Repository 「调用带 leaseExpiredBefore 参数的 claim」（单一方法） | 拆为 `claim(...)` + `claimOrStealStale(..., leaseExpiredBefore)` 两个 @Modifying 方法 | Spring Data JPA 同名 @Modifying 重载存在 Hibernate 解析风险；分名方法更清晰可靠。OutboxEventService 层仍以 `claim` 重载暴露 |
| 计划仅描述 leaseMs 默认 30000 | `OutboxSchedulerProperties` 字段类型 `long`（单位 ms） | 对齐 Duration 与 Java Time API 习惯；属性 key 仍为 `orion.outbox.scheduler.lease-ms` |
| 计划 `WorkerIdGenerator` 仅说「生成 `${HOSTNAME}#${UUID}`」 | 接口增加 `currentHostname()` 方法 | 启动期回放需按 hostname 检索历史 worker_id；从 worker_id 字符串切分易出错，作为接口契约更安全 |

## Refs

- 主 commit：`cdee586`
- P1 review followup commit：`770a2d7`
- 验收文档追加 commit：`e9d7ef3`
- 触发的下游任务：
  - P0-5 Outbox 补偿查询索引补齐（依赖 state/worker_id 字段稳定；P1 已增加 PROCESSING/claim_at 查询路径，索引应一并考虑）
  - P0-9 故障注入套件 — kill -9 / 双实例并发 / lease 边界等真实进程级验证
