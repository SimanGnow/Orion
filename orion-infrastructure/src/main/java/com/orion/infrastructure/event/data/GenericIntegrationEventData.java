package com.orion.infrastructure.event.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.orion.core.event.IntegrationEvent;
import com.orion.core.event.data.IntegrationEventData;
import lombok.Getter;

import java.time.Instant;

@Getter
@JsonIgnoreProperties(ignoreUnknown = true)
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

    @JsonCreator
    public GenericIntegrationEventData(
            @JsonProperty("eventId") String eventId,
            @JsonProperty("payload") T payload,
            @JsonProperty("type") Class<T> type,
            @JsonProperty("timestamp") Instant timestamp,
            @JsonProperty("topic") String topic) {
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
