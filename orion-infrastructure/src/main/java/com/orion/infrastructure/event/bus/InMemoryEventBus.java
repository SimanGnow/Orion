package com.orion.infrastructure.event.bus;

import com.orion.core.event.EventProcessingMode;
import com.orion.core.event.EventProcessingStrategy;
import com.orion.core.event.bus.DomainEventBus;
import com.orion.core.event.data.DomainEventData;
import com.orion.infrastructure.event.domain.EventHandlerInvoker;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.CollectionUtils;

import java.util.Collection;
import java.util.EnumMap;
import java.util.List;

@Slf4j
public class InMemoryEventBus implements DomainEventBus {
    private final EventHandlerInvoker eventHandlerInvoker;
    private final EnumMap<EventProcessingMode, EventProcessingStrategy> strategies;

    public InMemoryEventBus(EventHandlerInvoker eventHandlerInvoker,
                            EnumMap<EventProcessingMode, EventProcessingStrategy> strategyMap) {
        this.eventHandlerInvoker = eventHandlerInvoker;
        this.strategies = strategyMap;
    }


    @Override
    public void publish(EventProcessingMode mode, Collection<? extends DomainEventData<?>> events) {
        if (CollectionUtils.isEmpty(events)) {
            return;
        }

        EventProcessingStrategy strategy = resolveStrategy(mode);
        strategy.handle(List.copyOf(events), batch ->
                batch.forEach(event -> doProcess((DomainEventData<?>) event)));
    }

    private EventProcessingStrategy resolveStrategy(EventProcessingMode requestedMode) {
        EventProcessingMode mode = requestedMode == null ? EventProcessingMode.AUTO : requestedMode;
        EventProcessingStrategy strategy = strategies.get(mode);
        if (strategy == null) {
            strategy = strategies.values().stream().findFirst()
                    .orElseThrow(() -> new IllegalStateException("未配置任何事件处理策略"));
        }
        return strategy;
    }

    private void doProcess(DomainEventData<?> event) {
        try {
            eventHandlerInvoker.handle(event);
        } catch (Exception e) {
        }
    }
}
