-- V2_0_0_051__event_record_event_type.sql
-- P2-4: event_record 事件元数据一等化 —— 业务事件类型 event_type + schema 版本 schema_version。
--
-- 适用方言：MySQL 8.x（生产）；其他方言执行前需手工调整 ALTER 语法。
--
-- 与 outbox_event 不同：event_record 无同名 event_type 枚举列冲突，直接 ADD COLUMN。
-- 双写：DomainEventRecord 构造器写入 event_type = event_class（FQCN），schema_version = 1；
--   历史行 event_type 留 NULL。读路径接入 EventTypeRegistry/codec 由 P2-8 完成（本任务仅落库 + 双写）。
--
-- MySQL 8 ADD COLUMN ... DEFAULT 为 INSTANT（8.0.12+）。

ALTER TABLE event_record
    ADD COLUMN event_type     VARCHAR(128) NULL     COMMENT '业务事件类型（如 order.created）',
    ADD COLUMN schema_version INT          NOT NULL DEFAULT 1 COMMENT '事件 schema 版本';

-- ----------------------------------------------------------------------------
-- Rollback（手工）：
--   ALTER TABLE event_record DROP COLUMN schema_version, DROP COLUMN event_type;
-- ----------------------------------------------------------------------------
