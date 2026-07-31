-- U1: Outbox delivery snapshot expand.
--
-- Additive only: all columns remain nullable for rolling compatibility with 2.2 writers.
-- The existing UNIQUE idx_event_id(event_id) and eventId-keyed state machine are intentionally unchanged.

ALTER TABLE outbox_event
    ADD COLUMN channel            VARCHAR(16)  NULL,
    ADD COLUMN transport_target   VARCHAR(16)  NULL,
    ADD COLUMN topic              VARCHAR(255) NULL,
    ADD COLUMN origin_consumer_id VARCHAR(255) NULL;

-- Rows present during migration retain the legacy one-event/one-row topology.
UPDATE outbox_event
SET channel = CASE
    WHEN event_kind = 'INTEGRATION' THEN 'DISTRIBUTED'
    ELSE 'LOCAL'
END
WHERE channel IS NULL;

-- Rollback (valid before U2 contract/fan-out activation):
-- ALTER TABLE outbox_event
--   DROP COLUMN channel,
--   DROP COLUMN transport_target,
--   DROP COLUMN topic,
--   DROP COLUMN origin_consumer_id;
