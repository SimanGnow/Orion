-- V2_0_0_030__outbox_indexes.sql
-- P0-5: Outbox 补偿查询索引补齐
--
-- 适用方言：MySQL 8.x（生产）
-- 对齐文档：doc/project-refactor-plan/04-data-layer.md §1
--
-- 索引设计：
-- 1. idx_outbox_state_retry (state, next_retry_at, id) —— 补偿调度查询主索引
--    用于 SELECT WHERE state IN (INIT,FAILED) AND next_retry_at < NOW ORDER BY timestamp, id
--    覆盖 JpaOutboxFindNextRetry 主路径
-- 2. idx_outbox_state_time (state, timestamp, id) —— PROCESSING lease 过期回收 / 状态统计查询
--    用于 SELECT WHERE state = PROCESSING AND claim_at < lease_expired_before ORDER BY timestamp, id
--    支持 P0-4 引入的 lease-aware findNextRetry 路径
--
-- 在线 DDL：
--   MySQL 8.x InnoDB：ALGORITHM=INPLACE LOCK=NONE 不阻塞读写
--   Postgres：改用 CREATE INDEX CONCURRENTLY（语法差异，部署侧自行调整）

CREATE INDEX idx_outbox_state_retry
    ON outbox_event (state, next_retry_at, id)
    ALGORITHM=INPLACE LOCK=NONE;

CREATE INDEX idx_outbox_state_time
    ON outbox_event (state, timestamp, id)
    ALGORITHM=INPLACE LOCK=NONE;
