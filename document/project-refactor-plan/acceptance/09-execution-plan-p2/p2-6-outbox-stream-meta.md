# P2-6 outbox_event stream_id/sequence_no 落库（write-only reservation）

> 分支：`refactor/p2-6-outbox-stream-meta` · 状态：✅ 已验收（review 已 followup）
> 计划章节：[`../09-execution-plan-p2.md`](../../09-execution-plan-p2.md) §P2-6
> 抽象规约：[`../03-abstractions.md`](../../03-abstractions.md) §3（变化点 1） · 数据层：[`../04-data-layer.md`](../../04-data-layer.md) §1
> 依赖：与 P2-4 共享 `outbox_event` 迁移窗口（`V2_0_0_052` 紧随 050/051，串行 ALTER）

## 任务摘要

为 `outbox_event` 增加 `stream_id` / `sequence_no` 两列，作为 **write-only reservation**——2.0 仅落库、**不消费、不提供 stream 内排序语义**，为 2.1+ batch 发布预留同聚合事件归并键。写入端从 `DomainEventData` 派生 `stream_id`（聚合 ID `arId`，无则回退 `event_id`），`sequence_no` 固定 0。发布端逐条投递语义不变。

## 实现摘要

主 commit：`3277225 feat(outbox): P2-6 outbox_event stream_id/sequence_no 落库（write-only reservation）`

### 1. 端口 + 实体 + 派生

| 文件 | 变更 |
| --- | --- |
| `core/outbox/OutboxEventEntity.java`（+ `outbox-core` port 镜像） | 新增 `default getStreamId()`（默认回退 `getEventId()`）+ `default getSequenceNo()`（默认 0）——default 方法，外部旧实现零破坏 |
| `outbox-jpa/entity/OutboxEvent.java` | 字段 `streamId`（列 `stream_id` VARCHAR(255)）+ `sequenceNo`（列 `sequence_no`，`@ColumnDefault("0")`）；`@Index idx_outbox_stream(stream_id, sequence_no)`；构造器派生 `stream_id`=arId（无则 event_id）/`sequence_no`=0 |

### 2. 迁移 + 示例

| 文件 | 变更 |
| --- | --- |
| `…/V2_0_0_052__outbox_stream_meta.sql`（outbox-jpa） | ADD `stream_id VARCHAR(255) NULL` + `sequence_no BIGINT NOT NULL DEFAULT 0` → 回填 `stream_id = event_id WHERE NULL` → `idx_outbox_stream`（先回填后加索引）+ rollback 注释 |
| `orion-example/.../schema.sql` | outbox_event 补 `stream_id`/`sequence_no` + `idx_outbox_stream`（ddl-auto=validate 对齐） |

### 3. 文档口径同步

| 文件 | 变更 |
| --- | --- |
| `03-abstractions.md` §3 | 追加 P2-6 落地note：write-only / 不排序 / 派生 arId |
| `04-data-layer.md` §1 | stream 列 `VARCHAR(64)→255`、`sequence_no NOT NULL DEFAULT 0`；派生默认 `commandId → 聚合 arId`（修订）+ P2-6 落地 callout |

## 验收清单（来自 09-execution-plan-p2.md §P2-6）

| 验收项 | 状态 | 验证测试 |
| --- | --- | --- |
| ① 新记录按派生规则填充（有 aggregate → 聚合 ID；无 → event_id） | ✅（口径调整，见偏差） | `JpaOutboxEventMapperTest#constructorDerivesStreamIdFromAggregateId` / `#constructorFallsBackStreamIdToEventIdWhenNoAggregateId`（`sequence_no`=0） |
| ② 历史行回填后无 NULL | ✅ | `OutboxStreamMetaMigrationIT`（stream_id 回填=event_id；sequence_no NOT NULL DEFAULT 0 既有行取 0） |
| ③ `idx_outbox_stream` 建成 | ✅ | `OutboxStreamMetaMigrationIT`、`FlywayBaselineIT` |
| ④ 发布端仍逐条投递（语义不变，IT 回归） | ✅ | `RedisStreamFidelityIT` / `OutboxStartupAutoConfigIT` 等全量 IT 绿（102/102） |
| ⑤ 验收文档显式声明「不提供排序语义」 | ✅ | 见下「排序语义声明」 |

## 排序语义声明

