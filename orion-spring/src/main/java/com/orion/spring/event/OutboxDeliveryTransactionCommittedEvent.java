package com.orion.spring.event;

import com.orion.event.core.delivery.OutboxDeliveryKey;
import org.springframework.context.ApplicationEvent;

import java.util.List;
import java.util.Objects;

/**
 * Transaction-bound signal for durable Outbox deliveries.
 *
 * <p>The event deliberately carries keys only. AFTER_COMMIT handling must reload the persisted snapshot so the
 * happy path and compensation share one durable source of truth.</p>
 */
public final class OutboxDeliveryTransactionCommittedEvent extends ApplicationEvent {

    private final List<OutboxDeliveryKey> keys;

    public OutboxDeliveryTransactionCommittedEvent(Object source, List<OutboxDeliveryKey> keys) {
        super(Objects.requireNonNull(source, "source must not be null"));
        this.keys = List.copyOf(Objects.requireNonNull(keys, "keys must not be null"));
    }

    public List<OutboxDeliveryKey> getKeys() {
        return keys;
    }
}
