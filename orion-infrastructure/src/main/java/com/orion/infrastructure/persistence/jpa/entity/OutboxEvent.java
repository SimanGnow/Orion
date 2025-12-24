package com.orion.infrastructure.persistence.jpa.entity;

import com.orion.core.constans.BaseEnum;
import com.orion.core.constans.BaseEnumConverter;
import com.orion.core.event.data.DomainEventData;
import com.orion.core.event.data.EventData;
import com.orion.core.event.data.IntegrationEventData;
import com.orion.core.util.JsonUtil;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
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
@NoArgsConstructor
public class OutboxEvent {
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
    private EventType eventType;

    /** 事件状态 */
    private EventState state = EventState.INIT;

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
            this.eventType = EventType.INTEGRATION;
        } else if (eventData instanceof DomainEventData) {
            this.eventType = EventType.DOMAIN;
        } else {
            throw new IllegalArgumentException("Unsupported event data type: " + eventData.getClass().getName());
        }
    }

    // 事件类型枚举
    public enum EventType {
        DOMAIN,
        INTEGRATION
    }

    public enum EventState implements BaseEnum {
        /** 初始状态 */
        INIT(0, "init"),

        /** 待确认发送结果 */
        PREPARED(1, "prepared"),

        /** 已发送 */
        SUCCEED(2, "succeed"),

        /** 发送异常 */
        FAILED(-1, "failed");

        @Getter
        private final Integer code;
        @Getter
        private final String name;

        EventState(Integer code, String name) {
            this.code = code;
            this.name = name;
        }

        public static EventState fromCode(int code) {
            return BaseEnum.fromCode(EventState.class, code);
        }

        @Converter(autoApply = true)
        public static class EventStateConverter extends BaseEnumConverter<EventState> {
            public EventStateConverter() {
                super(EventState.class);
            }
        }
    }

    
    /**
     * 准备重试
     */
    public boolean prepareForRetry() {
        // 超过重试次数
        if (this.retryCount >= this.maxRetries) {
            return false;
        }

        if (this.state != EventState.FAILED && this.state != EventState.INIT) {
            return false;
        }

        this.retryCount++;
        // 计算下次重试时间（指数退避）
        long delayMinutes = (long) Math.pow(2, this.retryCount);
        this.nextRetryAt = Instant.now().plusSeconds(delayMinutes * 60);
        return true;
    }
}