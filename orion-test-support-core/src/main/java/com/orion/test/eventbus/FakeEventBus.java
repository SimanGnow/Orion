package com.orion.test.eventbus;

import com.orion.api.event.DomainEvent;
import com.orion.event.bus.EventBus;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Test double for the unified durable event publishing entrance. */
public final class FakeEventBus implements EventBus {

    private final List<DomainEvent> published = new CopyOnWriteArrayList<>();

    @Override
    public void publish(DomainEvent event) {
        published.add(event);
    }

    public List<DomainEvent> published() {
        return List.copyOf(published);
    }

    public int size() {
        return published.size();
    }

    public void reset() {
        published.clear();
    }
}
