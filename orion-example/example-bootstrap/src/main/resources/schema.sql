-- ============================================================
-- Orion 示例（P1-8）基线 DDL（MySQL 8.x）
-- 对齐 Hibernate `SpringPhysicalNamingStrategy`（camelCase → snake_case）输出列名与类型。
-- 全部 `CREATE TABLE IF NOT EXISTS` 保证幂等；索引内联在 CREATE TABLE 中，避免 MySQL 8 不支持
-- `CREATE INDEX IF NOT EXISTS` 导致二次启动报错。索引声明与 entity @Index 一致，消除 Hibernate
-- validate 不匹配的可能（validate 实际不校验索引，但正式场景建议对齐）。
-- ============================================================

-- ------------------------------ 订单表 ------------------------------
CREATE TABLE IF NOT EXISTS orders (
    -- OrderId 嵌入式主键（@EmbeddedId: @Column(name = "order_id")）
    order_id      VARCHAR(255) NOT NULL,
    customer_id   VARCHAR(255) NOT NULL,
    customer_name VARCHAR(255) NOT NULL,
    total_amount  DECIMAL(10, 2) NOT NULL,
    status        VARCHAR(20)  NOT NULL,
    remark        VARCHAR(500),

    -- AggregateRoot（@MappedSuperclass）公共字段
    created_at TIMESTAMP NULL,
    created_by VARCHAR(255),
    creator    VARCHAR(255),
    updated_at TIMESTAMP NULL,
    updated_by VARCHAR(255),
    updater    VARCHAR(255),
    del_flag   INT,
    _version   BIGINT,

    PRIMARY KEY (order_id)
) COMMENT '订单（示例聚合根）';

-- ------------------------------ Outbox 事件表 ------------------------------
CREATE TABLE IF NOT EXISTS outbox_event (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    event_id      VARCHAR(255),
    event_class    VARCHAR(255),
    event_data     JSON,
    -- P2-4: 原 event_type 枚举列改名 event_kind；event_type 改为承载业务事件类型字符串
    event_kind     VARCHAR(255),
    event_type     VARCHAR(255),
    schema_version INT          NOT NULL DEFAULT 1,
    -- P2-6: stream 归并键预留（write-only，2.0 不排序）
    stream_id      VARCHAR(255),
    sequence_no    BIGINT       NOT NULL DEFAULT 0,
    -- 2.3-U1: 投递快照 expand（nullable 以兼容混版旧 writer）
    channel        VARCHAR(16),
    transport_target VARCHAR(16),
    topic          VARCHAR(255),
    origin_consumer_id VARCHAR(255),
    state          VARCHAR(255),
    retry_count    INT,
    max_retries    INT,
    next_retry_at  TIMESTAMP NULL,
    error_message  TEXT,
    worker_id      VARCHAR(255),
    claim_at       TIMESTAMP NULL,
    raised_at      TIMESTAMP NULL,
    timestamp      TIMESTAMP NULL,
    updated_at     TIMESTAMP NULL,
    processed_at   TIMESTAMP NULL,

    PRIMARY KEY (id),
    UNIQUE KEY idx_event_id (event_id),
    KEY idx_outbox_worker_state (worker_id, state),
    KEY idx_outbox_state_retry  (state, next_retry_at, id),
    KEY idx_outbox_state_time   (state, timestamp, id),
    KEY idx_outbox_state_claim  (state, claim_at, id),
    KEY idx_outbox_stream       (stream_id, sequence_no)
) COMMENT '事件 Outbox（持久化领域事件/集成事件）';

-- ------------------------------ Worker 注册表 ------------------------------
CREATE TABLE IF NOT EXISTS worker_registry (
    worker_id VARCHAR(255) NOT NULL,
    hostname  VARCHAR(255) NOT NULL,
    boot_at   TIMESTAMP    NOT NULL,
    exited_at TIMESTAMP    NULL DEFAULT NULL,

    PRIMARY KEY (worker_id),
    KEY idx_hostname_exit (hostname, exited_at)
) COMMENT 'Outbox worker 注册表';

-- ------------------------------ 领域事件记录表 ------------------------------
CREATE TABLE IF NOT EXISTS event_record (
    id            BIGINT NOT NULL AUTO_INCREMENT,
    event_id      VARCHAR(255),
    aggregate_id  VARCHAR(255),
    event_class   VARCHAR(255),
    event_type    VARCHAR(255),
    schema_version INT NOT NULL DEFAULT 1,
    event_data    JSON,
    raised_at     TIMESTAMP NULL,
    event_version BIGINT,
    version       BIGINT,

    PRIMARY KEY (id),
    KEY idx_aggregate_id (aggregate_id),
    UNIQUE KEY uk_event_id (event_id)
) COMMENT '领域事件记录（JPA 持久化）';

-- ------------------------------ 已接收集成事件表 ------------------------------
CREATE TABLE IF NOT EXISTS received_event (
    id          BIGINT NOT NULL AUTO_INCREMENT,
    -- P2-7: 每 consumer 一次幂等——consumer_id + 复合唯一索引
    consumer_id VARCHAR(255) NOT NULL DEFAULT '__default__',
    event_id    VARCHAR(255),
    event_class VARCHAR(255),
    event_data  JSON,
    timestamp   TIMESTAMP NULL,
    version     BIGINT,

    PRIMARY KEY (id),
    UNIQUE KEY uk_received_consumer_event (consumer_id, event_id)
) COMMENT '已接收集成事件（去重/幂等，P2-7 每 consumer 一次）';
