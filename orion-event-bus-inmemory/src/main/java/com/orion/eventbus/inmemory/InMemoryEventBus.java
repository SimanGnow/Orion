package com.orion.eventbus.inmemory;

import com.orion.api.event.EventProcessingMode;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.api.filter.Exchange;
import com.orion.api.filter.ExchangeType;
import com.orion.api.filter.Filter;
import com.orion.api.filter.FilterChain;
import com.orion.api.filter.FilterType;
import com.orion.event.core.EventProcessingStrategy;
import com.orion.event.core.domain.EventDispatcherFilter;
import com.orion.event.core.domain.EventExchange;
import com.orion.event.core.domain.EventHandlerInvoker;
import com.orion.event.core.domain.EventDispatcher;
import lombok.extern.slf4j.Slf4j;

import java.util.EnumMap;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

@Slf4j
public class InMemoryEventBus implements EventDispatcher {
    private final EnumMap<EventProcessingMode, EventProcessingStrategy> strategies;
    private final List<Filter<EventExchange>> filters;
    private final Object handlerRegistryIdentity;

    public InMemoryEventBus(EventHandlerInvoker eventHandlerInvoker,
                            EnumMap<EventProcessingMode, EventProcessingStrategy> strategyMap) {
        this(eventHandlerInvoker, strategyMap, List.of());
    }

    public InMemoryEventBus(EventHandlerInvoker eventHandlerInvoker,
                            EnumMap<EventProcessingMode, EventProcessingStrategy> strategyMap,
                            List<Filter<? extends Exchange<?>>> filters) {
        Objects.requireNonNull(eventHandlerInvoker, "eventHandlerInvoker");
        Objects.requireNonNull(strategyMap, "strategyMap");
        for (EventProcessingMode mode : EventProcessingMode.values()) {
            if (strategyMap.get(mode) == null) {
                throw new IllegalStateException(
                        "InMemoryEventBus missing EventProcessingStrategy for mode: " + mode);
            }
        }
        this.strategies = new EnumMap<>(strategyMap);
        this.filters = buildFilters(eventHandlerInvoker, filters);
        this.handlerRegistryIdentity = eventHandlerInvoker.handlerRegistryIdentity();
    }

    @Override
    public void dispatch(EventProcessingMode mode, DomainEventEnvelope<?> events) {
        if (events == null) {
            return;
        }
        EventProcessingMode resolved = mode == null ? EventProcessingMode.AUTO : mode;
        EventProcessingStrategy strategy = strategies.get(resolved);
        strategy.handle(List.of(events), list -> {
            for (var event : list) {
                dispatchToFilters(resolved, (DomainEventEnvelope<?>) event);
            }
        });
    }

    /** 本地 dispatcher 的兼容名称；它不再代表双总线契约。 */
    public void publish(EventProcessingMode mode, DomainEventEnvelope<?> events) {
        dispatch(mode, events);
    }

    /** 返回只用于拓扑一致性比较的不透明注册面身份。 */
    @Override
    public Object handlerRegistryIdentity() {
        return handlerRegistryIdentity;
    }

    private void dispatchToFilters(EventProcessingMode mode, DomainEventEnvelope<?> event) {
        try {
            new EventFilterChain(filters, 0).next(new EventExchange(mode, event));
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new RuntimeException("Domain event filter chain failed", ex);
        }
    }

    private static List<Filter<EventExchange>> buildFilters(EventHandlerInvoker eventHandlerInvoker,
                                                            List<Filter<? extends Exchange<?>>> filters) {
        Stream<Filter<? extends Exchange<?>>> customFilters = filters == null
                ? Stream.empty()
                : filters.stream().filter(InMemoryEventBus::supportsEvent);
        return Stream.concat(customFilters, Stream.of(new EventDispatcherFilter(eventHandlerInvoker)))
                .sorted((left, right) -> Integer.compare(resolveOrder(left), resolveOrder(right)))
                .map(InMemoryEventBus::castEventFilter)
                .toList();
    }

    private static boolean supportsEvent(Filter<? extends Exchange<?>> filter) {
        FilterType annotation = filter.getClass().getAnnotation(FilterType.class);
        if (annotation == null) {
            return true;
        }
        return Stream.of(annotation.value()).anyMatch(ExchangeType.EVENT::equals);
    }

    private static int resolveOrder(Filter<? extends Exchange<?>> filter) {
        int order = filter.order();
        if (order != 0) {
            return order;
        }
        return getSpringOrder(filter.getClass(), 0);
    }

    private static int getSpringOrder(Class<?> type, int defaultOrder) {
        try {
            Class<?> orderUtilsClass = Class.forName("org.springframework.core.annotation.OrderUtils");
            var method = orderUtilsClass.getMethod("getOrder", Class.class, int.class);
            return (int) method.invoke(null, type, defaultOrder);
        } catch (ReflectiveOperationException ignored) {
            return defaultOrder;
        }
    }

    @SuppressWarnings("unchecked")
    private static Filter<EventExchange> castEventFilter(Filter<? extends Exchange<?>> filter) {
        return (Filter<EventExchange>) filter;
    }

    private record EventFilterChain(List<Filter<EventExchange>> filters, int index)
            implements FilterChain<EventExchange> {

        @Override
        public void next(EventExchange exchange) throws Exception {
            if (index >= filters.size()) {
                return;
            }
            filters.get(index).filter(exchange, new EventFilterChain(filters, index + 1));
        }
    }
}
