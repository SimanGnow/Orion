package com.orion.event.core.receive;

import com.orion.api.event.DomainEvent;

/**
 * Broker-envelope-aware handler port.
 */
@FunctionalInterface
public interface ReceivedEventHandler<E extends DomainEvent> {

    void handle(ReceivedEventEnvelope<E> envelope);
}
