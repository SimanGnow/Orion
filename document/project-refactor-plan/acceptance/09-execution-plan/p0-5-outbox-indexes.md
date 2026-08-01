# P0-5 Outbox 补偿查询索引补齐 + `event_record` 唯一索引

> 分支：`refactor/p0-5-outbox-indexes` · 状态：✅ 已验收（review 已 followup）
> 计划章节：[`../09-execution-plan.md`](../../09-execution-plan.md) §P0-5
> 数据层规约：[`../04-data-layer.md`](../../04-data-layer.md) §1

## 任务摘要

补齐 04-data-layer.md §1 中规定的两组索引，让补偿调度查询走索引访问，并把 `event_record.event_id` 升级为唯一索引以堵住重复持久化漏洞。

## 实现摘要

主 commit：`2748a72 feat(outbox): P0-5 补偿查询索引补齐 + event_record 唯一索引`
review followup：`a9df52c fix(outbox): P0-5 review followup — 真迁移验证、lease 索引、条件 DROP、真实 EXPLAIN`

### outbox_event 复合索引（`V2_0_0_030__outbox_indexes.sql`）

| 索引 | 列 | 用途 |
| --- | --- | --- |
| `idx_outbox_state_retry` | `(state, next_retry_at, id)` | 补偿调度 INIT/FAILED 主路径 |
| `idx_outbox_state_time` | `(state, timestamp, id)` | 状态时间排序（`ORDER BY timestamp, id` LIMIT 优化） |
| `idx_outbox_state_claim` | `(state, claim_at, id)` | **P1 修复**：PROCESSING lease 过期回收专用，支撑 P0-4 lease-aware findNextRetry |

- MySQL 8.x InnoDB：`ALGORITHM=INPLACE LOCK=NONE` 不阻塞读写
- 脚本 header 注明 Postgres 对应 `CREATE INDEX CONCURRENTLY` 语法

### event_record 唯一索引（`V2_0_0_040__event_record_unique.sql`）

1. 历史 `event_id` 重复行去重（保留最早 `id`）
2. **条件**删除旧 idx_event_id（P3 修复）：`information_schema.statistics` 探测 + `SET @drop_sql + PREPARE/EXECUTE/DEALLOCATE` 兼容「索引存在 / 索引不存在」两种历史环境
3. 新建 `uk_event_id`（unique）`ALGORITHM=INPLACE LOCK=NONE`

### 实体注解同步

| 文件 | 变更 |
| --- | --- |
| `OutboxEvent.java` | `@Table` indexes 共 5 个：`idx_event_id` + `idx_outbox_worker_state` + `idx_outbox_state_retry` + `idx_outbox_state_time` + `idx_outbox_state_claim` |
| `DomainEventRecord.java` | `idx_event_id`(非唯一) → `uk_event_id`(`unique = true`)，与 Flyway 脚本对齐 |

## 验收清单（来自 09-execution-plan.md §P0-5）

| 验收项 | 状态 | 验证测试 |
| --- | --- | --- |
| 真实补偿查询 EXPLAIN 烟囱（验证 SQL 与 schema 兼容） | ✅ | `OutboxIndexCoverageIT#realCompensationQueryExplainsParseableAgainstSchema`（真实 OR 多状态查询不抛 SQL 错误） |
| `idx_outbox_state_retry` 可被优化器实际使用 | ✅ | `compensationLookupForceUsingStateRetryIsAccepted`（FORCE INDEX） |
| `idx_outbox_state_claim` 可被优化器实际使用 | ✅ | `leaseExpirationLookupForceStateClaimIsAccepted`（FORCE INDEX） |
| 三个复合索引存在且列序正确 | ✅ | `allOutboxCompositeIndexesArePresent` + `OutboxIndexMigrationIT#v030AddsThreeCompositeIndexesToExistingOutboxEvent`（列序断言） |
| `event_record` 重复 `event_id` 插入抛 `DataIntegrityViolationException` | ✅ | `duplicateEventIdInsertThrowsDataIntegrityViolation` + `OutboxIndexMigrationIT#v040DedupsAndUpgradesToUniqueIndexWhenLegacyIndexExists` |
| 索引添加使用 `ALGORITHM=INPLACE, LOCK=NONE` | ✅ | 脚本中显式标注；Postgres `CONCURRENTLY` 在 header 注释提示 |
| 迁移脚本真实执行验证（非 ddl-auto） | ✅ | `OutboxIndexMigrationIT` 3 测试通过 `ScriptUtils.executeSqlScript` 执行 V2_0_0_030/V2_0_0_040 |

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `OutboxIndexCoverageIT` | MySQL Testcontainers（ddl-auto 路径） | 7 | ✅ |
| `OutboxIndexMigrationIT`（review followup 新增） | MySQL Testcontainers（脚本真执行） | 3 | ✅ |
| 历史 P0-1 / P0-3 / P0-4 IT | MySQL Testcontainers | 13 | ✅ 持续通过 |
| H2 单测 | H2 | 49 | ✅ 持续通过 |
| **合计** | | **72** | ✅ |

## P1 / P2 / P3 review followup 修复对照

### P1 加 `idx_outbox_state_claim` 让 lease 过期扫描真有索引

**问题**：原 `idx_outbox_state_time(state, timestamp, id)` 不含 `claim_at`，
但注释声称「支持 lease 过期回收」与索引列不匹配。如果走这条索引，MySQL 需要
对所有 PROCESSING 行扫描后在回表中过滤 `claim_at`。

