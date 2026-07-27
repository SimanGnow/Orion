# 04 · 数据层调整与代码迁移

> 上级文档：[`../project-refactor-plan.md`](../project-refactor-plan.md)
> 相关：[`03-abstractions.md`](./03-abstractions.md) · [`05-roadmap.md`](./05-roadmap.md)

本文档覆盖 2.0 GA 涉及的表结构变更、关键 SQL 模式、代码迁移与兼容策略。
所有 DDL 通过 Flyway 脚本 `V2_0_0__*.sql` 交付，1.x 数据兼容。

---

## 1. 表结构

> **P2-4 实际落地**（分支 `refactor/p2-4-event-type-registry-flyway`，验收 [`acceptance/p2-4-event-type-registry-flyway.md`](./acceptance/p2-4-event-type-registry-flyway.md)）：
> - `outbox_event` 现有 `event_type` 枚举列（DOMAIN/INTEGRATION）与新业务类型列**同名冲突**（v6 裁决 #11）：`V2_0_0_050` **先 `RENAME COLUMN event_type → event_kind`**，再加 `event_type VARCHAR(255) NULL` / `schema_version INT NOT NULL DEFAULT 1`（**长度 255 对齐 `event_class`**——2.0 双写期 `event_type` 默认填 FQCN，128 不足以容纳长包名；下方 line 27-28 简写未含改名步骤，以脚本为准）。实体字段 `eventType(枚举)→eventKind`，端口 `OutboxEventEntity.getEventType()` 保留为**抽象兼容主入口**（`@Deprecated`，旧实现零破坏），`getEventKind()`/`getEventTypeName()`/`getSchemaVersion()` 为 default 方法。
> - `event_record`（`V2_0_0_051`）无冲突，直接加两列；其反序列化读路径接入 registry/codec 推迟 P2-8（本任务仅落库 + 双写）。
> - **Flyway 正式引入**（坐实遗留 #2）：runtime 依赖由 `orion-spring-boot-starter-jpa` 拉入（`flyway-core` + `flyway-mysql`，版本归 `orion-bom`=10.10.0）；starter-jpa 默认注入 `spring.flyway.enabled=false`，业务显式 opt-in 后 baseline 默认值（`baseline-on-migrate=true` / `baseline-version=2.0.0.040`）由 `OrionFlywayDefaultsEnvironmentPostProcessor` 以最低优先级注入（业务可覆盖）。**范围=既有库升级**：基础表仍由 ddl-auto / schema.sql 建，迁移脚本为增量 ALTER；空库「纯 Flyway 全量」需 baseline CREATE 脚本，推迟（见 acceptance 设计偏差）。
> - `stream_id`/`sequence_no`（line 30-38）属 **P2-6**；`received_event` 复合主键/唯一索引（line 41）属 **P2-7**，均不在 P2-4。

> **P2-6 实际落地**（分支 `refactor/p2-6-outbox-stream-meta`，验收 [`acceptance/p2-6-outbox-stream-meta.md`](./acceptance/p2-6-outbox-stream-meta.md)）：
> - `V2_0_0_052` 给 `outbox_event` 加 `stream_id VARCHAR(255) NULL` + `sequence_no BIGINT NOT NULL DEFAULT 0` → 回填 `stream_id = event_id WHERE NULL` → `idx_outbox_stream(stream_id, sequence_no)`。**write-only reservation**：2.0 仅落库，不消费、**不提供 stream 内排序语义**，发布端仍逐条投递（语义不变）。
> - **派生口径**（修订上方 line 38 旧默认 commandId）：写入端取**聚合 ID**（`DomainEvent` 的 `arId`），无则回退 `event_id`；`sequence_no` 2.0 固定 0。`aggregateType:aggregateId` 中的 `aggregateType` 不在写入端 `EventData` 可达元数据内（在上游 `DomainEventEnvelope`，已被展平），故 2.0 仅用 `arId`，类型前缀推迟（见 acceptance 设计偏差）。
> - 端口 `OutboxEventEntity.getStreamId()`（默认回退 `getEventId()`）/`getSequenceNo()`（默认 0）为 **default 方法**，旧实现零破坏。

