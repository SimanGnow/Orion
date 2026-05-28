-- V2_0_0_020__worker_registry.sql
-- P0-4: PROCESSING 卡住的恢复闭环 —— worker_registry 表
--
-- 适用方言：MySQL 8.x（生产）
-- 对齐文档：doc/project-refactor-plan/04-data-layer.md §2.1 / §2.2
--
-- 用途：
-- 1. 每个应用实例启动时 INSERT 一行（worker_id 由 WorkerIdGenerator 生成为 ${HOSTNAME}#${UUID}）
-- 2. 正常退出（@PreDestroy）UPDATE exited_at = NOW(3)
-- 3. 启动期回放：按 hostname 筛选 exited_at IS NULL 的历史 worker_id，
--    把它们名下的 outbox_event PROCESSING 行重置为 FAILED + 清空 worker_id/claim_at
--
-- worker_id 长度与 outbox_event.worker_id (VARCHAR(255)) 对齐，便于跨表关联

CREATE TABLE IF NOT EXISTS worker_registry (
    worker_id  VARCHAR(255) NOT NULL,
    hostname   VARCHAR(255) NOT NULL,
    boot_at    TIMESTAMP    NOT NULL,
    exited_at  TIMESTAMP    NULL DEFAULT NULL,
    PRIMARY KEY (worker_id),
    INDEX idx_hostname_exit (hostname, exited_at)
) COMMENT 'Outbox worker 注册表：记录每个应用实例的启动/退出生命周期，供启动期 PROCESSING 回放使用';
