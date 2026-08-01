package com.orion.event.core.domain;

import com.orion.api.event.DomainEvent;
import com.orion.event.core.handler.HandlerPayloadTypeResolver;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Shared registration surface for business payload handlers.
 */
public final class EventHandlerRegistry {
    private static final int LOWEST_PRECEDENCE = Integer.MAX_VALUE;
    private final Map<Class<?>, List<DomainEventHandler<?>>> handlersByType = new ConcurrentHashMap<>();

    public void registerHandler(DomainEventHandler<?> handler) {
        Objects.requireNonNull(handler, "handler must not be null");
        registerHandler(HandlerPayloadTypeResolver.resolve(handler, DomainEventHandler.class), handler);
    }

    public void registerHandler(
            Class<? extends DomainEvent> eventType,
            DomainEventHandler<?> handler) {
        Objects.requireNonNull(eventType, "eventType must not be null");
        Objects.requireNonNull(handler, "handler must not be null");
        handlersByType.computeIfAbsent(eventType, ignored -> new CopyOnWriteArrayList<>())
                .add(handler);
    }

    public void dispatch(DomainEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        List<DomainEventHandler<?>> handlers = handlersByType.get(event.getClass());
        if (handlers == null || handlers.isEmpty()) {
            return;
        }
        handlers.stream()
                .sorted(Comparator.comparingInt(handler ->
                        OrderResolver.getOrder(handler, LOWEST_PRECEDENCE)))
                .forEach(handler -> invoke(handler, event));
    }

    @SuppressWarnings("unchecked")
    private static void invoke(DomainEventHandler<?> handler, DomainEvent event) {
        ((DomainEventHandler<DomainEvent>) handler).handle(event);
    }
}
