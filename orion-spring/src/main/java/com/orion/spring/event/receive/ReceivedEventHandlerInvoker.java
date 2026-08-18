package com.orion.spring.event.receive;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;
import com.orion.event.core.domain.DomainEventHandler;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.handler.HandlerPayloadTypeResolver;
import com.orion.event.core.receive.ReceiptAwareEventExecutor;
import com.orion.event.core.receive.ReceivedEventConsumer;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.event.core.receive.ReceivedEventHandler;
import com.orion.event.core.receive.ReceivedEventRepository;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.OrderUtils;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 感知 receipt 的中性 broker 消费者。
 */
public class ReceivedEventHandlerInvoker implements ReceivedEventConsumer {
    private final ReceiptAwareEventExecutor receiptExecutor;
    private final EventHandlerRegistry registry;
    private final String consumerId;
    private final Map<Class<?>, List<ReceivedEventHandler<?>>> envelopeHandlers =
            new ConcurrentHashMap<>();

    /**
     * Compatibility constructor. Spring-managed instances retain receipt/handler atomicity
     * through the transactional {@link #consume(ReceivedEventEnvelope)} entry point.
     */
    public ReceivedEventHandlerInvoker(
            ReceivedEventRepository repository,
            EventHandlerRegistry registry,
            String consumerId) {
        this(new TransactionalReceiptAwareEventExecutor(repository), registry, consumerId);
    }

    public ReceivedEventHandlerInvoker(
            ReceiptAwareEventExecutor receiptExecutor,
            EventHandlerRegistry registry,
            String consumerId) {
        this.receiptExecutor = Objects.requireNonNull(
                receiptExecutor, "receiptExecutor must not be null");
        this.registry = Objects.requireNonNull(registry, "registry must not be null");
        this.consumerId = consumerId == null || consumerId.isBlank() ? "__default__" : consumerId;
    }

    public String getConsumerId() {
        return consumerId;
    }

    /** 返回只用于拓扑一致性比较的不透明注册面身份。 */
    public Object handlerRegistryIdentity() {
        return registry;
    }

    /** 返回只用于拓扑一致性比较的不透明 receipt executor 身份。 */
    public Object receiptExecutorIdentity() {
        return receiptExecutor;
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
        Published published = eventType.getAnnotation(Published.class);
        if (published != null && published.delivery() == Delivery.LOCAL_FIRST) {
            throw new IllegalStateException(
                    "LOCAL_FIRST payload cannot register a broker-only ReceivedEventHandler: "
                            + eventType.getName());
        }
        envelopeHandlers.computeIfAbsent(eventType, ignored -> new CopyOnWriteArrayList<>())
                .add(handler);
    }

    @Override
    @Transactional(
            propagation = Propagation.REQUIRES_NEW,
            rollbackFor = Exception.class)
    public void consume(ReceivedEventEnvelope<? extends DomainEvent> envelope) {
        receiptExecutor.execute(envelope, consumerId, () -> {
            DomainEvent event = envelope.getPayload();
            registry.dispatch(event);
            dispatchEnvelopeHandlers(envelope, event.getClass());
        });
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
