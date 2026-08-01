package com.orion.it.u2e2e;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;
import com.orion.event.core.registry.RegisteredEvent;

import java.time.Instant;

/** Canonical pure-domain contract used by the U2 Redis transactional outbox proof. */
@Published(delivery = Delivery.DISTRIBUTED, topic = "u2.e2e.distributed")
@RegisteredEvent(type = "u2.e2e.distributed", version = 1)
public class U2RedisDistributedEvent implements DomainEvent {

    private String id;
    private String arId;
    private Instant raisedAt;
    private String status;

    public U2RedisDistributedEvent() {
        // Gson needs a no-argument constructor when the receiving service decodes the canonical wire payload.
    }

    public U2RedisDistributedEvent(String id, String arId, Instant raisedAt, String status) {
        this.id = id;
        this.arId = arId;
        this.raisedAt = raisedAt;
        this.status = status;
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public String getArId() {
        return arId;
    }

    @Override
    public Instant getRaisedAt() {
        return raisedAt;
    }

    public String getStatus() {
        return status;
    }
}
