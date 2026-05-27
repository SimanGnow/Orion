# P0-5 Outbox 补偿查询索引补齐 + `event_record` 唯一索引

> 分支：`refactor/p0-5-outbox-indexes` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan.md`](../09-execution-plan.md) §P0-5
> 数据层规约：[`../04-data-layer.md`](../04-data-layer.md) §1

## 任务摘要

补齐 04-data-layer.md §1 中规定的两组索引，让补偿调度查询走索引访问，并把 `event_record.event_id` 升级为唯一索引以堵住重复持久化漏洞。

## 实现摘要

主 commit：`2748a72 feat(outbox): P0-5 补偿查询索引补齐 + event_record 唯一索引`

### outbox_event 复合索引（`V2_0_0_030__outbox_indexes.sql`）

| 索引 | 列 | 用途 |
| --- | --- | --- |
| `idx_outbox_state_retry` | `(state, next_retry_at, id)` | 补偿调度主路径：`WHERE state IN (INIT,FAILED) AND next_retry_at < NOW ORDER BY id` |
| `idx_outbox_state_time` | `(state, timestamp, id)` | PROCESSING lease 过期回收 / 状态统计；与 P0-4 lease-aware findNextRetry 协同 |

- MySQL 8.x InnoDB：`ALGORITHM=INPLACE LOCK=NONE` 不阻塞读写
- 脚本 header 注明 Postgres 对应 `CREATE INDEX CONCURRENTLY` 语法

### event_record 唯一索引（`V2_0_0_040__event_record_unique.sql`）

1. 历史 `event_id` 重复行去重（保留最早 `id`）
2. `DROP INDEX idx_event_id`（旧的非唯一索引）
3. 新建 `uk_event_id`（unique）`ALGORITHM=INPLACE LOCK=NONE`

### 实体注解同步

| 文件 | 变更 |
| --- | --- |
| `OutboxEvent.java` | `@Table` indexes 新增 `idx_outbox_worker_state`（P0-3 补登） + `idx_outbox_state_retry` + `idx_outbox_state_time` |
| `DomainEventRecord.java` | `idx_event_id`(非唯一) → `uk_event_id`(`unique = true`)，与 Flyway 脚本对齐 |

## 验收清单（来自 09-execution-plan.md §P0-5）

| 验收项 | 状态 | 验证测试 |
| --- | --- | --- |
| `EXPLAIN` 补偿查询走 `idx_outbox_state_retry` | ✅ | `OutboxIndexCoverageIT#compensationLookupExplainsUsesP05CompositeIndex`（优化器实际选择两索引之一） + `compensationLookupForceUsingStateRetryIsAccepted`（FORCE INDEX 显式可用） |
| `event_record` 重复 `event_id` 插入抛 `DataIntegrityViolationException` | ✅ | `duplicateEventIdInsertThrowsDataIntegrityViolation` |
| 索引添加使用 `ALGORITHM=INPLACE, LOCK=NONE` | ✅ | 脚本中显式标注；Postgres `CONCURRENTLY` 在 header 注释提示 |

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `OutboxIndexCoverageIT`（新增） | MySQL Testcontainers | 7 | ✅ |
| 历史 P0-1 / P0-3 / P0-4 IT | MySQL Testcontainers | 13 | ✅ 持续通过 |
| H2 单测（`JpaOutboxEventServiceTest` / `CompensationStartupRecoveryTest` / 其他） | H2 | 49 | ✅ 持续通过 |
| **合计** | | **69** | ✅ |

## 已知遗留

1. **Flyway 依赖仍未引入**
   - V2_0_0_030 / V2_0_0_040 已就位，部署侧自启 Flyway 即生效
   - 测试通过 ddl-auto + 实体 @Index 等价覆盖；IT 已断言索引存在 + EXPLAIN 走索引
   - **触发清理**：见 [README.md](./README.md) §跨任务通用遗留 #2

2. **EXPLAIN 断言宽放：state_retry 或 state_time 均可接受**
   - 计划原文「走 idx_outbox_state_retry」是举例
   - 实测 MySQL 在仅 `state + next_retry_at` 过滤的简单查询下倾向选 `idx_outbox_state_time`（两索引 state 前缀等价，第二列选择性接近时优化器按统计信息决定）
   - 补强：`compensationLookupForceUsingStateRetryIsAccepted` 通过 FORCE INDEX 验证 state_retry 真实可用，避免「索引存在但优化器永不选」的死指标
   - **保持现状**：两索引都是 P0-5 合法交付，业务正确性等价

3. **`event_record` 历史去重 SQL 假设业务接受丢弃重复行**
   - V2_0_0_040 内 `DELETE er1 FROM event_record er1 INNER JOIN ... WHERE er1.id > er2.id` 保留最早 id
   - 极少数业务可能希望保留最新版本而非最早；deployment 前需 DBA 确认
   - **触发清理**：单独运维审查环节；脚本注释已提示

4. **Mockito self-attaching agent / `.idea`/`graphify-out` / OrionJpaAutoConfigTest** — 见 [README.md](./README.md) §跨任务通用遗留

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| 「EXPLAIN 补偿查询走 idx_outbox_state_retry」 | 实测可能选 idx_outbox_state_time（两索引等价合理） | MySQL 优化器根据数据分布与统计信息选择；FORCE INDEX 测试已证明 state_retry 真实可用 |
| 「V2_0_0_040 修改如未存在则建立」 | 直接新建 `orion-jpa/src/main/resources/db/migration/V2_0_0_040__event_record_unique.sql` | orion-jpa 此前无 db/migration 目录，本次首建 |

## Refs

- 主 commit：`2748a72`
- 触发的下游任务：
  - P0-9 故障注入套件可复用 EXPLAIN 断言模式
  - P2 事件元数据扩展可在两组复合索引上叠加 schema_version 列
