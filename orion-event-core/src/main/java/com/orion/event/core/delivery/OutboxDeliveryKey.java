package com.orion.event.core.delivery;

import java.util.Objects;

/**
 * Immutable identity of one persisted Outbox delivery row.
 *
 * <p>The key intentionally includes {@link Channel}: U2 permits a LOCAL and a DISTRIBUTED delivery for the same
 * event, and every single-row state transition must address exactly one of them.</p>
 */
public record OutboxDeliveryKey(String eventId, Channel channel) {

    public OutboxDeliveryKey {
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("eventId must not be null or blank");
        }
        if (channel == null) {
            throw new IllegalArgumentException("channel must not be null");
        }
    }

    public static OutboxDeliveryKey from(OutboxDelivery delivery) {
        Objects.requireNonNull(delivery, "delivery must not be null");
        return new OutboxDeliveryKey(delivery.eventData().getEventId(), delivery.channel());
    }
}
