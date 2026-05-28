-- V2_0_0_040__event_record_unique.sql
-- P0-5: 把 event_record.event_id 升级为唯一索引
--
-- 适用方言：MySQL 8.x（生产）
-- 对齐文档：doc/project-refactor-plan/04-data-layer.md §1
--
-- 步骤：
-- 1. 历史数据去重：保留最早 id 的那条，删除其余 event_id 重复行
-- 2. 条件删除旧的非唯一索引 idx_event_id（兼容「索引存在 / 索引不存在」两种历史环境）
-- 3. 新建唯一索引 uk_event_id（ALGORITHM=INPLACE LOCK=NONE）
--
-- Postgres 等效（部署侧自行调整）：
--   DELETE 重复行使用 ROW_NUMBER() OVER (PARTITION BY event_id) 思路；
--   DROP INDEX CONCURRENTLY IF EXISTS idx_event_id;
--   CREATE UNIQUE INDEX CONCURRENTLY uk_event_id ON event_record(event_id);
--
-- 注意：执行前请人工审查重复数据是否符合业务预期。

-- 1. 历史重复 event_id 去重（保留最早一条）
DELETE er1 FROM event_record er1
INNER JOIN event_record er2
    ON er1.event_id = er2.event_id
    AND er1.id > er2.id;

-- 2. 条件删除旧的非唯一索引（兼容历史环境）
--    某些环境 Flyway baseline 后可能不带 idx_event_id；无条件 DROP 会失败。
SET @idx_exists := (
    SELECT COUNT(1) FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'event_record'
      AND index_name = 'idx_event_id'
);
SET @drop_sql := IF(@idx_exists > 0,
    'ALTER TABLE event_record DROP INDEX idx_event_id',
    'DO 0'
);
PREPARE drop_stmt FROM @drop_sql;
EXECUTE drop_stmt;
DEALLOCATE PREPARE drop_stmt;

-- 3. 建立唯一索引
ALTER TABLE event_record
    ADD UNIQUE INDEX uk_event_id (event_id),
    ALGORITHM=INPLACE, LOCK=NONE;
