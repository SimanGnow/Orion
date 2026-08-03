package com.orion.event.core.delivery;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventData;
import com.orion.api.event.data.EventData;

import java.time.Instant;

/**
 * 从持久化投递快照重建的不可变 {@link DomainEventData}。
 *
 * <p>从 {@link OutboxDelivery} 创建时，{@code arId} 有意复用已持久化的分区键：派发过程不能读取可变的
 * payload 元数据来重建路由上下文。</p>
 */
public record DomainEventDataSnapshot<T extends DomainEvent>(
        String eventId,
        T payload,
        String arId,
        Instant timestamp) implements DomainEventData<T> {

    @Override
    public String getEventId() {
        return eventId;
    }

    @Override
    public T getPayload() {
        return payload;
    }

    @Override
    public String getArId() {
        return arId;
    }

    @Override
    public Instant getTimestamp() {
        return timestamp;
    }

    public DomainEventDataSnapshot {
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("eventId must not be null or blank");
        }
        if (payload == null) {
            throw new IllegalArgumentException("payload must not be null");
        }
        if (!eventId.equals(payload.getId())) {
            throw new IllegalArgumentException("eventId must equal payload.getId()");
        }
        if (timestamp == null) {
            throw new IllegalArgumentException("timestamp must not be null");
        }
    }

    /** 为显式的 {@link DurableEventPublisher#publish(Object, EventData)} 入口创建事件封装。 */
    public static <T extends DomainEvent> DomainEventDataSnapshot<T> from(T event) {
        if (event == null) {
            throw new IllegalArgumentException("event must not be null");
        }
        return new DomainEventDataSnapshot<>(event.getId(), event, event.getArId(), event.getRaisedAt());
    }

    /** 根据投递行中保存的不可变值创建本地派发数据。 */
    public static DomainEventDataSnapshot<? extends DomainEvent> from(OutboxDelivery delivery) {
        if (delivery == null) {
            throw new IllegalArgumentException("delivery must not be null");
        }
        EventData<? extends DomainEvent> eventData = delivery.eventData();
        if (eventData == null) {
            throw new IllegalArgumentException("delivery.eventData must not be null");
        }
        return new DomainEventDataSnapshot<>(
                eventData.getEventId(),
                eventData.getPayload(),
                delivery.partitionKey(),
                eventData.getTimestamp());
    }
}
