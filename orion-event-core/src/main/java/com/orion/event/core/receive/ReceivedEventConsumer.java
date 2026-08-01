package com.orion.event.core.receive;

import com.orion.api.event.DomainEvent;

/**
 * Neutral broker receive consumer port.
 */
@FunctionalInterface
public interface ReceivedEventConsumer {

    void consume(ReceivedEventEnvelope<? extends DomainEvent> envelope);
}
