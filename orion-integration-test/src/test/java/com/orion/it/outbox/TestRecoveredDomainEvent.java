package com.orion.it.outbox;

import com.orion.api.event.DomainEvent;

import java.time.Instant;

/** Test-only canonical event used by the startup recovery fixture. */
public final class TestRecoveredDomainEvent implements DomainEvent {

    @Override
    public String getId() {
        return "iEvent-startup";
    }

    @Override
    public Instant getRaisedAt() {
        return Instant.parse("2024-01-01T00:00:30Z");
    }
}
