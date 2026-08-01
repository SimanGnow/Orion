package com.orion.outbox.jpa.entity;

import com.orion.api.event.data.DomainEventData;
import com.orion.api.event.data.EventData;
import com.orion.api.event.data.IntegrationEventData;
import com.orion.outbox.jpa.kit.GsonKit;
import com.orion.core.outbox.OutboxEventEntity;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.registry.RegisteredEvent;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

/**
 * 事件Outbox表实体
 * 用于存储待发布的领域事件
 */
@Entity
@Table(name = "outbox_event", indexes = {
    @Index(name = "uk_outbox_event_channel", columnList = "event_id, channel", unique = true),
    // P0-3: worker_id 抢占查询（recoverStaleProcessing 等）
    @Index(name = "idx_outbox_worker_state", columnList = "worker_id, state"),
    // P0-5: 补偿调度 INIT/FAILED 主路径
    @Index(name = "idx_outbox_state_retry", columnList = "state, next_retry_at, id"),
    // P0-5: 状态时间排序（ORDER BY timestamp, id 优化）
    @Index(name = "idx_outbox_state_time", columnList = "state, timestamp, id"),
    // P0-5 P1 fix: PROCESSING lease 过期回收专用（state, claim_at, id）
    @Index(name = "idx_outbox_state_claim", columnList = "state, claim_at, id"),
    // P2-6: stream 归并键预留索引（write-only，2.1+ batch 发布启用时使用）
    @Index(name = "idx_outbox_stream", columnList = "stream_id, sequence_no")
})
@Getter
@Setter
@NoArgsConstructor
public class OutboxEvent implements OutboxEventEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** U2 durable delivery identity; V062 makes null/blank values illegal. */
    @Column(name = "event_id", length = 255, nullable = false)
    private String eventId;

    /** 事件完整类名 */
    private String eventClass;

    /** 事件数据（JSON格式） */
    @Column(columnDefinition = "JSON")
    private String eventData;

    /** 事件种类：DOMAIN 或 INTEGRATION（P2-4 由 eventType 改名，让位业务事件类型列 event_type）。 */
    @Enumerated(EnumType.STRING)
    @Column(name = "event_kind")
    private OutboxEventEntity.EventType eventKind;

    /**
     * 业务事件类型（列 event_type）：P2-4 替代 className 做反序列化路由（配合 EventTypeRegistry）。
     * 2.0 双写期默认 = eventClass（FQCN），读优先本字段、回退 eventClass。
     */
    @Column(name = "event_type", length = 255)
    private String eventTypeName;

    /** 事件 schema 版本（列 schema_version），默认 1。@ColumnDefault 让 ddl-auto 生成的列也带 DEFAULT 1（对齐 Flyway 脚本）。 */
    @Column(name = "schema_version", nullable = false)
    @ColumnDefault("1")
    private int schemaVersion = 1;

    /**
     * stream 归并键（列 stream_id）：P2-6 write-only reservation——同一聚合产生的事件归并标识。
     * 写入端取聚合 ID（DomainEvent 的 arId），无则回退 event_id；长度 255 与 event_id 对齐避免截断。
     * 2.0 仅落库，不消费、不提供排序语义。
     */
    @Column(name = "stream_id", length = 255)
    private String streamId;

    /** stream 内序号（列 sequence_no）：P2-6 write-only reservation，2.0 固定 0。@ColumnDefault 对齐 Flyway。 */
    @Column(name = "sequence_no", nullable = false)
    @ColumnDefault("0")
    private long sequenceNo = 0L;

    /** Actual delivery channel snapshot; V062 makes it part of the durable identity. */
    @Enumerated(EnumType.STRING)
    @Column(name = "channel", length = 16, nullable = false)
    private Channel channel;

    /** 分布式传输适配器快照；U1 可空且不写入。 */
    @Column(name = "transport_target", length = 16)
    private String transportTarget;

    /** 分布式 topic 快照；U1 可空且不写入。 */
    @Column(name = "topic", length = 255)
    private String topic;

    /** LOCAL_FIRST 来源 consumerId；U1 write-only 预留。 */
    @Column(name = "origin_consumer_id", length = 255)
    private String originConsumerId;

    /** 事件状态 */
    @Enumerated(EnumType.STRING)
    private OutboxEventEntity.EventState state = OutboxEventEntity.EventState.INIT;

    /** 重试次数 */
    private Integer retryCount = 0;

    /** 最大重试次数 */
    private Integer maxRetries = 3;

    /** 下次重试时间 */
    private Instant nextRetryAt;

    /** 错误信息 */
    @Column(columnDefinition = "TEXT")
    private String errorMessage;

    /**
     * worker_id：当前持有 PROCESSING 行的 worker 标识（${HOSTNAME}#${UUID} 形式，P0-4 引入 WorkerIdGenerator 后由其统一生成）。
     * INIT/SUCCEED/FAILED 状态下可为 null。
     */
    private String workerId;

    /**
     * claim_at：本次抢占（INIT/FAILED → PROCESSING）的时间戳。
     * 配合 lease 机制判定 PROCESSING 是否过期（P0-4 启用）。
     */
    private Instant claimAt;

    /** 事件产生事件 */
    private Instant raisedAt;

    /** 创建时间 */
    @CreationTimestamp
    private Instant timestamp;

    /** 更新时间 */
    @UpdateTimestamp
    private Instant updatedAt;

    /** 处理时间 */
    private Instant processedAt;

    public OutboxEvent(EventData<?> eventData) {
        var payload = eventData.getPayload();
        this.eventData = GsonKit.toJson(payload);
        this.eventClass = payload.getClass().getName();
        this.eventId = payload.getId();
        this.raisedAt = eventData.getTimestamp();
        this.retryCount = 0;
        this.maxRetries = 3;
        applyRegisteredEventMetadata(payload);

        if (eventData instanceof IntegrationEventData) {
            this.eventKind = OutboxEventEntity.EventType.INTEGRATION;
            // 集成事件无聚合归并键，stream_id 回退 event_id
            this.streamId = this.eventId;
        } else if (eventData instanceof DomainEventData<?> domainData) {
            this.eventKind = OutboxEventEntity.EventType.DOMAIN;
            // P2-6：优先用聚合 ID 作 stream 归并键，无则回退 event_id
            // （aggregateType 不在写入端 EventData 可达元数据内，见验收设计偏差；2.1+ 启用 stream 时再补类型前缀）
            String aggregateId = domainData.getArId();
            this.streamId = (aggregateId != null && !aggregateId.isBlank()) ? aggregateId : this.eventId;
        } else {
            throw new IllegalArgumentException("Unsupported event data type: " + eventData.getClass().getName());
        }
        // U1 只固化 2.2 既有单通道拓扑，不解析 @Published 或 broker 配置。
        this.channel = OutboxEventEntity.super.getChannel();
        // P2-6：sequence_no 2.0 固定 0（write-only reservation，不提供排序语义）
        this.sequenceNo = 0L;
    }

    /**
     * 从 U3 已解析的投递快照建立持久化行，不再读取事件注解或运行时 broker 配置。
     */
    public OutboxEvent(OutboxDelivery delivery) {
        var eventData = delivery.eventData();
        var payload = eventData.getPayload();
        this.eventData = GsonKit.toJson(payload);
        this.eventClass = payload.getClass().getName();
        this.eventId = eventData.getEventId();
        this.raisedAt = eventData.getTimestamp();
        this.eventKind = OutboxEventEntity.EventType.DOMAIN;
        this.eventTypeName = delivery.eventType();
        this.schemaVersion = delivery.schemaVersion();
        this.streamId = delivery.partitionKey();
        this.sequenceNo = 0L;
        this.channel = delivery.channel();
        this.transportTarget = delivery.transportTarget();
        this.topic = delivery.topic();
        this.originConsumerId = delivery.originConsumerId();
        this.retryCount = 0;
        this.maxRetries = 3;
    }

    /**
     * 新值优先；混版旧实例写出的 null 按 event_kind 回退，保持 2.2 读取行为。
     */
    @Override
    public Channel getChannel() {
        return this.channel != null ? this.channel : OutboxEventEntity.super.getChannel();
    }

    private void applyRegisteredEventMetadata(Object payload) {
        RegisteredEvent registered = payload.getClass().getAnnotation(RegisteredEvent.class);
        if (registered != null) {
            this.eventTypeName = registered.type();
            this.schemaVersion = registered.version();
            return;
        }
        // 未标注 @RegisteredEvent 的事件保持 P2-4 兼容双写：业务事件类型 = FQCN，schema 版本 = 1
        this.eventTypeName = this.eventClass;
        this.schemaVersion = 1;
    }

    @Override
    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    /**
     * 准备重试
     */
    @Override
    public boolean prepareForRetry() {
        // 超过重试次数
        if (this.retryCount >= this.maxRetries) {
            return false;
        }

        if (this.state != OutboxEventEntity.EventState.FAILED && this.state != OutboxEventEntity.EventState.INIT) {
            return false;
        }

        this.retryCount++;
        // 计算下次重试时间（指数退避）
        long delayMinutes = (long) Math.pow(2, this.retryCount);
        this.nextRetryAt = Instant.now().plusSeconds(delayMinutes * 60);
        return true;
    }
}
