-- U2：不可逆的 Outbox 投递契约。
--
-- V061 仅扩展字段。V062 在旧 writer 停止且运维前置检查成功后执行。
-- 它回填混合窗口中最后的 NULL 通道，拒绝无效的不可变标识/快照数据，
-- 然后用按通道的标识替换旧 event_id 键。只允许向前迁移。

UPDATE outbox_event
SET channel = CASE
    WHEN event_kind = 'INTEGRATION' THEN 'DISTRIBUTED'
    ELSE 'LOCAL'
END
WHERE channel IS NULL;

-- 该临时约束特意在删除 idx_event_id 前安装。MySQL 会针对现有行校验它，
-- 因此无效标识数据或非终态 DISTRIBUTED 快照会在唯一键替换前中止迁移。
-- 处于终态的历史 DISTRIBUTED 行可以缺少发布快照。
ALTER TABLE outbox_event
    ADD CONSTRAINT ck_outbox_event_u2_preflight CHECK (
        event_id IS NOT NULL
        AND REGEXP_LIKE(event_id, '[^[:space:]]')
        AND channel IS NOT NULL
        AND REGEXP_LIKE(channel, '[^[:space:]]')
        AND (
            channel <> 'DISTRIBUTED'
            OR state NOT IN ('INIT', 'PROCESSING', 'FAILED')
            OR (
                transport_target IS NOT NULL
                AND REGEXP_LIKE(transport_target, '[^[:space:]]')
                AND topic IS NOT NULL
                AND REGEXP_LIKE(topic, '[^[:space:]]')
            )
        )
    );

ALTER TABLE outbox_event
    MODIFY COLUMN event_id VARCHAR(255) NOT NULL,
    MODIFY COLUMN channel VARCHAR(16) NOT NULL,
    DROP INDEX idx_event_id,
    ADD CONSTRAINT uk_outbox_event_channel UNIQUE (event_id, channel),
    ADD CONSTRAINT ck_outbox_event_event_id_not_blank CHECK (
        REGEXP_LIKE(event_id, '[^[:space:]]')
    );

-- 最终契约由非空白事件标识、两个 NOT NULL 列和复合唯一键组成。
-- 不保留永久的条件 topic/target CHECK，以使终态历史行和 LOCAL 行保持有效。
ALTER TABLE outbox_event
    DROP CHECK ck_outbox_event_u2_preflight;
