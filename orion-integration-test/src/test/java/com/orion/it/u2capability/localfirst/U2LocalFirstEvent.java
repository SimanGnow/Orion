package com.orion.it.u2capability.localfirst;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;
import com.orion.event.core.registry.RegisteredEvent;

import java.time.Instant;

@Published(delivery = Delivery.LOCAL_FIRST, topic = "u2.local-first")
@RegisteredEvent(type = "u2.local-first", version = 1)
public final class U2LocalFirstEvent implements DomainEvent {

    @Override
    public String getId() {
        return "u2-local-first";
    }

    @Override
    public Instant getRaisedAt() {
        return Instant.EPOCH;
    }
}
