package com.orion.test.eventbus;

import com.orion.api.event.DomainEvent;
import com.orion.event.bus.EventBus;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** 统一持久化事件发布入口的测试替身。 */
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
