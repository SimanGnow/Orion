package com.orion.core.event.data;

import com.orion.core.event.integration.IntegrationEvent;
import com.orion.core.event.data.IntegrationEventData;
import lombok.Getter;

import java.time.Instant;

@Getter

public class GenericIntegrationEventData<T extends IntegrationEvent> implements IntegrationEventData<T> {
    private final String eventId;
    private final T payload;
    /**
     * P2-11 followup [P1]：标记 {@code transient} 让 Gson 默认跳过序列化——
     * {@code Class<T>} 字段无 Gson Type adapter，原值会触发
     * {@code UnsupportedOperationException: Attempted to serialize java.lang.Class}
     * 让 {@code RedisEventBus.publish} 静默失败（returned future 未被 publisher listener 检查 → 反而 markSucceed）。
     * type 仅消费侧本地用（{@link #getType()}），不需出现在 wire envelope。
     */
    private final transient Class<T> type;
    private final Instant timestamp;
    private final String topic;

    private GenericIntegrationEventData(T payload, Class<T> type) {
        this.eventId = payload.getId();
        this.payload = payload;
        this.type = type;
        this.timestamp = payload.getRaisedAt();
        this.topic = payload.getTopic();
    }

    public GenericIntegrationEventData(
            String eventId,
            T payload,
            Class<T> type,
            Instant timestamp,
            String topic) {
        this.eventId = eventId;
        this.payload = payload;
        this.type = type;
        this.timestamp = timestamp;
        this.topic = topic;
    }

    @SuppressWarnings("unchecked")
    public static <T extends IntegrationEvent> GenericIntegrationEventData<T> fromEvent(T event) {
        return new GenericIntegrationEventData<>(event, (Class<T>) event.getClass());
    }
}