**P2-6 的 `stream_id`/`sequence_no` 是 write-only reservation：2.0 不消费、不保证 stream 内顺序、不参与发布排序。** `sequence_no` 恒为 0，`stream_id` 仅作为 2.1+ batch 发布的归并键预留。发布端在 2.0 仍**逐条**投递，行为与 P2-6 之前完全一致。2.1+ 启用 stream 化（`BatchOutboxPublisher`）时才赋予排序/递增语义。

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `JpaOutboxEventMapperTest`（outbox-jpa，含 stream 派生 2 例） | 单测 | 7 | ✅ |
| `OutboxStreamMetaMigrationIT` | Testcontainers MySQL + ScriptUtils | 1 | ✅ |
| `FlywayBaselineIT`（更新至 050/051/052 三脚本） | Testcontainers MySQL + Flyway API | 2 | ✅ |
| `mvn -pl orion-outbox-jpa test` | 单测 | 34 | ✅ |
| `mvn -pl orion-integration-test test`（全量回归 + 边界 + 新 IT） | ArchUnit + Testcontainers IT | 102 | ✅ |
| `mvn -DskipTests install` | 全量 reactor 编译 + enforcer | reactor | ✅ |

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| `stream_id` 派生 `aggregateType:aggregateId` | 仅用聚合 ID `arId`（无类型前缀），无则回退 `event_id` | `aggregateType` 在上游 `DomainEventEnvelope`，到达 outbox 写入点（`DomainEventBatchProcessor` → `OutboxEvent(EventData)`）时已被展平为扁平事件列表，`EventData` 仅暴露 `arId`。补类型前缀需把 envelope 贯穿 collector→batch-processor→factory（反向扩大数据模型，超 write-only-reservation 粒度）。计划已留「拿不到时 fallback / 不反向扩大数据模型」口径；类型前缀推迟到 2.1+ 启用 stream 时 |
| `orion-outbox-core（OutboxRecord.streamId()/sequenceNo()）` | 落在现有端口 `OutboxEventEntity`（getStreamId/getSequenceNo default 方法） | 同 P2-4：`OutboxRecord` SPI 未实现，元数据落现有端口；default 方法保外部实现兼容（P2-4/P2-5 followup 一致纪律） |
| `sequence_no` 列 ADD NULL 再回填 | ADD `BIGINT NOT NULL DEFAULT 0` | 既有行自动取 0，无需单独回填；与实体 `@ColumnDefault("0")` 对齐，比 NULL+回填更简洁 |

## 已知遗留

1. **`stream_id` 无 aggregateType 前缀、可能跨聚合类型撞键** — 仅 arId，不同聚合类型共享 ID 时 stream_id 相同。2.0 write-only 不消费，无影响。**触发清理**：2.1+ 启用 stream 语义时补 `aggregateType` 前缀（需贯穿 envelope）。
2. **`sequence_no` 恒 0、不单调** — 2.0 不提供顺序。**触发清理**：2.1+ `BatchOutboxPublisher` 启用 stream 化时赋递增语义。

## Refs

- 主 commit：`3277225 feat(outbox): P2-6 outbox_event stream_id/sequence_no 落库（write-only reservation）`
- 计划：[`../09-execution-plan-p2.md`](../../09-execution-plan-p2.md) §P2-6 · 抽象：[`../03-abstractions.md`](../../03-abstractions.md) §3 · 数据层：[`../04-data-layer.md`](../../04-data-layer.md) §1 · 参考 Wow `DomainEvent.kt`（aggregateId/sequence）
- 下游：2.1+ `BatchOutboxPublisher`（启用 stream 排序 + aggregateType 前缀）

## P2 / P3 review followup 修复对照

> followup commit：`760eba3 docs: P2-6 review followup — 09 计划 P2-6 派生口径同步 arId（v9 修订）`（doc-only：09 计划口径同步 + 验收文档补 refreeze 说明）

### P2 09 执行计划 P2-6 派生口径仍写 aggregateType:aggregateId
**反馈**：实现与本验收已改为仅用 `arId`、`aggregateType` 前缀推迟 2.1+，但 `09-execution-plan-p2.md` §P2-6 范围/验收标准 ① 与决策 #9 仍写 `aggregateType:aggregateId`，后续 P2-9/2.1 可能按旧口径理解。
**根因**：P2-6 落地偏差只更新了 03/04 + 本验收，未回写 09 计划（与 P2-4 v8 定稿同类的计划-实现漂移）。
**修复**：09 §P2-6 范围、验收标准 ①、决策 #9 同步为「取聚合 `arId`，无则 `event_id`；`aggregateType` 前缀推迟 2.1+（在上游 `DomainEventEnvelope`、写入点 `EventData` 不可达）」；新增 **v9 修订**段记录此口径定稿 + `stream_id`/`sequence_no` 列定义（`VARCHAR(255)` / `BIGINT NOT NULL DEFAULT 0`）。状态 v8 → v9。

### P3 ArchUnit freeze store 被更新但验收未记录 refreeze 原因
**反馈**：`arch-violations-store` 的 omitted 计数 58→59，测试绿且看似只是既有 `core→outbox→spring→core` 冻结循环的边变化（非新循环），但按 P2-2 流程这类 refreeze 应在验收文档记一行原因。
**根因**：refreeze 原因只写进了主 commit message，未落到验收文档。
**修复**：补记于此——`OutboxEvent` 构造器新增对 `DomainEventData.getArId()` 的**方法调用边**，落入既有 frozen `core↔outbox` 兼容壳循环（`Slice core → Slice outbox → Slice core`），**非新增 slice 循环**；按 sanctioned 流程（`archunit.properties` 临时 `refreeze=true` 跑 `PackageCycleTest` 再复位）刷新基线，diff 仅 omitted 计数 +1（58→59）。`PackageCycleTest` 在 enforcing 模式下绿。