> **P2-7 实际落地**（分支 `refactor/p2-7-received-event-idempotency`，验收 [`acceptance/p2-7-received-event-idempotency.md`](./acceptance/p2-7-received-event-idempotency.md)）：
> - `V2_0_0_053` 给 `received_event` 加 `consumer_id`（回填 `__default__`）→ 按 `(consumer_id, event_id)` 去重保留最小 id → 条件 DROP 旧单列唯一索引 `idx_event_id`（information_schema 探测，兼容存在/不存在）→ 建复合唯一索引 `uk_received_consumer_event`。**不改主键**（v6 #12：保留代理主键 id）。
> - 幂等粒度「全局 event_id 一次」→「每 consumer 一次」：`IntegrationEventHandlerInvoker` 注入 consumerId（`save(eventData, consumerId)`），捕获对齐 `DataIntegrityViolationException`（`DuplicateKeyException` 为其子类）。consumer_id 取 `orion.event.consumer-id`（默认 `spring.application.name`，再默认 `__default__`；等价 RedisStreamProperties.consumerGroup 默认口径，不耦合 redis）。
> - 端口 `ReceivedEventRepository.save(eventData, consumerId)`/`exists(consumerId, eventId)` 为主签名，旧单参签名留 `@Deprecated` default 委托。


```sql
-- 1. event_record（事件存储，可选）
ALTER TABLE event_record ADD UNIQUE KEY uk_event_id (event_id);
CREATE INDEX idx_event_record_aggr_version ON event_record (aggregate_id, event_version);
ALTER TABLE event_record ADD COLUMN event_type VARCHAR(255);
ALTER TABLE event_record ADD COLUMN schema_version INT NOT NULL DEFAULT 1;

-- 2. outbox_event（补偿核心）
CREATE INDEX idx_outbox_state_retry ON outbox_event (state, next_retry_at, id);
CREATE INDEX idx_outbox_state_time  ON outbox_event (state, timestamp, id);
-- P0-5 review followup 补：lease 过期回收专用，支撑 PROCESSING + claim_at < lease_expired_before 查询
CREATE INDEX idx_outbox_state_claim ON outbox_event (state, claim_at, id);
ALTER TABLE outbox_event ADD COLUMN worker_id VARCHAR(64) NULL;
ALTER TABLE outbox_event ADD COLUMN claim_at DATETIME(3) NULL;
ALTER TABLE outbox_event ADD COLUMN event_type VARCHAR(255);
ALTER TABLE outbox_event ADD COLUMN schema_version INT NOT NULL DEFAULT 1;

-- 2.1+ 启用 stream 化的预留字段（2.0 仅写入，不消费、不提供排序语义；列允许 NULL 兼容老应用）
ALTER TABLE outbox_event ADD COLUMN stream_id VARCHAR(255) NULL;        -- 默认 = 聚合 ID（DomainEvent 的 arId），无则 event_id（长度 255 与 event_id 对齐）
ALTER TABLE outbox_event ADD COLUMN sequence_no BIGINT NOT NULL DEFAULT 0;  -- 默认 = 0；2.1+ 启用 stream 时单调递增

-- 历史数据回填（在 stream_id/sequence_no 添加之后、加索引之前执行）
UPDATE outbox_event SET stream_id = event_id, sequence_no = 0 WHERE stream_id IS NULL;

-- 待回填完成后再加索引，避免大表 ALTER 阻塞
CREATE INDEX idx_outbox_stream ON outbox_event (stream_id, sequence_no);

-- 3. received_event（消费幂等，P2-7 v6 裁决 #12：不改主键，代理主键 + 复合唯一索引）
ALTER TABLE received_event ADD COLUMN consumer_id VARCHAR(255) NOT NULL DEFAULT '__default__';  -- 回填历史行
-- 去重保留最小 id → 删旧单列唯一索引 → 建复合唯一索引（详见 V2_0_0_053）
ALTER TABLE received_event DROP INDEX idx_event_id;
ALTER TABLE received_event ADD UNIQUE KEY uk_received_consumer_event (consumer_id, event_id);

-- 4. worker_registry（PROCESSING 恢复用：记录每个实例的历史 worker_id）
CREATE TABLE worker_registry (
    worker_id   VARCHAR(64)   NOT NULL PRIMARY KEY,
    hostname    VARCHAR(128)  NOT NULL,
    boot_at     DATETIME(3)   NOT NULL,
    exited_at   DATETIME(3)   NULL,
    INDEX idx_hostname_exit (hostname, exited_at)
);
-- 应用启动时 INSERT；正常退出（@PreDestroy）UPDATE exited_at = NOW(3)；
-- 启动恢复时按 hostname 筛选历史 worker_id 中 exited_at IS NULL 的，作为"上次未优雅退出"候选。
```

