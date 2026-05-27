-- V2_0_0_040__event_record_unique.sql
-- P0-5: 把 event_record.event_id 升级为唯一索引
--
-- 适用方言：MySQL 8.x（生产）
-- 对齐文档：doc/project-refactor-plan/04-data-layer.md §1
--
-- 步骤：
-- 1. 历史数据去重：保留最早 id 的那条，删除其余 event_id 重复行
-- 2. 删除旧的非唯一 idx_event_id 索引
-- 3. 新建唯一索引 uk_event_id（ALGORITHM=INPLACE LOCK=NONE）
--
-- Postgres 等效（部署侧自行调整）：
--   CREATE UNIQUE INDEX CONCURRENTLY uk_event_id ON event_record(event_id);
--   DROP INDEX CONCURRENTLY idx_event_id;
--
-- 注意：执行前请人工审查重复数据是否符合业务预期。

-- 1. 历史重复 event_id 去重（保留最早一条）
DELETE er1 FROM event_record er1
INNER JOIN event_record er2
    ON er1.event_id = er2.event_id
    AND er1.id > er2.id;

-- 2. 删除旧的非唯一索引（如存在）
ALTER TABLE event_record
    DROP INDEX idx_event_id;

-- 3. 建立唯一索引
ALTER TABLE event_record
    ADD UNIQUE INDEX uk_event_id (event_id),
    ALGORITHM=INPLACE, LOCK=NONE;
