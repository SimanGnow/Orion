package com.orion.outbox.jpa.writer;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.core.outbox.OutboxEventEntity;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.DefaultDeliveryPlanner;
import com.orion.event.core.delivery.LocalFirstDeliveryCapability;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.registry.RegisteredEvent;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.kit.GsonKit;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JpaOutboxDeliveryWriterTest {

    private static final Instant RAISED_AT = Instant.parse("2026-07-31T12:00:00Z");

    private RecordingRepository repository;
    private JpaOutboxDeliveryWriter writer;

    @BeforeEach
    void setUp() {
        repository = new RecordingRepository();
        writer = new JpaOutboxDeliveryWriter(repository.proxy());
    }

    @AfterEach
    void clearTransactionState() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    void emptyInputIsANoOpEvenWithoutATransaction() {
        writer.appendAll(null);
        writer.appendAll(List.of());

        assertThat(repository.invocations).isZero();
    }

    @Test
    void nonEmptyInputRequiresAnExistingCallerTransaction() {
        assertThatIllegalStateException()
                .isThrownBy(() -> writer.appendAll(List.of(delivery("event-1", Channel.LOCAL))))
                .withMessageContaining("transaction");

        assertThat(repository.invocations).isZero();
    }

    @Test
    void mapsOneDeliveryToAnExactDomainOutboxSnapshot() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        OutboxDelivery delivery = delivery("event-1", Channel.DISTRIBUTED);

        writer.appendAll(List.of(delivery));

        assertThat(repository.invocations).isOne();
        assertThat(repository.saved).singleElement().isInstanceOfSatisfying(OutboxEvent.class, row -> {
            assertThat(row.getEventId()).isEqualTo("event-1");
            assertThat(row.getEventClass()).isEqualTo(TestEvent.class.getName());
            assertThat(row.getEventData()).isEqualTo(GsonKit.toJson(delivery.eventData().getPayload()));
            assertThat(row.getRaisedAt()).isEqualTo(RAISED_AT);
            assertThat(row.getEventKind()).isEqualTo(OutboxEventEntity.EventType.DOMAIN);
            assertThat(row.getEventTypeName()).isEqualTo("orders.published");
            assertThat(row.getSchemaVersion()).isEqualTo(2);
            assertThat(row.getStreamId()).isEqualTo("aggregate-1");
            assertThat(row.getSequenceNo()).isZero();
            assertThat(row.getChannel()).isEqualTo(Channel.DISTRIBUTED);
            assertThat(row.getTransportTarget()).isEqualTo("kafka");
            assertThat(row.getTopic()).isEqualTo("orders.published");
            assertThat(row.getOriginConsumerId()).isNull();
            assertThat(row.getState()).isEqualTo(OutboxEventEntity.EventState.INIT);
            assertThat(row.getRetryCount()).isZero();
            assertThat(row.getMaxRetries()).isEqualTo(3);
            assertThat(row.getNextRetryAt()).isNull();
            assertThat(row.getErrorMessage()).isNull();
            assertThat(row.getWorkerId()).isNull();
            assertThat(row.getClaimAt()).isNull();
            assertThat(row.getProcessedAt()).isNull();
        });
    }

    @Test
    void propagatesTheRepositoryFailureUnchanged() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        IllegalStateException sentinel = new IllegalStateException("repository sentinel");
        repository.failure = sentinel;

        assertThatThrownBy(() -> writer.appendAll(List.of(delivery("event-1", Channel.LOCAL))))
                .isSameAs(sentinel);
    }

    @Test
    void mapsAWholeDistinctEventBatchWithOneRepositoryCall() {
        TransactionSynchronizationManager.setActualTransactionActive(true);

        writer.appendAll(List.of(
                delivery("event-1", Channel.LOCAL),
                delivery("event-2", Channel.DISTRIBUTED)));

        assertThat(repository.invocations).isOne();
        assertThat(repository.saved)
                .extracting(saved -> ((OutboxEvent) saved).getEventId())
                .containsExactly("event-1", "event-2");
    }

    @Test
    void nullDeliveryFailsBeforeRepositoryIo() {
        TransactionSynchronizationManager.setActualTransactionActive(true);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> writer.appendAll(java.util.Collections.singletonList(null)))
                .withMessageContaining("delivery");

        assertThat(repository.invocations).isZero();
    }

    @Test
    void incompleteDeliveryFailsBeforeRepositoryIo() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        OutboxDelivery incomplete = new OutboxDelivery(
                null, Channel.LOCAL, null, null, " ", " ", 0, null);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> writer.appendAll(List.of(incomplete)))
                .withMessageContaining("eventData");

        assertThat(repository.invocations).isZero();
    }

    @Test
    void siblingChannelsForTheSameEventReachRepository() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        LocalFirstTestEvent event = new LocalFirstTestEvent("event-local-first", "aggregate-1", RAISED_AT);
        List<OutboxDelivery> deliveries = new DefaultDeliveryPlanner(
                "kafka", LocalFirstDeliveryCapability.enabled("orders-consumer"))
                .plan(new TestEventEnvelope(event.getId(), event, event.getRaisedAt()));

        writer.appendAll(deliveries);

        assertThat(repository.invocations).isOne();
        assertThat(repository.saved)
                .extracting(saved -> ((OutboxEvent) saved).getEventId())
                .containsExactly("event-local-first", "event-local-first");
        assertThat(repository.saved)
                .extracting(saved -> ((OutboxEvent) saved).getChannel())
                .containsExactly(Channel.LOCAL, Channel.DISTRIBUTED);
        assertThat(repository.saved)
                .extracting(saved -> ((OutboxEvent) saved).getOriginConsumerId())
                .containsExactly("orders-consumer", "orders-consumer");
    }

    @Test
    void duplicateDeliveryKeyFailsBeforeRepositoryIo() {
        TransactionSynchronizationManager.setActualTransactionActive(true);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> writer.appendAll(List.of(
                        delivery("event-1", Channel.LOCAL),
                        delivery("event-2", Channel.LOCAL),
                        delivery("event-1", Channel.LOCAL))))
                .withMessageContaining("duplicate delivery key")
                .withMessageContaining("event-1");

        assertThat(repository.invocations).isZero();
    }

    private static OutboxDelivery delivery(String eventId, Channel channel) {
        TestEvent event = new TestEvent(eventId, "aggregate-1", RAISED_AT);
        DomainEventEnvelope<DomainEvent> eventData = new TestEventEnvelope(eventId, event, RAISED_AT);
        return new OutboxDelivery(
                eventData,
                channel,
                channel == Channel.DISTRIBUTED ? "kafka" : null,
                channel == Channel.DISTRIBUTED ? "orders.published" : null,
                event.getArId(),
                "orders.published",
                2,
                null);
    }

    private record TestEvent(String id, String arId, Instant raisedAt) implements DomainEvent {
        @Override
        public String getId() {
            return id;
        }

        @Override
        public String getArId() {
            return arId;
        }

        @Override
        public Instant getRaisedAt() {
            return raisedAt;
        }

        @Override
        public Long getVersion() {
            return 1L;
        }
    }

    @Published(delivery = Delivery.LOCAL_FIRST, topic = "orders.published")
    @RegisteredEvent(type = "orders.published", version = 2)
    private record LocalFirstTestEvent(String id, String arId, Instant raisedAt) implements DomainEvent {
        @Override
        public String getId() {
            return id;
        }

        @Override
        public String getArId() {
            return arId;
        }

        @Override
        public Instant getRaisedAt() {
            return raisedAt;
        }

        @Override
        public Long getVersion() {
            return 1L;
        }
    }

    private record TestEventEnvelope(String eventId, DomainEvent payload, Instant timestamp)
            implements DomainEventEnvelope<DomainEvent> {
        @Override
        public String getEventId() {
            return eventId;
        }

        @Override
        public DomainEvent getPayload() {
            return payload;
        }

        @Override
        public Instant getTimestamp() {
            return timestamp;
        }

        @Override
        public String getArId() {
            return payload.getArId();
        }
    }

    private static final class RecordingRepository {
        private int invocations;
        private final List<Object> saved = new ArrayList<>();
        private RuntimeException failure;

        private OutboxEventRepository proxy() {
            return (OutboxEventRepository) Proxy.newProxyInstance(
                    OutboxEventRepository.class.getClassLoader(),
                    new Class<?>[]{OutboxEventRepository.class},
                    (proxy, method, args) -> {
                        if (method.getDeclaringClass() == Object.class) {
                            return switch (method.getName()) {
                                case "toString" -> "RecordingOutboxEventRepository";
                                case "hashCode" -> System.identityHashCode(proxy);
                                case "equals" -> proxy == args[0];
                                default -> null;
                            };
                        }
                        invocations++;
                        if (failure != null) {
                            throw failure;
                        }
                        if ("saveAll".equals(method.getName()) && args != null && args.length == 1) {
                            ((Iterable<?>) args[0]).forEach(saved::add);
                            return List.copyOf(saved);
                        }
                        throw new UnsupportedOperationException("Unexpected repository call: " + method);
                    });
        }
    }
}
