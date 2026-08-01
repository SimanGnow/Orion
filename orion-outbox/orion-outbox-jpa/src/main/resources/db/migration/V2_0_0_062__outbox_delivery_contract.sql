-- U2: irreversible Outbox delivery contract.
--
-- V061 was expand-only. V062 runs after old writers stop and the operational preflight succeeds.
-- It backfills the final mixed-window NULL channels, rejects invalid immutable identity/snapshot data,
-- then replaces the legacy event_id key with per-channel identity. Roll forward only.

UPDATE outbox_event
SET channel = CASE
    WHEN event_kind = 'INTEGRATION' THEN 'DISTRIBUTED'
    ELSE 'LOCAL'
END
WHERE channel IS NULL;

-- This temporary constraint is deliberately installed before dropping idx_event_id. MySQL validates it
-- against existing rows, so bad identity data or non-terminal DISTRIBUTED snapshots abort the migration
-- before the unique-key replacement. Terminal historical DISTRIBUTED rows may lack publish snapshots.
ALTER TABLE outbox_event
    ADD CONSTRAINT ck_outbox_event_u2_preflight CHECK (
        event_id IS NOT NULL
        AND CHAR_LENGTH(TRIM(event_id)) > 0
        AND channel IS NOT NULL
        AND CHAR_LENGTH(TRIM(channel)) > 0
        AND (
            channel <> 'DISTRIBUTED'
            OR state NOT IN ('INIT', 'PROCESSING', 'FAILED')
            OR (
                transport_target IS NOT NULL
                AND CHAR_LENGTH(TRIM(transport_target)) > 0
                AND topic IS NOT NULL
                AND CHAR_LENGTH(TRIM(topic)) > 0
            )
        )
    );

ALTER TABLE outbox_event
    MODIFY COLUMN event_id VARCHAR(255) NOT NULL,
    MODIFY COLUMN channel VARCHAR(16) NOT NULL,
    DROP INDEX idx_event_id,
    ADD CONSTRAINT uk_outbox_event_channel UNIQUE (event_id, channel),
    ADD CONSTRAINT ck_outbox_event_event_id_not_blank CHECK (
        CHAR_LENGTH(TRIM(event_id)) > 0
    );

-- The permanent contract is a non-blank event identity, two NOT NULL columns, and the composite unique key.
-- Keep no permanent conditional topic/target CHECK so terminal historical rows and LOCAL rows remain valid.
ALTER TABLE outbox_event
    DROP CHECK ck_outbox_event_u2_preflight;
