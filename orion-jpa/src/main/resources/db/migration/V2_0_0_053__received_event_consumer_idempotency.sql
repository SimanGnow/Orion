-- V2_0_0_053__received_event_consumer_idempotency.sql
-- P2-7: received_event 消费幂等粒度「全局 event_id 一次」→「每 consumer 一次」（consumer_id + 复合唯一索引）。
--
-- 适用方言：MySQL 8.x（生产）。
--
-- 不改主键（v6 裁决 #12）：保留代理主键 AUTO_INCREMENT id——MySQL DROP PK 受 auto_increment 约束阻塞，
--   复合主键还需 JPA @IdClass 改造扩散，故用「代理主键 + 复合唯一索引」代替复合主键实现 insert-or-fail 幂等。
--
-- 步骤：1) 加 consumer_id（NOT NULL DEFAULT '__default__' 回填历史行）
--       2) 按 (consumer_id, event_id) 去重保留最小 id（防御性：升级前 idx_event_id 单列唯一时通常无重复）
--       3) 条件 DROP 旧单列唯一索引 idx_event_id（兼容「存在/不存在」两种环境，仿 V2_0_0_040）
--       4) 建复合唯一索引 uk_received_consumer_event(consumer_id, event_id)
--
-- Postgres 等效（部署侧自行调整）：DROP INDEX CONCURRENTLY IF EXISTS idx_event_id; CREATE UNIQUE INDEX CONCURRENTLY ...

-- 1. 加 consumer_id（历史行回填 '__default__'）
ALTER TABLE received_event
    ADD COLUMN consumer_id VARCHAR(255) NOT NULL DEFAULT '__default__' COMMENT '消费者标识（每 consumer 一次幂等键前段）';

-- 2. 按 (consumer_id, event_id) 去重，保留最小 id
DELETE r1 FROM received_event r1
    INNER JOIN received_event r2
        ON r1.consumer_id = r2.consumer_id
       AND r1.event_id = r2.event_id
       AND r1.id > r2.id;

-- 3. 条件删除旧单列唯一索引 idx_event_id（兼容历史环境无此索引）
SET @idx_exists := (
    SELECT COUNT(1) FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'received_event'
      AND index_name = 'idx_event_id'
);
SET @drop_sql := IF(@idx_exists > 0,
    'ALTER TABLE received_event DROP INDEX idx_event_id',
    'DO 0'
);
PREPARE drop_stmt FROM @drop_sql;
EXECUTE drop_stmt;
DEALLOCATE PREPARE drop_stmt;

-- 4. 建复合唯一索引（每 consumer 一次）
ALTER TABLE received_event
    ADD UNIQUE INDEX uk_received_consumer_event (consumer_id, event_id),
    ALGORITHM=INPLACE, LOCK=NONE;

-- ----------------------------------------------------------------------------
-- Rollback（手工）：
--   ALTER TABLE received_event DROP INDEX uk_received_consumer_event;
--   ALTER TABLE received_event ADD UNIQUE INDEX idx_event_id (event_id);
--   ALTER TABLE received_event DROP COLUMN consumer_id;
-- ----------------------------------------------------------------------------
