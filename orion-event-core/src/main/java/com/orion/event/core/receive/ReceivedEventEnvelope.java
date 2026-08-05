package com.orion.event.core.receive;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;

import java.time.Instant;
import java.util.Objects;

/**
 * 中性 broker 接收封装。
 */
public record ReceivedEventEnvelope<T extends DomainEvent>(
        String eventId,
        Instant timestamp,
        String eventType,
        int schemaVersion,
        String topic,
        String partitionKey,
        String originConsumerId,
        T payload,
        BrokerPosition brokerPosition) implements DomainEventEnvelope<T> {

    public ReceivedEventEnvelope {
        requireText(eventId, "eventId");
        requireText(eventType, "eventType");
        requireText(topic, "topic");
        requireText(partitionKey, "partitionKey");
        Objects.requireNonNull(timestamp, "timestamp must not be null");
        Objects.requireNonNull(payload, "payload must not be null");
        if (schemaVersion <= 0) {
            throw new IllegalArgumentException("schemaVersion must be positive");
        }
    }

    public static <T extends DomainEvent> ReceivedEventEnvelope<T> canonical(
            String eventId,
            Instant timestamp,
            String eventType,
            int schemaVersion,
            String topic,
            String partitionKey,
            String originConsumerId,
            T payload,
            BrokerPosition brokerPosition) {
        Objects.requireNonNull(brokerPosition, "brokerPosition must not be null");
        Objects.requireNonNull(payload, "payload must not be null");
        if (!Objects.equals(eventId, payload.getId())) {
            throw new IllegalArgumentException("eventId must match payload id");
        }
        return new ReceivedEventEnvelope<>(
                eventId,
                timestamp,
                eventType,
                schemaVersion,
                topic,
                partitionKey,
                originConsumerId,
                payload,
                brokerPosition);
    }

    public static <T extends DomainEvent> ReceivedEventEnvelope<T> legacy(
            String eventId,
            Instant timestamp,
            String eventType,
            int schemaVersion,
            String topic,
            String partitionKey,
            String originConsumerId,
            T payload,
            BrokerPosition brokerPosition) {
        return new ReceivedEventEnvelope<>(
                eventId,
                timestamp,
                eventType,
                schemaVersion,
                topic,
                partitionKey,
                originConsumerId,
                payload,
                brokerPosition);
    }

    @Override
    public String getEventId() {
        return eventId;
    }

    @Override
    public T getPayload() {
        return payload;
    }

    @Override
    public Instant getTimestamp() {
        return timestamp;
    }

    @Override
    public String getArId() {
        return partitionKey;
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
