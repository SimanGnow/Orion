-- V2_0_0_060__projection_checkpoint.sql
-- C3a (ADR-0006 §2.7): 投影断点续传 checkpoint 表（additive 新表，不改现有 schema）。
--
-- 复合键 (projection_name, shard) + last_processed_position + 审计列。
-- shard = broker 分片标识（带 scheme 前缀：kafka:<topic>:<partition> / redis:<streamKey>）。
-- last_processed_position = 不透明 broker 位点 token（Kafka offset 字符串 / Redis RecordId <ms>-<seq>）。
--
-- 单调推进守卫由 JpaProjectionCheckpointStore 实现承载（按 shard scheme 选 comparator）。
-- 不承担去重（去重复用 received_event (consumer_id, event_id) 唯一约束，P2-7）。
--
-- 适用方言：MySQL 8.x（生产）。Postgres 等效（部署侧自行调整）。

CREATE TABLE projection_checkpoint (
    id                      BIGINT       NOT NULL AUTO_INCREMENT COMMENT '代理主键',
    projection_name         VARCHAR(255) NOT NULL                COMMENT '投影名（复合键之一，对应 Projection.projectionName）',
    shard                   VARCHAR(512) NOT NULL                COMMENT '分片标识（复合键之一，带 scheme 前缀 kafka:/redis:）',
    last_processed_position VARCHAR(255) NOT NULL                COMMENT '已处理到的最新位点（不透明 broker token，Kafka offset / Redis RecordId）',
    created_at              TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP                                COMMENT '创建时间',
    updated_at              TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP    COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE INDEX uk_projection_shard (projection_name, shard)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='投影断点续传位点（C3a additive，ADR-0006 §2.7）';

-- ----------------------------------------------------------------------------
-- Rollback（手工）：
--   DROP TABLE projection_checkpoint;
-- ----------------------------------------------------------------------------
