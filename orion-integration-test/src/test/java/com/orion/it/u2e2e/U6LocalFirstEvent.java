package com.orion.it.u2e2e;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;
import com.orion.event.core.registry.RegisteredEvent;

import java.time.Instant;

@Published(delivery = Delivery.LOCAL_FIRST, topic = "u6.e2e.local-first")
@RegisteredEvent(type = "u6.e2e.local-first", version = 1)
public class U6LocalFirstEvent implements DomainEvent {

    private String id;
    private String arId;
    private Instant raisedAt;
    private String status;

    public U6LocalFirstEvent() {
        // Gson reconstructs the canonical broker payload through this constructor.
    }

    public U6LocalFirstEvent(String id, String arId, Instant raisedAt, String status) {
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
