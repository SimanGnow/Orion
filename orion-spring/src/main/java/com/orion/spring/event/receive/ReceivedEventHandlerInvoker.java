package com.orion.spring.event.receive;

import com.orion.api.event.DomainEvent;
import com.orion.event.core.domain.DomainEventHandler;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.handler.HandlerPayloadTypeResolver;
import com.orion.event.core.receive.ReceivedEventConsumer;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.event.core.receive.ReceivedEventHandler;
import com.orion.event.core.receive.ReceivedEventRepository;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.OrderUtils;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Receipt-aware neutral broker consumer.
 */
public class ReceivedEventHandlerInvoker implements ReceivedEventConsumer {
    private final ReceivedEventRepository repository;
    private final EventHandlerRegistry registry;
    private final String consumerId;
    private final Map<Class<?>, List<ReceivedEventHandler<?>>> envelopeHandlers =
            new ConcurrentHashMap<>();

    public ReceivedEventHandlerInvoker(
            ReceivedEventRepository repository,
            EventHandlerRegistry registry,
            String consumerId) {
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.registry = Objects.requireNonNull(registry, "registry must not be null");
        this.consumerId = consumerId == null || consumerId.isBlank() ? "__default__" : consumerId;
    }

    public String getConsumerId() {
        return consumerId;
    }

    public void registerHandler(DomainEventHandler<?> handler) {
        registry.registerHandler(handler);
    }

    public void registerHandler(ReceivedEventHandler<?> handler) {
        Objects.requireNonNull(handler, "handler must not be null");
        registerResolvedHandler(HandlerPayloadTypeResolver.resolve(handler, ReceivedEventHandler.class), handler);
    }

    public <E extends DomainEvent> void registerHandler(
            Class<E> eventType,
            ReceivedEventHandler<E> handler) {
        Objects.requireNonNull(eventType, "eventType must not be null");
        Objects.requireNonNull(handler, "handler must not be null");
        registerResolvedHandler(eventType, handler);
    }

    public Set<Class<?>> getEnvelopeHandlerEventTypes() {
        return Set.copyOf(envelopeHandlers.keySet());
    }

    private void registerResolvedHandler(
            Class<? extends DomainEvent> eventType,
            ReceivedEventHandler<?> handler) {
        envelopeHandlers.computeIfAbsent(eventType, ignored -> new CopyOnWriteArrayList<>())
                .add(handler);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void consume(ReceivedEventEnvelope<? extends DomainEvent> envelope) {
        Objects.requireNonNull(envelope, "envelope must not be null");
        DomainEvent event = Objects.requireNonNull(envelope.getPayload(), "payload must not be null");
        if (repository.exists(consumerId, event.getId())) {
            return;
        }

        repository.save(envelope, consumerId);
        registry.dispatch(event);
        dispatchEnvelopeHandlers(envelope, event.getClass());
    }

    @SuppressWarnings("unchecked")
    private void dispatchEnvelopeHandlers(
            ReceivedEventEnvelope<? extends DomainEvent> envelope,
            Class<?> eventType) {
        List<ReceivedEventHandler<?>> handlers = envelopeHandlers.get(eventType);
        if (handlers == null || handlers.isEmpty()) {
            return;
        }
        handlers.stream()
                .sorted(Comparator.comparingInt(handler -> handler instanceof Ordered ordered
                        ? ordered.getOrder()
                        : OrderUtils.getOrder(handler.getClass(), Ordered.LOWEST_PRECEDENCE)))
                .forEach(handler -> ((ReceivedEventHandler<DomainEvent>) handler)
                        .handle((ReceivedEventEnvelope<DomainEvent>) envelope));
    }
}
