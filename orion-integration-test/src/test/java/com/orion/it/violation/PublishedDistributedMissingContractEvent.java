package com.orion.it.violation;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;

import java.time.Instant;

/** Test-only invalid canonical event used to verify startup contract validation. */
@Published(delivery = Delivery.DISTRIBUTED)
public final class PublishedDistributedMissingContractEvent implements DomainEvent {
    @Override
    public String getId() {
        return "invalid-contract-event";
    }

    @Override
    public Instant getRaisedAt() {
        return Instant.EPOCH;
    }
}
