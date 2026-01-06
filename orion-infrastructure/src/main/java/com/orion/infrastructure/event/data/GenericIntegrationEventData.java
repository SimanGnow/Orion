package com.orion.infrastructure.event.data;

import com.orion.core.event.integration.IntegrationEvent;
import com.orion.core.event.data.IntegrationEventData;
import lombok.Getter;

import java.time.Instant;

@Getter

public class GenericIntegrationEventData<T extends IntegrationEvent> implements IntegrationEventData<T> {
    private final String eventId;
    private final T payload;
    private final Class<T> type;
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
