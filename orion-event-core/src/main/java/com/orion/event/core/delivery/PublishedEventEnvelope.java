package com.orion.event.core.delivery;

import com.orion.api.event.DomainEvent;
import com.orion.event.transport.TransportTargetMismatchException;

import java.time.Instant;
import java.util.Objects;

/**
 * Redis/Kafka 中性发送路径共享的 wire envelope。
 */
public record PublishedEventEnvelope<T extends DomainEvent>(
        String eventId,
        Instant timestamp,
        String eventType,
        int schemaVersion,
        String topic,
        String partitionKey,
        String originConsumerId,
        T payload) {

    public static PublishedEventEnvelope<? extends DomainEvent> from(
            OutboxDelivery delivery,
            String transportType) {
        if (delivery == null) {
            throw new IllegalArgumentException("delivery must not be null");
        }
        if (delivery.channel() != Channel.DISTRIBUTED) {
            throw new IllegalArgumentException("wire delivery channel must be DISTRIBUTED");
        }
        if (delivery.eventData() == null) {
            throw new IllegalArgumentException("delivery.eventData must not be null");
        }
        if (delivery.eventData().getPayload() == null) {
            throw new IllegalArgumentException("delivery.eventData.payload must not be null");
        }
        String eventId = requireNonBlank(delivery.eventData().getEventId(), "eventId");
        if (!Objects.equals(eventId, delivery.eventData().getPayload().getId())) {
            throw new IllegalArgumentException(
                    "eventData.eventId must equal payload.getId: " + eventId
                            + " != " + delivery.eventData().getPayload().getId());
        }
        if (delivery.eventData().getTimestamp() == null) {
            throw new IllegalArgumentException("eventData.timestamp must not be null");
        }
        String target = requireNonBlank(delivery.transportTarget(), "transportTarget");
        String adapter = requireNonBlank(transportType, "transportType");
        if (!Objects.equals(target, adapter)) {
            throw new TransportTargetMismatchException(
                    "Outbox transport target mismatch: snapshot=" + target + ", adapter=" + adapter);
        }
        String topic = requireNonBlank(delivery.topic(), "topic");
        String partitionKey = requireNonBlank(delivery.partitionKey(), "partitionKey");
        String eventType = requireNonBlank(delivery.eventType(), "eventType");
        if (delivery.schemaVersion() <= 0) {
            throw new IllegalArgumentException("schemaVersion must be positive");
        }
        return new PublishedEventEnvelope<>(
                eventId,
                delivery.eventData().getTimestamp(),
                eventType,
                delivery.schemaVersion(),
                topic,
                partitionKey,
                delivery.originConsumerId(),
                delivery.eventData().getPayload());
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value;
    }
}
