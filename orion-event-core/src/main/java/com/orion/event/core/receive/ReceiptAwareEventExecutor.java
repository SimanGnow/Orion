package com.orion.event.core.receive;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;

/**
 * Executes one event dispatch guarded by a consumer receipt.
 */
@FunctionalInterface
public interface ReceiptAwareEventExecutor {

    void execute(
            DomainEventEnvelope<? extends DomainEvent> envelope,
            String consumerId,
            Runnable dispatch);
}
