package com.orion.it.u2capability.local;

import com.orion.api.annotation.Published;
import com.orion.api.event.DomainEvent;
import com.orion.api.event.Delivery;

import java.time.Instant;

@Published(delivery = Delivery.LOCAL)
public final class U2LocalOnlyEvent implements DomainEvent {

    @Override
    public String getId() {
        return "u2-local-only";
    }

    @Override
    public Instant getRaisedAt() {
        return Instant.EPOCH;
    }
}
