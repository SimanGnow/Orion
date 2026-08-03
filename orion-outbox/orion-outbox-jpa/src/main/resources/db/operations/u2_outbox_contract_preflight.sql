-- U2 Outbox 投递契约前置检查。
--
-- 仅在所有 2.2/U1 writer 和旧补偿 worker 停止后运行。
-- 将每个结果集作为部署审计的一部分保存。最终计数非零时阻止 V062。

-- 第二次回填关闭 V061 打开的滚动升级窗口。
UPDATE outbox_event
SET channel = CASE
    WHEN event_kind = 'INTEGRATION' THEN 'DISTRIBUTED'
    ELSE 'LOCAL'
END
WHERE channel IS NULL;

-- V062 前必须为零。空白值与 NULL 值同样无效。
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

-- 每个非终态 DISTRIBUTED 快照都必须能够无需运行时重新解析即可发布。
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

-- 不要在此处泛化修改 topic 或 transport_target。将这些行清理到终态，
-- 或使用部署时的 broker 和 resolver 执行经过单独审计的一次性回填。
