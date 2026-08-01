-- P0-4 P1 修复：autoconfig 启动路径 IT seed data
-- 模拟「上一实例 kill -9 后留下的残留状态」：
-- 1. worker_registry 行 exited_at IS NULL（未被 @PreDestroy 标记）
-- 2. outbox_event 行 state=PROCESSING、worker_id 指向那个 unclean 实例

INSERT INTO worker_registry (worker_id, hostname, boot_at, exited_at)
VALUES ('startup-it-host#predecessor', 'startup-it-host', '2024-01-01 00:00:00', NULL);

-- P2-4：event_type 枚举列改名 event_kind；DOMAIN/INTEGRATION 值写入 event_kind。
-- 业务 event_type 列留空（模拟 P1 历史行），反序列化经 event_class 回退路径；schema_version 由 @ColumnDefault("1") 兜底。
INSERT INTO outbox_event
    (event_id, event_class, event_data, event_kind, channel, state, worker_id, claim_at,
     retry_count, max_retries, next_retry_at, raised_at, timestamp, updated_at)
VALUES (
    'evt-startup-recovered',
    'com.orion.it.outbox.TestRecoveredIntegrationEvent',
    '{"id":"iEvent-startup","topic":"startup-recovery-topic","raisedAt":"2024-01-01T00:00:30Z"}',
    'INTEGRATION',
    'DISTRIBUTED',
    'PROCESSING',
    'startup-it-host#predecessor',
    '2024-01-01 00:01:00',
    0,
    3,
    NULL,
    '2024-01-01 00:00:30',
    '2024-01-01 00:00:30',
    '2024-01-01 00:01:00'
);
