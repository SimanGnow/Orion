# P0-3 Outbox 状态机改造 + `worker_id` 抢占模型

> 分支：`refactor/p0-3-outbox-claim-state-machine` · 状态：✅ 已验收（review 已 followup）
> 计划章节：[`../09-execution-plan.md`](../../09-execution-plan.md) §P0-3
> 数据层规约：[`../04-data-layer.md`](../../04-data-layer.md) §2 / §2.1

## 任务摘要

把 `JpaOutboxEventService` 从「find + save + @Version」改为 SQL **条件 UPDATE**，依据 affected rows 判定并发抢占成败。状态枚举 `PREPARED → PROCESSING` 同步重命名；新增 `worker_id` / `claim_at` 字段；提供 `OutboxAdmin` 运维入口。

## 实现摘要

### 主 commit `745a7a9` — P0-3 状态机改造主体

| 影响文件 | 变更 |
| --- | --- |
| `orion-core/src/main/java/com/orion/core/outbox/OutboxEventEntity.java` | 枚举 `PREPARED(1)` → `PROCESSING(1)`（code 值不变） |
| `orion-outbox-jpa/.../OutboxEvent.java` | 新增 `workerId` / `claimAt` 字段；删除 `@Version Long version` |
| `orion-outbox-jpa/.../OutboxEventRepository.java` | 新增 4 个 `@Modifying` 条件 UPDATE：`claim` / `markSucceed` / `markFailed` / `recoverStaleProcessing` |
| `orion-outbox-jpa/.../JpaOutboxEventService.java` | 从 find+save 改为调 repository UPDATE，依 affected rows 判断 |
| `orion-outbox-core/.../OutboxEventService.java` | 接口 **breaking change**：`markAsPreparedByEventId/markSucceedByEventId/markFailedByEventId` → `claim(eventId,workerId)/markSucceed(eventId,workerId)/markFailed(eventId,workerId,errorMsg)`；新增 `recoverStaleProcessing(workerId)` |
| `orion-outbox-jpa/.../pom.xml` | 加 H2 + AssertJ test 依赖 |
| `orion-outbox-jpa/src/main/resources/db/migration/V2_0_0_010__outbox_processing_state.sql` | 新建迁移：`UPDATE state='PROCESSING' WHERE state='PREPARED'` + `ADD COLUMN worker_id / claim_at` + `ADD INDEX idx_outbox_worker_state` |
| `orion-outbox-core/.../CompensationExecutor.java` | 适配新 API；workerId 以 `"compensator-" + UUID` 按 JVM 生成 |
| `orion-infrastructure/.../EventPublisherListener.java` | 适配新 API；workerId 以 `"publisher-listener-" + UUID` 按 JVM 生成 |
| `orion-test-support-jpa/.../OutboxRowFixtures.java` | `processingRow` 新增；`preparedRow` 保留 `@Deprecated` 转发 |
| `orion-test-support-jpa/.../OutboxRowFixturesTest.java` | 用 PROCESSING 替换 PREPARED 断言 |
| `orion-outbox-jpa/src/test/.../JpaOutboxEventServiceTest.java` | 新建：15 测试，含并发抢占场景（H2 MVCC 行锁验证） |

### Review followup commit `6ddd65d` — P2 修复

针对 review 反馈的 4 个 P2 问题：

| P2 | 影响文件 | 变更 |
| --- | --- | --- |
| P2-1 OutboxAdmin 运维入口 | `orion-outbox-jpa/admin/OutboxAdmin.java`（新建） + `OutboxJpaAutoConfig.java` | `recover(workerId)` 委托 `OutboxEventService.recoverStaleProcessing`；自动注册为 Bean |
| P2-2 `updated_at` 维护 + 恢复字段清理 | `OutboxEventRepository.java` + `JpaOutboxEventService.java` | 4 个 UPDATE 显式 `SET updated_at = :now`；`recoverStaleProcessing` 额外 `SET worker_id = NULL, claim_at = NULL` |
| P2-3 调用方校验 affected rows | `EventPublisherListener.java` + `CompensationExecutor.java` | `markSucceed` / `markFailed` 返回 false 时打 WARN，含 eventId/workerId/原因 |
| P2-4 MySQL Testcontainers IT + 迁移脚本验证 | `orion-integration-test/pom.xml` + `OutboxStateMachineIT.java`（新建） + `OutboxMigrationIT.java`（新建） + `orion-bom/pom.xml` | 真实 MySQL 8.4 跑完整链路；通过 `ScriptUtils` 执行 V2_0_0_010 验证迁移 |
| 单测增量 | `JpaOutboxEventServiceTest.java` | +2 测试：`claimAndMarkSucceedMaintainUpdatedAt` / `recoverStaleProcessingClearsWorkerIdAndClaimAtFields` |

## 验收清单（来自 09-execution-plan.md §P0-3）

