package com.orion.event.core.delivery;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventData;
import com.orion.api.event.data.EventData;

import java.time.Instant;

/**
 * Immutable {@link DomainEventData} reconstructed from a durable delivery snapshot.
 *
 * <p>When created from an {@link OutboxDelivery}, {@code arId} intentionally reuses the persisted partition key:
 * dispatch must not read mutable payload metadata to reconstruct routing context.</p>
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

    /** Creates an envelope for the explicit {@code EventBus.publish(event)} entrance. */
    public static <T extends DomainEvent> DomainEventDataSnapshot<T> from(T event) {
        if (event == null) {
            throw new IllegalArgumentException("event must not be null");
        }
        return new DomainEventDataSnapshot<>(event.getId(), event, event.getArId(), event.getRaisedAt());
    }

    /** Creates local-dispatch data from the immutable values stored in a delivery row. */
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
