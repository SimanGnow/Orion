package com.orion.spring.event.integration;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.core.event.integration.IntegrationHandler;
import com.orion.core.kit.ClassKit;
import com.orion.event.core.domain.DomainEventHandler;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.integration.IntegrationEventConsumer;
import com.orion.event.core.integration.IntegrationEventDataHandler;
import com.orion.event.core.integration.PositionedIntegrationEventData;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.event.core.receive.ReceivedEventHandler;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.OrderUtils;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Objects;

/**
 * Temporary U4 adapter from the historical Integration receive surface to the neutral receive invoker.
 */
@Slf4j
public class IntegrationEventHandlerInvoker implements IntegrationEventConsumer {
    private final ReceivedEventHandlerInvoker neutralInvoker;
    private final EventHandlerRegistry registry;

    public IntegrationEventHandlerInvoker(ReceivedEventRepository repository, String consumerId) {
        this(new EventHandlerRegistry(), repository, consumerId);
    }

    private IntegrationEventHandlerInvoker(
            EventHandlerRegistry registry,
            ReceivedEventRepository repository,
            String consumerId) {
        this(new ReceivedEventHandlerInvoker(repository, registry, consumerId), registry);
    }

    public IntegrationEventHandlerInvoker(
            ReceivedEventHandlerInvoker neutralInvoker,
            EventHandlerRegistry registry) {
        this.neutralInvoker = Objects.requireNonNull(neutralInvoker, "neutralInvoker must not be null");
        this.registry = Objects.requireNonNull(registry, "registry must not be null");
    }

    public String getConsumerId() {
        return neutralInvoker.getConsumerId();
    }

    public void registerHandler(IntegrationHandler<?> handler) {
        Objects.requireNonNull(handler, "handler must not be null");
        Class<?> eventType = ClassKit.resolveGenericTypeClass(handler, 0, IntegrationHandler.class);
        if (eventType == null || !DomainEvent.class.isAssignableFrom(eventType)) {
            log.warn("集成事件处理器[{}]事件类型为空", handler.getClass().getSimpleName());
            return;
        }
        registry.registerHandler(
                eventType.asSubclass(DomainEvent.class),
                new LegacyPayloadHandlerAdapter(handler));
    }

    public <E extends IntegrationEvent> void registerEventDataHandler(
            Class<E> eventType,
            IntegrationEventDataHandler<E> handler) {
        neutralInvoker.registerHandler(eventType, new LegacyEnvelopeHandlerAdapter<>(handler));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void consume(IntegrationEventData<?> eventData) {
        if (eventData == null || eventData.getPayload() == null) {
            log.warn("Invalid integration event data: {}", eventData);
            return;
        }
        neutralInvoker.consume(toNeutralEnvelope(eventData));
    }

    private static ReceivedEventEnvelope<? extends DomainEvent> toNeutralEnvelope(
            IntegrationEventData<?> eventData) {
        com.orion.api.event.IntegrationEvent payload = eventData.getPayload();
        String topic = hasText(eventData.getTopic()) ? eventData.getTopic() : payload.getTopic();
        String partitionKey = hasText(payload.getArId()) ? payload.getArId() : payload.getId();
        int schemaVersion = payload.getVersion() != null && payload.getVersion() > 0
                ? Math.toIntExact(payload.getVersion())
                : 1;
        return ReceivedEventEnvelope.legacy(
                eventData.getEventId(),
                eventData.getTimestamp(),
                payload.getClass().getName(),
                schemaVersion,
                topic,
                partitionKey,
                null,
                payload,
                toNeutralPosition(eventData));
    }

    private static BrokerPosition toNeutralPosition(IntegrationEventData<?> eventData) {
        if (!(eventData instanceof PositionedIntegrationEventData<?> positioned)
                || positioned.getBrokerPosition() == null) {
            return null;
        }
        com.orion.event.core.integration.BrokerPosition position = positioned.getBrokerPosition();
        return new BrokerPosition(
                position.getShard(),
                position.getPosition(),
                BrokerPosition.Kind.valueOf(position.getKind().name()));
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static final class LegacyPayloadHandlerAdapter
            implements DomainEventHandler<DomainEvent>, Ordered {
        private final IntegrationHandler delegate;

        private LegacyPayloadHandlerAdapter(IntegrationHandler<?> delegate) {
            this.delegate = delegate;
        }

        @Override
        public void handle(DomainEvent domainEvent) {
            delegate.handle((IntegrationEvent) domainEvent);
        }

        @Override
        public int getOrder() {
            return OrderUtils.getOrder(delegate.getClass(), Ordered.LOWEST_PRECEDENCE);
        }
    }

    private static final class LegacyEnvelopeHandlerAdapter<E extends IntegrationEvent>
            implements ReceivedEventHandler<E>, Ordered {
        private final IntegrationEventDataHandler<E> delegate;

        private LegacyEnvelopeHandlerAdapter(IntegrationEventDataHandler<E> delegate) {
            this.delegate = Objects.requireNonNull(delegate, "handler must not be null");
        }

        @Override
        public void handle(ReceivedEventEnvelope<E> envelope) {
            delegate.handle(toLegacyEnvelope(envelope));
        }

        @Override
        public int getOrder() {
            return OrderUtils.getOrder(delegate.getClass(), Ordered.LOWEST_PRECEDENCE);
        }
    }

    private static <E extends com.orion.api.event.IntegrationEvent> IntegrationEventData<E> toLegacyEnvelope(
            ReceivedEventEnvelope<E> envelope) {
        if (envelope.brokerPosition() == null) {
            return new LegacyEnvelopeView<>(envelope);
        }
        return new PositionedLegacyEnvelopeView<>(envelope);
    }

    private static class LegacyEnvelopeView<E extends com.orion.api.event.IntegrationEvent>
            implements IntegrationEventData<E> {
        protected final ReceivedEventEnvelope<E> envelope;

        private LegacyEnvelopeView(ReceivedEventEnvelope<E> envelope) {
            this.envelope = envelope;
        }

        @Override
        public String getEventId() {
            return envelope.getEventId();
        }

        @Override
        public E getPayload() {
            return envelope.getPayload();
        }

        @Override
        public Instant getTimestamp() {
            return envelope.getTimestamp();
        }

        @Override
        public String getTopic() {
            return envelope.topic();
        }

        @Override
        @SuppressWarnings("unchecked")
        public Class<E> getType() {
            return (Class<E>) envelope.getPayload().getClass();
        }
    }

    private static final class PositionedLegacyEnvelopeView<E extends com.orion.api.event.IntegrationEvent>
            extends LegacyEnvelopeView<E> implements PositionedIntegrationEventData<E> {

        private PositionedLegacyEnvelopeView(ReceivedEventEnvelope<E> envelope) {
            super(envelope);
        }

        @Override
        public com.orion.event.core.integration.BrokerPosition getBrokerPosition() {
            BrokerPosition position = envelope.brokerPosition();
            return new com.orion.event.core.integration.BrokerPosition() {
                @Override
                public String getShard() {
                    return position.shard();
                }

                @Override
                public String getPosition() {
                    return position.position();
                }

                @Override
                public Kind getKind() {
                    return Kind.valueOf(position.kind().name());
                }
            };
        }
    }
}
