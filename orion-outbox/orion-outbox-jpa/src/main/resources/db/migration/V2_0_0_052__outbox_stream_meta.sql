-- V2_0_0_052__outbox_stream_meta.sql
-- P2-6: outbox_event 增 stream_id / sequence_no —— write-only reservation（2.0 仅落库，不消费、不提供排序语义）。
--
-- 适用方言：MySQL 8.x（生产）；其他方言执行前需手工调整 ALTER 语法。
--
-- 派生/回填口径：
--   stream_id —— 写入端优先取聚合 ID（DomainEvent 的 arId），无则回退 event_id；历史行回填 event_id。
--                长度 255 与 event_class/event_id 对齐，避免 fallback=event_id 时截断。
--   sequence_no —— 2.0 固定 0；2.1+ 启用 stream 时才单调递增。
--
-- 顺序：先 ADD NULL 列（避免大表锁）→ 回填 stream_id → 加索引（先回填后建索引，减少在线变更开销）。
-- sequence_no 直接 NOT NULL DEFAULT 0：既有行自动取 0，无需回填。
-- MySQL 8 ADD COLUMN ... DEFAULT 为 INSTANT（8.0.12+）。

ALTER TABLE outbox_event
    ADD COLUMN stream_id   VARCHAR(255) NULL              COMMENT 'stream 归并键（聚合 ID，无则 event_id）；write-only，2.0 不排序',
    ADD COLUMN sequence_no BIGINT       NOT NULL DEFAULT 0 COMMENT 'stream 内序号；write-only，2.0 固定 0';

-- 历史行回填 stream_id = event_id（与写入端无聚合信息时的 fallback 一致）
UPDATE outbox_event SET stream_id = event_id WHERE stream_id IS NULL;

-- 回填后再加索引（2.1+ batch 发布启用时使用；2.0 仅预留）
ALTER TABLE outbox_event
    ADD INDEX idx_outbox_stream (stream_id, sequence_no);

-- ----------------------------------------------------------------------------
-- Rollback（手工）：
--   ALTER TABLE outbox_event DROP INDEX idx_outbox_stream;
--   ALTER TABLE outbox_event DROP COLUMN sequence_no, DROP COLUMN stream_id;
-- ----------------------------------------------------------------------------
