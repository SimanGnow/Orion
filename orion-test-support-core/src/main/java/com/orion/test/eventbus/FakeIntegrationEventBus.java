package com.orion.test.eventbus;

import com.orion.core.event.bus.IntegrationEventBus;
import com.orion.core.event.data.IntegrationEventData;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 测试用 {@link IntegrationEventBus}：记录所有 publish 调用，不做真实发布。
 */
public final class FakeIntegrationEventBus implements IntegrationEventBus {

    private final List<IntegrationEventData<?>> published = new CopyOnWriteArrayList<>();

    @Override
    public CompletableFuture<String> publish(IntegrationEventData<?> event) {
        published.add(event);
        return CompletableFuture.completedFuture(event.getEventId());
    }

    public List<IntegrationEventData<?>> published() {
        return List.copyOf(published);
    }

    public int size() {
        return published.size();
    }

    public void reset() {
        published.clear();
    }
}