---

## 2. 关键 SQL 模式

```sql
-- 抢占式 claim（常规：拉起 INIT/FAILED 与租约过期的 PROCESSING）
UPDATE outbox_event
   SET state = 'PROCESSING', worker_id = :w, claim_at = NOW(3)
 WHERE id IN (:ids)
   AND (
        state IN ('INIT', 'FAILED')
        OR (state = 'PROCESSING' AND claim_at < :leaseExpiredBefore)
   );

-- 条件成功
UPDATE outbox_event SET state = 'SUCCEED', updated_at = NOW(3)
 WHERE id = :id AND state = 'PROCESSING' AND worker_id = :w;

-- 条件失败 + 退避
UPDATE outbox_event
   SET state = 'FAILED',
       retry_count = retry_count + 1,
       next_retry_at = :next,
       fail_reason = :reason
 WHERE id = :id AND state = 'PROCESSING' AND worker_id = :w;
```

> 关键点：
> 1. **抢占条件**附带 `worker_id = :w` 检查，避免 worker A 标记 worker B claim 的记录；
> 2. **`leaseExpiredBefore`** 由调用方传入 `NOW(3) - leaseTime`（默认 30s，配置 `orion.outbox.compensation.lease-ms`），仅由租约真正过期的 PROCESSING 行被重新 claim；
> 3. 所有状态迁移都用条件 `WHERE state IN (...) AND worker_id = ...`，配合 `worker_id` 抢占，避免并发调度重复处理。

### 2.1 PROCESSING 卡住的恢复规则（发布中宕机 / 长事务超时）

> 这是**可靠性闭环的关键**：claim 之后业务进程在 `markSucceed` / `markFailed` 之前宕机，记录将停在 `PROCESSING` 状态。
> 不处理这种情况，事件会**永久停滞**，且不被补偿调度感知。

| 触发场景 | 恢复路径 | 实现位置 |
| --- | --- | --- |
| **应用启动**（冷启动 / 滚动重启） | 启动时由 `CompensationStartupRecovery` 执行：把**当前 instance** 历史 `worker_id` 名下的 `PROCESSING` 行直接重置为 `FAILED`（带 `fail_reason='startup-recovery'`），交给常规补偿流程 | `orion-core/outbox` |
| **运行期 lease 过期**（其他实例宕机 / 网络分区 / GC 暂停） | 常规 `claim` SQL 中已包含 `state='PROCESSING' AND claim_at < :leaseExpiredBefore` 分支，被任意活跃 worker 抢回 | `orion-outbox-jpa` |
| **手工运维介入** | 提供 `OutboxAdmin.recover(workerId)` 工具方法（仅 starter-jpa 暴露），用于人工把指定 worker 的 PROCESSING 重置为 FAILED | `orion-outbox-jpa` |

```sql
-- 启动期一次性回放：把本机历史 PROCESSING 重置（worker_id = 当前 instance 启动前最近一次的 id）
UPDATE outbox_event
   SET state = 'FAILED', retry_count = retry_count + 1,
       next_retry_at = NOW(3), fail_reason = 'startup-recovery',
       worker_id = NULL, claim_at = NULL
 WHERE state = 'PROCESSING' AND worker_id = :previousWorkerIdOfThisInstance;
```

