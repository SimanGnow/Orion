package com.orion.infrastructure.event.bus;

import com.orion.core.event.EventProcessingMode;
import com.orion.core.event.EventProcessingStrategy;
import com.orion.core.event.bus.DomainEventBus;
import com.orion.core.event.data.DomainEventData;
import com.orion.infrastructure.event.domain.EventHandlerInvoker;
import lombok.extern.slf4j.Slf4j;

import java.util.EnumMap;
import java.util.List;
import java.util.Objects;

@Slf4j
public class InMemoryEventBus implements DomainEventBus {
    private final EventHandlerInvoker eventHandlerInvoker;
    private final EnumMap<EventProcessingMode, EventProcessingStrategy> strategies;

    public InMemoryEventBus(EventHandlerInvoker eventHandlerInvoker,
                            EnumMap<EventProcessingMode, EventProcessingStrategy> strategyMap) {
        this.eventHandlerInvoker = Objects.requireNonNull(eventHandlerInvoker, "eventHandlerInvoker");
        Objects.requireNonNull(strategyMap, "strategyMap");
        for (EventProcessingMode mode : EventProcessingMode.values()) {
            if (strategyMap.get(mode) == null) {
                throw new IllegalStateException(
                        "InMemoryEventBus missing EventProcessingStrategy for mode: " + mode);
            }
        }
        this.strategies = new EnumMap<>(strategyMap);
    }

    @Override
    public void publish(EventProcessingMode mode, DomainEventData<?> events) {
        if (events == null) {
            return;
        }
        EventProcessingMode resolved = mode == null ? EventProcessingMode.AUTO : mode;
        EventProcessingStrategy strategy = strategies.get(resolved);
        strategy.handle(List.of(events), list -> {
            for (var event : list) {
                eventHandlerInvoker.handle((DomainEventData<?>) event);
            }
        });
    }
}
