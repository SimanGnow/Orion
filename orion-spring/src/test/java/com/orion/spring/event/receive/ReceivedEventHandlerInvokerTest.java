package com.orion.spring.event.receive;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.event.core.domain.DomainEventHandler;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.domain.EventHandlerInvoker;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.ReceiptAwareEventExecutor;
import com.orion.event.core.receive.ReceivedEventConsumer;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.event.core.receive.ReceivedEventHandler;
import com.orion.event.core.receive.ReceivedEventRepository;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.Order;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReceivedEventHandlerInvokerTest {

    private static final String INVOKER_FQN =
            "com.orion.spring.event.receive.ReceivedEventHandlerInvoker";

    @Test
    void exposesNeutralReceiptAwareConsumerContract() {
        assertThatCode(() -> {
            Class<?> invoker = Class.forName(INVOKER_FQN);

            assertThat(ReceivedEventConsumer.class.isAssignableFrom(invoker)).isTrue();
            assertThat(invoker.getConstructor(
                    ReceivedEventRepository.class,
                    EventHandlerRegistry.class,
                    String.class)).isNotNull();
            assertThat(invoker.getConstructor(
                    ReceiptAwareEventExecutor.class,
                    EventHandlerRegistry.class,
                    String.class)).isNotNull();
            assertThat(invoker.getMethod("consume", ReceivedEventEnvelope.class)).isNotNull();
            assertThat(invoker.getMethod("registerHandler", DomainEventHandler.class)).isNotNull();
            assertThat(invoker.getMethod("registerHandler", ReceivedEventHandler.class)).isNotNull();
            assertThat(invoker.getMethod(
                    "registerHandler", Class.class, ReceivedEventHandler.class)).isNotNull();
            assertThat(invoker.getMethod("getConsumerId").getReturnType()).isEqualTo(String.class);
        }).doesNotThrowAnyException();
    }

    @Test
    void consumesInReceiptPayloadAndEnvelopeOrderUsingSharedRegistry() {
        List<String> trace = new ArrayList<>();
        TrackingRepository repository = new TrackingRepository(trace);
        EventHandlerRegistry registry = new EventHandlerRegistry();
        EventHandlerInvoker localRegistrationSide = new EventHandlerInvoker(registry);
        localRegistrationSide.registerHandler(new TracingPayloadHandler(trace));
        ReceivedEventHandlerInvoker invoker = new ReceivedEventHandlerInvoker(repository, registry, "consumer-A");
        invoker.registerHandler(new TracingEnvelopeHandler(trace));

        invoker.consume(envelope("evt-1"));

        assertThat(trace).containsExactly("exists", "save", "payload", "envelope");
        assertThat(repository.savedConsumerId).isEqualTo("consumer-A");
    }

    @Test
    void delegatesTheCompletePayloadAndEnvelopeDispatchToSharedReceiptExecutor() {
        List<String> trace = new ArrayList<>();
        TrackingReceiptExecutor executor = new TrackingReceiptExecutor(trace);
        EventHandlerRegistry registry = new EventHandlerRegistry();
        registry.registerHandler(new TracingPayloadHandler(trace));
        ReceivedEventHandlerInvoker invoker =
                new ReceivedEventHandlerInvoker(executor, registry, "consumer-A");
        invoker.registerHandler(new TracingEnvelopeHandler(trace));
        ReceivedEventEnvelope<SampleEvent> envelope = envelope("evt-shared");

        invoker.consume(envelope);

        assertThat(trace).containsExactly("execute", "payload", "envelope");
        assertThat(executor.envelope).isSameAs(envelope);
        assertThat(executor.consumerId).isEqualTo("consumer-A");
    }

    @Test
    void existingReceiptSkipsSaveAndHandlers() {
        List<String> trace = new ArrayList<>();
        TrackingRepository repository = new TrackingRepository(trace);
        repository.alreadyExists = true;
        EventHandlerRegistry registry = new EventHandlerRegistry();
        registry.registerHandler(new TracingPayloadHandler(trace));
        ReceivedEventHandlerInvoker invoker = new ReceivedEventHandlerInvoker(repository, registry, "consumer-A");
        invoker.registerHandler(new TracingEnvelopeHandler(trace));

        invoker.consume(envelope("evt-1"));

        assertThat(trace).containsExactly("exists");
    }

    @Test
    void recordsReceiptWhenNoHandlerIsRegistered() {
        List<String> trace = new ArrayList<>();
        ReceivedEventHandlerInvoker invoker = new ReceivedEventHandlerInvoker(
                new TrackingRepository(trace),
                new EventHandlerRegistry(),
                "consumer-A");

        invoker.consume(envelope("evt-1"));

        assertThat(trace).containsExactly("exists", "save");
    }

    @Test
    void propagatesReceiptAndHandlerFailures() {
        TrackingRepository failingRepository = new TrackingRepository(new ArrayList<>());
        failingRepository.saveFailure = new IllegalStateException("unique loser");
        ReceivedEventHandlerInvoker receiptFailureInvoker = new ReceivedEventHandlerInvoker(
                failingRepository,
                new EventHandlerRegistry(),
                "consumer-A");

        assertThatThrownBy(() -> receiptFailureInvoker.consume(envelope("evt-1")))
                .isSameAs(failingRepository.saveFailure);

        EventHandlerRegistry failingRegistry = new EventHandlerRegistry();
        failingRegistry.registerHandler(new FailingPayloadHandler());
        ReceivedEventHandlerInvoker handlerFailureInvoker = new ReceivedEventHandlerInvoker(
                new TrackingRepository(new ArrayList<>()),
                failingRegistry,
                "consumer-A");

        assertThatThrownBy(() -> handlerFailureInvoker.consume(envelope("evt-2")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("handler failed");
    }

    @Test
    void normalizesOnlyMissingConsumerIds() {
        TrackingRepository repository = new TrackingRepository(new ArrayList<>());

        assertThat(new ReceivedEventHandlerInvoker(repository, new EventHandlerRegistry(), null).getConsumerId())
                .isEqualTo("__default__");
        assertThat(new ReceivedEventHandlerInvoker(repository, new EventHandlerRegistry(), " ").getConsumerId())
                .isEqualTo("__default__");
        assertThat(new ReceivedEventHandlerInvoker(repository, new EventHandlerRegistry(), " consumer-A ")
                .getConsumerId()).isEqualTo(" consumer-A ");
    }

    @Test
    void ordersBrokerEnvelopeHandlers() {
        List<String> trace = new ArrayList<>();
        ReceivedEventHandlerInvoker invoker = new ReceivedEventHandlerInvoker(
                new TrackingRepository(trace),
                new EventHandlerRegistry(),
                "consumer-A");
        invoker.registerHandler(new LateEnvelopeHandler(trace));
        invoker.registerHandler(new EarlyEnvelopeHandler(trace));

        invoker.consume(envelope("evt-1"));

        assertThat(trace).containsExactly("exists", "save", "early", "late");
    }

    @Test
    void rejectsDirectBrokerOnlyHandlersForLocalFirstPayloads() {
        ReceivedEventHandlerInvoker inferredTypeInvoker = new ReceivedEventHandlerInvoker(
                new TrackingRepository(new ArrayList<>()),
                new EventHandlerRegistry(),
                "consumer-A");
        assertThatThrownBy(() -> inferredTypeInvoker.registerHandler(new LocalFirstEnvelopeHandler()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("LOCAL_FIRST")
                .hasMessageContaining("broker-only");

        ReceivedEventHandlerInvoker explicitTypeInvoker = new ReceivedEventHandlerInvoker(
                new TrackingRepository(new ArrayList<>()),
                new EventHandlerRegistry(),
                "consumer-A");
        assertThatThrownBy(() -> explicitTypeInvoker.registerHandler(
                LocalFirstSampleEvent.class,
                new LocalFirstEnvelopeHandler()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("LOCAL_FIRST")
                .hasMessageContaining("broker-only");
    }

    private static ReceivedEventEnvelope<SampleEvent> envelope(String eventId) {
        SampleEvent event = new SampleEvent(eventId);
        return ReceivedEventEnvelope.canonical(
                eventId,
                event.getRaisedAt(),
                "sample.created",
                1,
                "samples",
                "sample-1",
                null,
                event,
                BrokerPosition.kafka("samples", 0, 7L));
    }

    private static final class TrackingRepository implements ReceivedEventRepository {
        private final List<String> trace;
        private boolean alreadyExists;
        private RuntimeException saveFailure;
        private String savedConsumerId;

        private TrackingRepository(List<String> trace) {
            this.trace = trace;
        }

        @Override
        public void save(DomainEventEnvelope<? extends DomainEvent> eventData, String consumerId) {
            trace.add("save");
            savedConsumerId = consumerId;
            if (saveFailure != null) {
                throw saveFailure;
            }
        }

        @Override
        public boolean exists(String consumerId, String eventId) {
            trace.add("exists");
            return alreadyExists;
        }
    }

    private static final class TrackingReceiptExecutor implements ReceiptAwareEventExecutor {
        private final List<String> trace;
        private DomainEventEnvelope<? extends DomainEvent> envelope;
        private String consumerId;

        private TrackingReceiptExecutor(List<String> trace) {
            this.trace = trace;
        }

        @Override
        public void execute(
                DomainEventEnvelope<? extends DomainEvent> envelope,
                String consumerId,
                Runnable dispatch) {
            trace.add("execute");
            this.envelope = envelope;
            this.consumerId = consumerId;
            dispatch.run();
        }
    }

    private static final class TracingPayloadHandler implements DomainEventHandler<SampleEvent> {
        private final List<String> trace;

        private TracingPayloadHandler(List<String> trace) {
            this.trace = trace;
        }

        @Override
        public void handle(SampleEvent domainEvent) {
            trace.add("payload");
        }
    }

    private static final class FailingPayloadHandler implements DomainEventHandler<SampleEvent> {
        @Override
        public void handle(SampleEvent domainEvent) {
            throw new IllegalArgumentException("handler failed");
        }
    }

    private static final class TracingEnvelopeHandler implements ReceivedEventHandler<SampleEvent> {
        private final List<String> trace;

        private TracingEnvelopeHandler(List<String> trace) {
            this.trace = trace;
        }

        @Override
        public void handle(ReceivedEventEnvelope<SampleEvent> envelope) {
            trace.add("envelope");
        }
    }

    @Order(2)
    private static final class LateEnvelopeHandler extends OrderedEnvelopeHandler {
        private LateEnvelopeHandler(List<String> trace) {
            super(trace, "late");
        }
    }

    @Order(1)
    private static final class EarlyEnvelopeHandler extends OrderedEnvelopeHandler {
        private EarlyEnvelopeHandler(List<String> trace) {
            super(trace, "early");
        }
    }

    private abstract static class OrderedEnvelopeHandler implements ReceivedEventHandler<SampleEvent> {
        private final List<String> trace;
        private final String marker;

        private OrderedEnvelopeHandler(List<String> trace, String marker) {
            this.trace = trace;
            this.marker = marker;
        }

        @Override
        public void handle(ReceivedEventEnvelope<SampleEvent> envelope) {
            trace.add(marker);
        }
    }

    private record SampleEvent(String id) implements DomainEvent {
        @Override
        public String getId() {
            return id;
        }

        @Override
        public Instant getRaisedAt() {
            return Instant.parse("2026-08-01T00:00:00Z");
        }
    }

    @Published(delivery = Delivery.LOCAL_FIRST, topic = "sample.local-first")
    private record LocalFirstSampleEvent(String id) implements DomainEvent {
        @Override
        public String getId() {
            return id;
        }

        @Override
        public Instant getRaisedAt() {
            return Instant.parse("2026-08-01T00:00:00Z");
        }
    }

    private static final class LocalFirstEnvelopeHandler
            implements ReceivedEventHandler<LocalFirstSampleEvent> {
        @Override
        public void handle(ReceivedEventEnvelope<LocalFirstSampleEvent> envelope) {
        }
    }
}
