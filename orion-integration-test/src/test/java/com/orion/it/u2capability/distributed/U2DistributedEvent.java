package com.orion.it.u2capability.distributed;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;
import com.orion.event.core.registry.RegisteredEvent;

import java.time.Instant;

@Published(delivery = Delivery.DISTRIBUTED, topic = "u2.distributed")
@RegisteredEvent(type = "u2.distributed", version = 1)
public final class U2DistributedEvent implements DomainEvent {

    @Override
    public String getId() {
        return "u2-distributed";
    }

    @Override
    public Instant getRaisedAt() {
        return Instant.EPOCH;
    }
}
