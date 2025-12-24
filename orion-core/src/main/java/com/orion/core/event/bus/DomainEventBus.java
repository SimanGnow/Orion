package com.orion.core.event.bus;

import com.orion.core.event.EventProcessingMode;
import com.orion.core.event.data.DomainEventData;

import java.util.Arrays;
import java.util.Collection;

public interface DomainEventBus {
    default void publish(EventProcessingMode mode, DomainEventData<?>... events) {
        publish(mode, Arrays.asList(events));
    }

    void publish(EventProcessingMode mode, Collection<? extends DomainEventData<?>> events);
}
