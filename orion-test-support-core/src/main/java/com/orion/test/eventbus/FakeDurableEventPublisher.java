package com.orion.test.eventbus;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.event.core.delivery.DurableEventPublisher;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** DurableEventPublisher 的测试替身，按调用批次记录事件数据。 */
public final class FakeDurableEventPublisher implements DurableEventPublisher {

    private final List<List<DomainEventEnvelope<? extends DomainEvent>>> publishedBatches = new CopyOnWriteArrayList<>();

    @Override
    public void publishAll(Object source, List<? extends DomainEventEnvelope<? extends DomainEvent>> events) {
        publishedBatches.add(List.copyOf(new ArrayList<>(events)));
    }

    public List<List<DomainEventEnvelope<? extends DomainEvent>>> publishedBatches() {
        return List.copyOf(publishedBatches);
    }

    public List<DomainEventEnvelope<? extends DomainEvent>> publishedEvents() {
        return publishedBatches.stream()
                .flatMap(List::stream)
                .toList();
    }

    public int size() {
        return publishedEvents().size();
    }

    public void reset() {
        publishedBatches.clear();
    }
}
