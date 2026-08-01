package com.orion.event.core.delivery;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.EventData;

import java.util.List;

/**
 * Transaction-bound entrance for creating durable Outbox delivery snapshots.
 */
public interface DurableEventPublisher {

    /** Publishes one event into the caller's active transaction. */
    default void publish(Object source, EventData<? extends DomainEvent> event) {
        publishAll(source, List.of(event));
    }

    /**
     * Plans, validates, and persists the complete event batch in the caller's active transaction.
     */
    void publishAll(Object source, List<? extends EventData<? extends DomainEvent>> events);
}
