-- U2 Outbox delivery-contract preflight.
--
-- Run only after every 2.2/U1 writer and legacy compensation worker is stopped.
-- Save every result set as part of the deployment audit. A non-zero final count blocks V062.

-- The second backfill closes the rolling-upgrade window opened by V061.
UPDATE outbox_event
SET channel = CASE
    WHEN event_kind = 'INTEGRATION' THEN 'DISTRIBUTED'
    ELSE 'LOCAL'
END
WHERE channel IS NULL;

-- Must be zero before V062. Blank values are invalid as well as NULL values.
SELECT id, event_id, channel, state
FROM outbox_event
WHERE event_id IS NULL OR NOT REGEXP_LIKE(event_id, '[^[:space:]]')
ORDER BY id;

SELECT COUNT(*) AS invalid_event_id_count
FROM outbox_event
WHERE event_id IS NULL OR NOT REGEXP_LIKE(event_id, '[^[:space:]]');

SELECT id, event_id, channel, state
FROM outbox_event
WHERE channel IS NULL OR NOT REGEXP_LIKE(channel, '[^[:space:]]')
ORDER BY id;

SELECT COUNT(*) AS invalid_channel_count
FROM outbox_event
WHERE channel IS NULL OR NOT REGEXP_LIKE(channel, '[^[:space:]]');

-- Every non-terminal DISTRIBUTED snapshot must be publishable without runtime re-resolution.
SELECT id, event_id, channel, state, transport_target, topic
FROM outbox_event
WHERE channel = 'DISTRIBUTED'
  AND state IN ('INIT', 'PROCESSING', 'FAILED')
  AND (
      transport_target IS NULL OR NOT REGEXP_LIKE(transport_target, '[^[:space:]]')
      OR topic IS NULL OR NOT REGEXP_LIKE(topic, '[^[:space:]]')
  )
ORDER BY id;

SELECT COUNT(*) AS incomplete_non_terminal_distributed_snapshot_count
FROM outbox_event
WHERE channel = 'DISTRIBUTED'
  AND state IN ('INIT', 'PROCESSING', 'FAILED')
  AND (
      transport_target IS NULL OR NOT REGEXP_LIKE(transport_target, '[^[:space:]]')
      OR topic IS NULL OR NOT REGEXP_LIKE(topic, '[^[:space:]]')
  );

-- Do not mutate topic or transport_target generically here. Drain the rows to a terminal state,
-- or perform a separately audited one-time backfill using the deployment-time broker and resolver.
