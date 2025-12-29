package com.orion.outbox.jpa.entity;

import com.orion.core.constans.BaseEnum;
import com.orion.core.constans.BaseEnumConverter;
import com.orion.core.event.data.DomainEventData;
import com.orion.core.event.data.EventData;
import com.orion.core.event.data.IntegrationEventData;
import com.orion.core.outbox.OutboxEventEntity;
import com.orion.core.util.JsonUtil;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

/**
 * 事件Outbox表实体
 * 用于存储待发布的领域事件
 */
@Entity
@Table(name = "outbox_event", indexes = {
    @Index(name = "idx_event_id", columnList = "event_id", unique = true)
})
@Getter
@Setter
@NoArgsConstructor
public class OutboxEvent implements OutboxEventEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 事件ID */
    private String eventId;

    /** 事件完整类名 */
    private String eventClass;

    /** 事件数据（JSON格式） */
    @Column(columnDefinition = "JSON")
    private String eventData;

    /** 事件类型：DOMAIN 或 INTEGRATION */
    @Enumerated(EnumType.STRING)
    private OutboxEventEntity.EventType eventType;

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

    /** 版本号（乐观锁） */
    @Version
    private Long version;

    public OutboxEvent(EventData<?> eventData) {
        this.eventData = JsonUtil.toJSONString(eventData.getPayload());
        this.eventClass = eventData.getPayload().getClass().getName();
        this.eventId = eventData.getPayload().getId();
        this.raisedAt = eventData.getTimestamp();
        this.retryCount = 0;
        this.maxRetries = 3;

        if (eventData instanceof IntegrationEventData) {
            this.eventType = OutboxEventEntity.EventType.INTEGRATION;
        } else if (eventData instanceof DomainEventData) {
            this.eventType = OutboxEventEntity.EventType.DOMAIN;
        } else {
            throw new IllegalArgumentException("Unsupported event data type: " + eventData.getClass().getName());
        }
    }

    // 实现OutboxEventEntity接口的便捷方法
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
