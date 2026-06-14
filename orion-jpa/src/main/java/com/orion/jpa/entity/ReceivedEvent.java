package com.orion.jpa.entity;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.outbox.jpa.kit.GsonKit;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

/**
 * 已接收集成事件记录（消费幂等）。
 *
 * <p>P2-7：幂等粒度由「全局 event_id 一次」升级为「每 consumer 一次」——新增 {@code consumer_id} 列，
 * 单列唯一索引 {@code idx_event_id} 换为复合唯一索引 {@code uk_received_consumer_event(consumer_id, event_id)}，
 * 使不同 consumer 可各消费同一 event 一次（insert-or-fail 幂等，对标 tram {@code received_messages}）。
 * 保留代理主键 {@code id}（v6 裁决 #12：不改主键，避免 MySQL DROP PK 受 auto_increment 约束 + JPA @IdClass 扩散）。</p>
 */
@Entity
@Table(name = "received_event", indexes = {
        @Index(name = "uk_received_consumer_event", columnList = "consumer_id, event_id", unique = true)
})
@Getter
@NoArgsConstructor
public class ReceivedEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 消费者标识（P2-7）：每 consumer 一次幂等键的前段；历史行回填 {@code __default__}。 */
    @Column(name = "consumer_id", nullable = false)
    @ColumnDefault("'__default__'")
    private String consumerId = "__default__";

    /** 事件ID */
    private String eventId;

    /** 事件完整类名 */
    private String eventClass;

    /** 事件数据（JSON格式） */
    @Column(columnDefinition = "JSON")
    private String eventData;

    /** 创建时间 */
    @CreationTimestamp
    private Instant timestamp;

    /** 版本号（乐观锁） */
    @Version
    private Long version;

    public ReceivedEvent(IntegrationEventData<?> eventData, String consumerId) {
        this.eventData = GsonKit.toJson(eventData.getPayload());
        this.eventClass = eventData.getPayload().getClass().getName();
        this.eventId = eventData.getPayload().getId();
        this.consumerId = (consumerId == null || consumerId.isBlank()) ? "__default__" : consumerId;
    }

    /**
     * @deprecated P2-7 起以带 {@code consumerId} 的构造为主入口；本构造按 {@code __default__} 消费者落库，兼容旧调用。
     */
    @Deprecated
    public ReceivedEvent(IntegrationEventData<?> eventData) {
        this(eventData, "__default__");
    }
}