> **集成测试必须覆盖（在 `orion-integration-test`）**：
> 1. ✅ 进程被强杀（kill -9）后重启，原 PROCESSING 记录在 5s 内被重新发布；
> 2. ✅ 双实例并发场景下 worker A 持有 PROCESSING 但 lease 过期，worker B 能成功 claim；
> 3. ✅ lease 内的 PROCESSING **不**被其他 worker 抢占（防止过早抢占导致重复发布）；
> 4. ✅ `OutboxAdmin.recover(workerId)` 手动恢复路径。

### 2.2 worker_id 生成约定

- 每个应用实例启动时生成一次：`worker_id = ${HOSTNAME}#${INSTANCE_BOOT_ID}`，其中 `INSTANCE_BOOT_ID` 是 UUID。
- 启动期回放用「本机历史 worker_id 列表」筛选，避免误回收其他实例的活跃 PROCESSING。可用 `worker_registry` 小表记录每次启动的 worker_id（启动写入，正常退出删除）。

---

## 3. 代码迁移与兼容策略

1. **包路径变更**：所有 `com.orion.core.*` 维持原路径，将真正纯 API 类型移入 `com.orion.api.*`（新包），`orion-core` 中保留 `@Deprecated` 类型别名，过渡一个大版本后删除。
2. **注解迁移**：`@CommandHandler` 保留位置，新增 `@QueryHandler`；`@ProjectionProcess` 注释错误同步修正。
3. **Outbox 表升级**：提供 Flyway 脚本 `V2_0_0__upgrade_outbox.sql`，1.x 数据兼容；旧字段 `event_class` 与新字段 `event_type` 双写一个版本周期。
4. **`infrastructure` 模块过渡**：保留 `orion-infrastructure` 一段时间，内容仅为 `@Deprecated` 类型转发；新逻辑全部进入 `orion-core` 与新模块。
5. **starter 兼容**：旧 `orion-spring-boot-starter` 保留并**承担 starter-all 角色**（聚合 core/jpa/redis、等价 1.x 全家桶；**非另建 `-all` artifact 的别名**，P1-7），业务工程升级仅需切换到按需 starter 或直接保留旧名。
6. **示例工程拆分**：`orion-example` 拆成 `example-domain`（聚合）、`example-application`（命令/查询/saga）、`example-api`（HTTP/REST）、`example-bootstrap`（main + 配置），同时演示 starter 按需启用。
7. **配置变更**：新引入的 `orion.*` 配置项与旧 `orion.event-bus.*` 并存一个版本周期；启动时若检测旧 key 给出警告日志。

---

## 4. 数据迁移注意事项

| 事项 | 说明 |
| --- | --- |
| **索引添加方式** | MySQL 建议 `ALGORITHM=INPLACE, LOCK=NONE`；Postgres 建议 `CREATE INDEX CONCURRENTLY` |
| **大表 ALTER 顺序** | 先 ADD COLUMN（NULL 默认值） → 回填 UPDATE → 加索引；避免长时间锁表 |
| **`event_class` → `event_type` 双写** | 2.0 写入两个字段；2.0 读取优先 `event_type`，缺失时回退 `event_class`；2.1 移除 `event_class` 读取，2.2 移除字段 |
| **历史 `stream_id` 默认值** | `event_id` 作为默认 `stream_id`，保证唯一；`sequence_no = 0` |
| **回滚预案** | 每个 Flyway 脚本配套 `undo` SQL（DROP INDEX、DROP COLUMN）；2.0-M1/M2 阶段保留可回滚窗口 |
| **`received_event` 消费幂等升级** | P2-7（v6 #12）：**不改主键**——保留代理主键 `id`，加 `consumer_id` 列 + 复合唯一索引 `uk_received_consumer_event(consumer_id, event_id)` 替换单列唯一索引；老表先按 `(consumer_id, event_id)` 去重保留最小 `id`，旧索引条件 DROP（兼容存在/不存在） |
