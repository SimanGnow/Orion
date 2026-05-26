package com.orion.test.eventbus;

import com.orion.core.event.EventProcessingMode;
import com.orion.core.event.bus.DomainEventBus;
import com.orion.core.event.data.DomainEventData;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 测试用 {@link DomainEventBus}：记录所有 publish 调用，不做真实分发。
 */
public final class FakeDomainEventBus implements DomainEventBus {

    public record Recorded(EventProcessingMode mode, DomainEventData<?> data) {
    }

    private final List<Recorded> published = new CopyOnWriteArrayList<>();

    @Override
    public void publish(EventProcessingMode mode, DomainEventData<?> events) {
        published.add(new Recorded(mode, events));
    }

    public List<Recorded> published() {
        return List.copyOf(published);
    }

    public int size() {
        return published.size();
    }

    public void reset() {
        published.clear();
    }
}