**修复**：
- V2_0_0_030 新增 `idx_outbox_state_claim (state, claim_at, id)`，专门支撑
  P0-4 lease-aware findNextRetry 中 `state = PROCESSING AND claim_at < ?` 分支
- `OutboxEvent @Index` 同步加入
- 注释更正：`idx_outbox_state_time` 仅声明「状态时间排序」用途

### P1 迁移脚本真实执行 IT (`OutboxIndexMigrationIT`)

**问题**：原 `OutboxIndexCoverageIT` 用 `ddl-auto=create-drop` 让 Hibernate 根据实体
注解生成 schema 后断言；实际上没有执行 V2_0_0_030 / V2_0_0_040 脚本。

**修复**：新 IT 仿 `OutboxMigrationIT` 模式，`ddl-auto=none` + raw JDBC：
- `v030AddsThreeCompositeIndexesToExistingOutboxEvent`：构造 V2_0_0_010+020 后的
  baseline schema → 执行 V2_0_0_030 → 断言 3 个索引存在 + 列序正确
- `v040DedupsAndUpgradesToUniqueIndexWhenLegacyIndexExists`：baseline 含 3 行
  重复 `event_id` + 旧索引 → 执行 V2_0_0_040 → 断言去重至 1 行 + uk_event_id 生效 +
  重复插入抛「Duplicate」SQL 错误
- `v040SucceedsWhenLegacyIndexAbsent`：baseline 无 idx_event_id（干净库场景）→
  脚本仍正确执行（验证 P3 条件 DROP）

### P2 EXPLAIN 改用真实补偿查询形态

**问题**：原 EXPLAIN 用简化 SQL `state='FAILED' AND next_retry_at<NOW()`，未覆盖
`JpaOutboxFindNextRetry` 真实查询（OR 多状态 + IS NULL + retry_count + ORDER BY）。

**修复**：
- `realCompensationQueryExplainsParseableAgainstSchema` 用真实查询形态做 EXPLAIN
  烟囱测试，验证 SQL 与 schema 兼容（列名 / 索引引用都对得上）
- 小数据集（120 行）MySQL 优化器倾向 ALL，不强制断言 type/key
- 索引<b>真实可用性</b>由 FORCE INDEX 系列证明：
  - `compensationLookupForceUsingStateRetryIsAccepted`（idx_outbox_state_retry）
  - `leaseExpirationLookupForceStateClaimIsAccepted`（idx_outbox_state_claim，新增）

### P3 `DROP INDEX` 条件化

**问题**：`ALTER TABLE event_record DROP INDEX idx_event_id` 在不存在该索引的历史
环境（干净库 / Flyway baseline 后未带原索引）会失败。

**修复**：使用 `information_schema.statistics` 探测 + `SET @drop_sql + PREPARE` 实现
条件 DROP；`OutboxIndexMigrationIT#v040SucceedsWhenLegacyIndexAbsent` 验证此场景。

## 已知遗留

1. **Flyway 依赖仍未引入**
   - V2_0_0_030 / V2_0_0_040 已就位，部署侧自启 Flyway 即生效
   - **review followup 已补全真实执行验证**：`OutboxIndexMigrationIT` 通过 `ScriptUtils.executeSqlScript` 真实执行脚本，证明 ddl-auto 路径与脚本路径都能产生一致 schema
   - **触发清理**：见 [README.md](../README.md) §跨任务通用遗留 #2

2. ~~**EXPLAIN 断言宽放：state_retry 或 state_time 均可接受**~~ — **review followup 修正**
   - 原断言用简化 SQL，已改为真实 query EXPLAIN（仅做 smoke）+ FORCE INDEX 证明每个索引可用
   - 三个 P0-5 索引各有 FORCE INDEX / SHOW INDEX 双层验证

3. **`event_record` 历史去重 SQL 假设业务接受丢弃重复行**
   - V2_0_0_040 内 `DELETE er1 FROM event_record er1 INNER JOIN ... WHERE er1.id > er2.id` 保留最早 id
   - 极少数业务可能希望保留最新版本而非最早；deployment 前需 DBA 确认
   - **触发清理**：单独运维审查环节；脚本注释已提示

4. **Mockito self-attaching agent / `.idea`/`graphify-out` / OrionJpaAutoConfigTest** — 见 [README.md](../README.md) §跨任务通用遗留

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| 「EXPLAIN 补偿查询走 idx_outbox_state_retry」 | 不强制断言优化器选择；用 FORCE INDEX 证明可用 | 小数据集下 MySQL 优化器倾向 ALL；优化器选择由统计信息驱动，与索引正确性无关 |
| 「V2_0_0_040 修改如未存在则建立」 | 直接新建 `orion-jpa/src/main/resources/db/migration/V2_0_0_040__event_record_unique.sql` | orion-jpa 此前无 db/migration 目录，本次首建 |
| 04-data-layer.md §1 只列 2 个 outbox 索引 | 实际交付 3 个（state_retry / state_time / state_claim） | review followup 加 state_claim 让 P0-4 lease 路径真有索引支撑，避免「注释说支持但索引列不含 claim_at」的悬空承诺 |
| V2_0_0_040 「DROP INDEX」直接写 | 改条件式（information_schema 探测 + PREPARE） | 兼容「索引存在 / 索引不存在」历史环境，避免干净库部署时迁移失败 |

## Refs

- 主 commit：`2748a72`
- review followup commit：`a9df52c`
- 触发的下游任务：
  - P0-9 故障注入套件可复用 EXPLAIN 断言模式（含真实查询 + FORCE INDEX 双层）
  - P2 事件元数据扩展可在三组复合索引上叠加 schema_version 列
