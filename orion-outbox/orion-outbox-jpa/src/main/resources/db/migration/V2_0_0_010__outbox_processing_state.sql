-- V2_0_0_010__outbox_processing_state.sql
-- P0-3: Outbox 状态枚举 PREPARED → PROCESSING 重命名 + worker_id / claim_at 抢占字段
--
-- 适用方言：MySQL 8.x（生产）；其他方言执行前需手工调整 ALTER 语法
--
-- 部署说明：
-- 1. 本项目尚未引入 Flyway 依赖（P0-3 不在 outbox-jpa 引入 flyway-core）。
--    生产部署需自行启用 Flyway 或将此 SQL 作为 DBA 手工迁移脚本执行。
-- 2. dev/test 环境通常 ddl-auto=update，OutboxEvent 实体字段变更会被 Hibernate
--    自动创建为新列；状态值的 UPDATE 仅对 production / pre-prod 有效数据生效。
-- 3. 取消 @Version 字段（OutboxEvent#version）已从实体移除，由 worker_id 抢占替代。
--    如生产表存在历史 `version` 列，安全做法是单独迁移：先观察确无并发读 version，
--    再 ALTER TABLE outbox_event DROP COLUMN version（MySQL 8 InnoDB 支持 INPLACE）。

-- 1. 历史 PREPARED 数据迁移为 PROCESSING
UPDATE outbox_event
SET state = 'PROCESSING'
WHERE state = 'PREPARED';

-- 2. 新增 worker_id / claim_at 列（NULL 允许，符合非 PROCESSING 状态语义）
ALTER TABLE outbox_event
    ADD COLUMN worker_id VARCHAR(255) NULL COMMENT '抢占者 ID（${HOSTNAME}#${UUID}）',
    ADD COLUMN claim_at  TIMESTAMP    NULL COMMENT '抢占时间戳（PROCESSING 期间持续刷新）';

-- 3. 复合索引（lease 过期 / worker 名下恢复查询会使用）
--    与 P0-5 的索引补齐保持独立，避免锁表叠加
ALTER TABLE outbox_event
    ADD INDEX idx_outbox_worker_state (worker_id, state);
