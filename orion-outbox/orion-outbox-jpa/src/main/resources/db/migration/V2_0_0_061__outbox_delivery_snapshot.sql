-- U1：扩展 Outbox 投递快照。
--
-- 仅追加字段：所有列保持可空，以兼容滚动升级期间的 2.2 writer。
-- 现有 UNIQUE idx_event_id(event_id) 和以 eventId 为键的状态机有意保持不变。

ALTER TABLE outbox_event
    ADD COLUMN channel            VARCHAR(16)  NULL,
    ADD COLUMN transport_target   VARCHAR(16)  NULL,
    ADD COLUMN topic              VARCHAR(255) NULL,
    ADD COLUMN origin_consumer_id VARCHAR(255) NULL;

-- 迁移期间已存在的行保留旧的一事件一行拓扑。
UPDATE outbox_event
SET channel = CASE
    WHEN event_kind = 'INTEGRATION' THEN 'DISTRIBUTED'
    ELSE 'LOCAL'
END
WHERE channel IS NULL;

-- 回滚（在 U2 契约/扇出激活前有效）：
-- ALTER TABLE outbox_event
--   DROP COLUMN channel,
--   DROP COLUMN transport_target,
--   DROP COLUMN topic,
--   DROP COLUMN origin_consumer_id;