| 验收项 | 状态 | 说明 |
| --- | --- | --- |
| 并发场景：2 线程同时 `claim` 同一 outbox id，仅 1 返回 1 | ✅ | `concurrentClaimOfSameRowExactlyOneWinner` 通过（H2 MVCC 行锁验证） |
| 历史 PREPARED 数据通过 Flyway 自动迁移为 PROCESSING | ⚠️ **部分满足** | SQL 文件已就位且 `OutboxMigrationIT` 通过 `ScriptUtils` 验证脚本可执行 + 效果正确；**Flyway 依赖未引入**，部署侧自行启用即可 |
| 取消 `@Version`（不再使用 JPA 乐观锁） | ✅ | `OutboxEvent.version` 字段已删除 |
| 改为 SQL 条件 + worker_id 抢占 | ✅ | 4 个 `@Modifying UPDATE` 完成 |
| 集成测试覆盖：保存聚合 → outbox INIT → claim 成功 → markSucceed → 状态 SUCCEED | ✅ | `OutboxStateMachineIT#initRowThroughClaimToSucceedOnRealMysql` MySQL Testcontainers 验证 |

### P2 修复点验收（基于 review 反馈）

| P2 | 状态 | 验证 |
| --- | --- | --- |
| P2-1 OutboxAdmin admin API | ✅ | `outboxAdminRecoverRestoresStuckProcessingRowsAndClearsClaimFields` IT 通过 |
| P2-2 `updated_at` 维护 | ✅ | `claimAndMarkSucceedMaintainUpdatedAt` 单测 + `OutboxStateMachineIT` 断言 |
| P2-2 recovery 字段清理 | ✅ | `recoverStaleProcessingClearsWorkerIdAndClaimAtFields` 单测 |
| P2-3 调用方观测 | ✅ | 代码 review；`EventPublisherListener` / `CompensationExecutor` 打印 WARN |
| P2-4 MySQL IT | ✅ | `OutboxStateMachineIT`（4 测试）+ `OutboxMigrationIT`（1 测试） |

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `JpaOutboxEventServiceTest` | H2 单测（含并发抢占） | 17 | ✅ |
| `OutboxStateMachineIT` | MySQL 8.4 Testcontainers IT | 4 | ✅ |
| `OutboxMigrationIT` | MySQL 8.4 Testcontainers + `ScriptUtils` | 1 | ✅ |
| `OutboxRowFixturesTest` / `OutboxAssertionsTest` | P0-2 test-support 自测（PROCESSING 重命名后） | 9 | ✅ |
| **合计** | | **31** | ✅ |

全量 reactor 编译通过。

## 已知遗留

1. **Flyway 依赖未引入**
   - V2_0_0_010 SQL 路径就位，`OutboxMigrationIT` 已验证脚本可执行性。
   - 部署侧自行启用 Flyway 即可拾取。
   - **触发清理**：见 [README.md](../README.md) §跨任务通用遗留 #2。

2. **`workerId` 暂用 UUID 按 JVM 生成**
   - `EventPublisherListener` / `CompensationExecutor` 各自一个 `"<role>-" + UUID`，未持久化。
   - **触发清理**：P0-4 引入 `WorkerIdGenerator` + `worker_registry` 表后统一替换为 `${HOSTNAME}#${UUID}` 并支持 lease 过期 reclaim。

3. **`OutboxEventService` 接口 breaking change**
   - 业务侧自定义 handler 如依赖旧 `markAsPreparedByEventId` / `markSucceedByEventId` / `markFailedByEventId` 签名需同步升级。
   - **触发清理**：`orion-spring-boot-starter` 升级文档需说明（P1-7 starter 拆分时撰写）。

4. **`OutboxEventEntity.EventState.PREPARED` 不再存在**
   - 业务侧如使用 `EventState.PREPARED` 常量需替换为 `PROCESSING`；枚举 `code = 1` 保持兼容数据持久化层。
   - **触发清理**：同上，starter 升级文档说明。

5. **`OrionJpaAutoConfigTest` 预存在失败** — 详见 [README.md](../README.md) §跨任务通用遗留 #1。

6. **Mockito self-attaching agent 警告** — 详见 [README.md](../README.md) §跨任务通用遗留 #4。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| `OutboxEventService` 接口签名「增加 workerId 参数」 | 旧 3 方法名 + 1 新方法均重命名为 `claim/markSucceed/markFailed/recoverStaleProcessing` | 旧名 `markAsPrepared` 与新 PROCESSING 状态语义不一致；直接重命名为 `claim` 更贴合「抢占」模型，匹配 04-data-layer.md §2 命名 |
| `OutboxAdmin` 暴露入口（计划仅描述存在，未给出 API） | 仅暴露 `recover(workerId)`，最小集 | P0-3 范围内只需手工恢复，更多 admin 操作（如状态查询、批量重试）由后续业务信号驱动追加 |

## Refs

- 主 commit：`745a7a9`
- Review followup commit：`6ddd65d`
- 触发的下游任务：
  - P0-4 PROCESSING 恢复闭环（启动回放 + lease + worker_registry）
  - P0-5 Outbox 补偿查询索引补齐（基于稳定的 state 字段语义）
  - P0-9 故障注入集成测试套件（依赖本任务的 state 机正确性 + IT 模块基础设施）
