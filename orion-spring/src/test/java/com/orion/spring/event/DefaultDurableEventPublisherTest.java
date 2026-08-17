package com.orion.spring.event;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.core.event.domain.TransactionCommittedEventPublisher;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.DefaultDeliveryPlanner;
import com.orion.event.core.delivery.DeliveryPlanner;
import com.orion.event.core.delivery.DomainEventDataSnapshot;
import com.orion.event.core.delivery.LocalFirstDeliveryCapability;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.event.core.registry.RegisteredEvent;
import com.orion.outbox.core.port.OutboxDeliveryWriter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class DefaultDurableEventPublisherTest {

    private static final LocalFirstDeliveryCapability ENABLED =
            LocalFirstDeliveryCapability.enabled("orders-consumer");

    @BeforeEach
    void beginTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void clearTransaction() {
        TransactionSynchronizationManager.clear();
    }

    @Test
    void publisherAcceptsTheCanonicalLocalFirstCapabilityExplicitly() {
        assertThat(Arrays.stream(DefaultDurableEventPublisher.class.getConstructors())
                .map(java.lang.reflect.Constructor::getParameterTypes))
                .anySatisfy(parameters -> assertThat(parameters).containsExactly(
                        DeliveryPlanner.class,
                        OutboxDeliveryWriter.class,
                        TransactionCommittedEventPublisher.class,
                        boolean.class,
                        LocalFirstDeliveryCapability.class));
    }

    @Test
    void enabledCapabilityPublishesTheExactLocalFirstPair() {
        CapturingWriter writer = new CapturingWriter();
        CapturingCommittedPublisher committed = new CapturingCommittedPublisher();
        DefaultDurableEventPublisher publisher = publisher(
                new DefaultDeliveryPlanner("redis", ENABLED), writer, committed, ENABLED);
        LocalFirstEvent event = new LocalFirstEvent("event-local-first");

        assertThatCode(() -> publisher.publish(event, DomainEventDataSnapshot.from(event)))
                .doesNotThrowAnyException();

        assertThat(writer.invocations).isOne();
        assertThat(writer.deliveries).extracting(OutboxDelivery::channel)
                .containsExactly(Channel.LOCAL, Channel.DISTRIBUTED);
        assertThat(writer.deliveries).extracting(OutboxDelivery::originConsumerId)
                .containsExactly("orders-consumer", "orders-consumer");
        assertThat(committed.keys).extracting(OutboxDeliveryKey::channel)
                .containsExactly(Channel.LOCAL, Channel.DISTRIBUTED);
    }

    @Test
    void disabledCapabilityFailsBeforePlannerAndWriter() {
        AtomicInteger plannerInvocations = new AtomicInteger();
        DeliveryPlanner planner = event -> {
            plannerInvocations.incrementAndGet();
            throw new AssertionError("disabled capability must fail before planning");
        };
        CapturingWriter writer = new CapturingWriter();
        LocalFirstDeliveryCapability disabled = LocalFirstDeliveryCapability.disabled(
                "receipt executor is unavailable");
        DefaultDurableEventPublisher publisher = publisher(
                planner, writer, new CapturingCommittedPublisher(), disabled);
        LocalFirstEvent event = new LocalFirstEvent("event-disabled");

        assertThatIllegalStateException()
                .isThrownBy(() -> publisher.publish(event, DomainEventDataSnapshot.from(event)))
                .withMessageContaining("LOCAL_FIRST")
                .withMessageContaining("receipt executor is unavailable");

        assertThat(plannerInvocations).hasValue(0);
        assertThat(writer.invocations).isZero();
    }

    @Test
    void rejectsMalformedLocalFirstPlannerResultsBeforeWriter() {
        LocalFirstEvent event = new LocalFirstEvent("event-malformed");
        DomainEventEnvelope<LocalFirstEvent> envelope = DomainEventDataSnapshot.from(event);

        assertPlannerResultRejected(
                envelope,
                List.of(delivery(envelope, Channel.LOCAL, "orders-consumer")),
                "exactly LOCAL and DISTRIBUTED");
        assertPlannerResultRejected(
                envelope,
                List.of(
                        delivery(envelope, Channel.LOCAL, "orders-consumer"),
                        delivery(envelope, Channel.DISTRIBUTED, "wrong-consumer")),
                "originConsumerId");
        assertPlannerResultRejected(
                envelope,
                List.of(
                        delivery(envelope, Channel.LOCAL, "orders-consumer"),
                        delivery(envelope, Channel.DISTRIBUTED, "orders-consumer"),
                        delivery(envelope, Channel.LOCAL, "orders-consumer")),
                "exactly LOCAL and DISTRIBUTED");

    }

    @Test
    void rejectsPlannerResultWithSubstitutedPayloadTypeBeforeWriter() {
        LocalFirstEvent event = new LocalFirstEvent("event-payload-substitution");
        DomainEventEnvelope<LocalFirstEvent> envelope = DomainEventDataSnapshot.from(event);
        DomainEventEnvelope<AlternateLocalFirstEvent> substituted =
                DomainEventDataSnapshot.from(new AlternateLocalFirstEvent(event.id()));

        assertPlannerResultRejected(
                envelope,
                List.of(
                        delivery(substituted, Channel.LOCAL, "orders-consumer"),
                        delivery(substituted, Channel.DISTRIBUTED, "orders-consumer")),
                "preserve the input event envelope");
    }

    @Test
    void rejectsPlannerResultWithSubstitutedTimestampBeforeWriter() {
        LocalFirstEvent event = new LocalFirstEvent("event-timestamp-substitution");
        DomainEventEnvelope<LocalFirstEvent> envelope = DomainEventDataSnapshot.from(event);
        DomainEventEnvelope<LocalFirstEvent> substituted = new DomainEventDataSnapshot<>(
                envelope.getEventId(),
                envelope.getPayload(),
                envelope.getArId(),
                envelope.getTimestamp().plusSeconds(1));

        assertPlannerResultRejected(
                envelope,
                List.of(
                        delivery(substituted, Channel.LOCAL, "orders-consumer"),
                        delivery(substituted, Channel.DISTRIBUTED, "orders-consumer")),
                "preserve the input event envelope");
    }

    @Test
    void rejectsPlannerResultWithSubstitutedAggregateIdentityBeforeWriter() {
        LocalFirstEvent event = new LocalFirstEvent("event-aggregate-substitution");
        DomainEventEnvelope<LocalFirstEvent> envelope = DomainEventDataSnapshot.from(event);
        DomainEventEnvelope<LocalFirstEvent> substituted = new DomainEventDataSnapshot<>(
                envelope.getEventId(),
                envelope.getPayload(),
                "different-aggregate",
                envelope.getTimestamp());

        assertPlannerResultRejected(
                envelope,
                List.of(
                        delivery(substituted, Channel.LOCAL, "orders-consumer"),
                        delivery(substituted, Channel.DISTRIBUTED, "orders-consumer")),
                "preserve the input event envelope");
    }

    @Test
    void ordinaryEventsRejectOriginAndDualChannelPlannerResultsBeforeWriter() {
        LocalEvent event = new LocalEvent("event-local");
        DomainEventEnvelope<LocalEvent> envelope = DomainEventDataSnapshot.from(event);

        assertPlannerResultRejected(
                envelope,
                List.of(delivery(envelope, Channel.LOCAL, "orders-consumer")),
                "must not carry originConsumerId");
        assertPlannerResultRejected(
                envelope,
                List.of(
                        delivery(envelope, Channel.LOCAL, null),
                        delivery(envelope, Channel.DISTRIBUTED, null)),
                "declared LOCAL");
    }

    private static void assertPlannerResultRejected(
            DomainEventEnvelope<? extends DomainEvent> envelope,
            List<OutboxDelivery> planned,
            String messageFragment) {
        CapturingWriter writer = new CapturingWriter();
        DefaultDurableEventPublisher publisher = publisher(
                ignored -> planned, writer, new CapturingCommittedPublisher(), ENABLED);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> publisher.publish(envelope.getPayload(), envelope))
                .withMessageContaining(messageFragment);
        assertThat(writer.invocations).isZero();
    }

    private static DefaultDurableEventPublisher publisher(
            DeliveryPlanner planner,
            CapturingWriter writer,
            CapturingCommittedPublisher committed,
            LocalFirstDeliveryCapability capability) {
        return new DefaultDurableEventPublisher(
                planner, writer, committed, true, capability);
    }

    private static OutboxDelivery delivery(
            DomainEventEnvelope<? extends DomainEvent> envelope,
            Channel channel,
            String originConsumerId) {
        return new OutboxDelivery(
                envelope,
                channel,
                channel == Channel.DISTRIBUTED ? "redis" : null,
                channel == Channel.DISTRIBUTED ? "orders" : null,
                envelope.getEventId(),
                "orders.test",
                1,
                originConsumerId);
    }

    private static final class CapturingWriter implements OutboxDeliveryWriter {
        private int invocations;
        private List<OutboxDelivery> deliveries = List.of();

        @Override
        public void appendAll(List<OutboxDelivery> deliveries) {
            invocations++;
            this.deliveries = List.copyOf(deliveries);
        }
    }

    private static final class CapturingCommittedPublisher
            implements TransactionCommittedEventPublisher {
        private List<OutboxDeliveryKey> keys = new ArrayList<>();

        @Override
        public void publishDeliveries(Object source, List<OutboxDeliveryKey> keys) {
            this.keys = List.copyOf(keys);
        }
    }

    @Published(delivery = Delivery.LOCAL_FIRST, topic = "orders")
    @RegisteredEvent(type = "orders.local-first", version = 1)
    private record LocalFirstEvent(String id) implements DomainEvent {
        @Override
        public String getId() {
            return id;
        }

        @Override
        public Instant getRaisedAt() {
            return Instant.parse("2026-08-17T00:00:00Z");
        }
    }

    @Published(delivery = Delivery.LOCAL_FIRST, topic = "orders")
    @RegisteredEvent(type = "orders.alternate-local-first", version = 1)
    private record AlternateLocalFirstEvent(String id) implements DomainEvent {
        @Override
        public String getId() {
            return id;
        }

        @Override
        public Instant getRaisedAt() {
            return Instant.parse("2026-08-17T00:00:00Z");
        }
    }

    @Published
    private record LocalEvent(String id) implements DomainEvent {
        @Override
        public String getId() {
            return id;
        }

        @Override
        public Instant getRaisedAt() {
            return Instant.parse("2026-08-17T00:00:00Z");
        }
    }
}
