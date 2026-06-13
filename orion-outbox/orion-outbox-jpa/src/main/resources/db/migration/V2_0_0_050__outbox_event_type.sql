-- V2_0_0_050__outbox_event_type.sql
-- P2-4: outbox_event 事件元数据一等化 —— 业务事件类型 event_type + schema 版本 schema_version。
--
-- 适用方言：MySQL 8.x（生产）；其他方言执行前需手工调整 ALTER 语法。
--
-- 列名冲突让位（v6 裁决 #11）：
--   现有 event_type 列承载 DOMAIN/INTEGRATION 枚举（实体字段已改名 eventKind）。
--   本脚本先把它 RENAME 为 event_kind，再新增承载「业务事件类型字符串」的 event_type 列，
--   避免直接 ADD COLUMN event_type 与既有同名列冲突。OutboxEventEntity.getEventType() 留
--   @Deprecated default shim 委托 getEventKind()，旧调用点行为等价。
--
-- MySQL 8 执行特性：RENAME COLUMN 为 INSTANT（仅改元数据）；ADD COLUMN ... DEFAULT 在
--   8.0.12+ 为 INSTANT。大表在线变更无需 pt-osc。Postgres 应改用 RENAME COLUMN + ADD COLUMN（语法兼容）。
--
-- 双写/读策略（04 §4）：2.0 双写期 event_type 默认 = event_class（FQCN），历史行 event_type 留 NULL，
--   读优先 event_type、回退 event_class（JpaOutboxEventMapper.resolveEventClass）。本脚本不回填历史行，
--   使「历史 event_class 数据按回退路径反序列化」可被验收测试覆盖。

-- 1. 枚举列让位：event_type -> event_kind（保留原 VARCHAR 类型与 DOMAIN/INTEGRATION 数据）
ALTER TABLE outbox_event
    RENAME COLUMN event_type TO event_kind;

-- 2. 新增业务事件类型列（NULL：历史行回退 event_class）+ schema 版本列（NOT NULL DEFAULT 1）
ALTER TABLE outbox_event
    ADD COLUMN event_type     VARCHAR(255) NULL     COMMENT '业务事件类型（如 order.created），替代 className 做反序列化路由',
    ADD COLUMN schema_version INT          NOT NULL DEFAULT 1 COMMENT '事件 schema 版本（配合 EventTypeRegistry）';

-- ----------------------------------------------------------------------------
-- Rollback（Flyway Community 无自动 undo，下列为手工回滚 SQL）：
--   ALTER TABLE outbox_event DROP COLUMN schema_version, DROP COLUMN event_type;
--   ALTER TABLE outbox_event RENAME COLUMN event_kind TO event_type;
-- ----------------------------------------------------------------------------
