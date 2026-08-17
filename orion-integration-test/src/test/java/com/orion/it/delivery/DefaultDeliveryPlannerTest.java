package com.orion.it.delivery;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.DefaultDeliveryPlanner;
import com.orion.event.core.delivery.LocalFirstDeliveryCapability;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.registry.RegisteredEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class DefaultDeliveryPlannerTest {

    private static final Instant RAISED_AT = Instant.parse("2026-07-31T12:00:00Z");

    @Test
    void plannerAcceptsTheLocalFirstCapabilityExplicitly() {
        assertThat(Arrays.stream(DefaultDeliveryPlanner.class.getConstructors())
                .map(java.lang.reflect.Constructor::getParameterTypes))
                .anySatisfy(parameters -> assertThat(parameters)
                        .containsExactly(String.class, LocalFirstDeliveryCapability.class));
    }

    @Test
    void noAnnotationAndExplicitLocalProduceOneLocalSnapshot() {
        assertLocalPlan(new PlainEvent("event-plain", "aggregate-1"));
        assertLocalPlan(new ExplicitLocalEvent("event-local", "aggregate-2"));
    }

    @Test
    void distributedProducesOneCompleteDistributedSnapshot() {
        DistributedEvent payload = new DistributedEvent("event-distributed", "aggregate-3");
        TestEventEnvelope eventData = new TestEventEnvelope(payload.getId(), payload, payload.getRaisedAt());

        List<OutboxDelivery> deliveries = new DefaultDeliveryPlanner("kafka").plan(eventData);

        assertThat(deliveries).singleElement().satisfies(delivery -> {
            assertThat(delivery.eventData()).isSameAs(eventData);
            assertThat(delivery.channel()).isEqualTo(Channel.DISTRIBUTED);
            assertThat(delivery.transportTarget()).isEqualTo("kafka");
            assertThat(delivery.topic()).isEqualTo("orders.snapshot");
            assertThat(delivery.partitionKey()).isEqualTo("aggregate-3");
            assertThat(delivery.eventType()).isEqualTo("orders.snapshot.published");
            assertThat(delivery.schemaVersion()).isEqualTo(3);
            assertThat(delivery.originConsumerId()).isNull();
        });
    }

    @Test
    void localFirstProducesOrderedLocalAndDistributedSnapshots() {
        LocalFirstEvent payload = new LocalFirstEvent("event-local-first", "aggregate-4");
        TestEventEnvelope eventData = new TestEventEnvelope(payload.getId(), payload, payload.getRaisedAt());

        List<OutboxDelivery> deliveries = new DefaultDeliveryPlanner(
                "redis",
                LocalFirstDeliveryCapability.enabled("orders-consumer"))
                .plan(eventData);

        assertThat(deliveries).extracting(OutboxDelivery::channel)
                .containsExactly(Channel.LOCAL, Channel.DISTRIBUTED);
        assertThat(deliveries.getFirst().transportTarget()).isNull();
        assertThat(deliveries.getFirst().topic()).isNull();
        assertThat(deliveries.get(1).transportTarget()).isEqualTo("redis");
        assertThat(deliveries.get(1).topic()).isEqualTo("orders.local-first");
        assertThat(deliveries).allSatisfy(delivery -> {
            assertThat(delivery.eventData()).isSameAs(eventData);
            assertThat(delivery.partitionKey()).isEqualTo("aggregate-4");
            assertThat(delivery.eventType()).isEqualTo("orders.local-first.published");
            assertThat(delivery.schemaVersion()).isEqualTo(2);
            assertThat(delivery.originConsumerId()).isEqualTo("orders-consumer");
        });
    }

    @Test
    void localFirstFailsClosedWhenCapabilityIsDisabled() {
        LocalFirstEvent payload = new LocalFirstEvent("event-disabled", "aggregate-disabled");
        TestEventEnvelope eventData = new TestEventEnvelope(
                payload.getId(), payload, payload.getRaisedAt());

        assertThatIllegalStateException()
                .isThrownBy(() -> new DefaultDeliveryPlanner("redis").plan(eventData))
                .withMessageContaining("LOCAL_FIRST")
                .withMessageContaining("not provided");
    }

    @Test
    void nullEventDataFailsBeforeMetadataResolution() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new DefaultDeliveryPlanner(null).plan(null))
                .withMessageContaining("eventData");
    }

    @Test
    void nullPayloadFailsBeforeMetadataResolution() {
        TestEventEnvelope eventData = new TestEventEnvelope("event-null-payload", null, RAISED_AT);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new DefaultDeliveryPlanner(null).plan(eventData))
                .withMessageContaining("payload");
    }

    @Test
    void nullTimestampFailsBeforePlanning() {
        PlainEvent payload = new PlainEvent("event-null-time", "aggregate-time");
        TestEventEnvelope eventData = new TestEventEnvelope(payload.getId(), payload, null);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new DefaultDeliveryPlanner(null).plan(eventData))
                .withMessageContaining("timestamp");
    }

    @Test
    void blankEventIdFailsBeforePlanning() {
        PlainEvent payload = new PlainEvent(" ", "aggregate-blank-event");
        TestEventEnvelope eventData = new TestEventEnvelope(" ", payload, RAISED_AT);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new DefaultDeliveryPlanner(null).plan(eventData))
                .withMessageContaining("eventId");
    }

    @Test
    void envelopeAndPayloadEventIdsMustMatch() {
        PlainEvent payload = new PlainEvent("payload-id", "aggregate-id");
        TestEventEnvelope eventData = new TestEventEnvelope("envelope-id", payload, RAISED_AT);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new DefaultDeliveryPlanner(null).plan(eventData))
                .withMessageContaining("payload.getId");
    }

    @Test
    void distributedRequiresNonBlankTransportTarget() {
        DistributedEvent payload = new DistributedEvent("event-no-target", "aggregate-target");
        TestEventEnvelope eventData = new TestEventEnvelope(payload.getId(), payload, RAISED_AT);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new DefaultDeliveryPlanner(null).plan(eventData))
                .withMessageContaining("transportTarget");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new DefaultDeliveryPlanner("   ").plan(eventData))
                .withMessageContaining("transportTarget");
    }

    @Test
    void distributedRequiresNonBlankPublishedTopic() {
        assertInvalidDistributedContract(
                new MissingTopicEvent("event-missing-topic", "aggregate-topic"), "topic");
        assertInvalidDistributedContract(
                new BlankTopicEvent("event-blank-topic", "aggregate-topic"), "topic");
    }

    @Test
    void distributedRequiresRegisteredEvent() {
        assertInvalidDistributedContract(
                new MissingRegistrationEvent("event-no-registration", "aggregate-registration"),
                "@RegisteredEvent");
    }

    @Test
    void registeredEventTypeMustBeNonBlank() {
        assertInvalidDistributedContract(
                new BlankRegisteredTypeEvent("event-blank-type", "aggregate-type"),
                "type");
    }

    @Test
    void registeredEventVersionMustBePositive() {
        assertInvalidDistributedContract(
                new InvalidRegisteredVersionEvent("event-invalid-version", "aggregate-version"),
                "version");
    }

    private static void assertInvalidDistributedContract(BaseEvent payload, String messagePart) {
        TestEventEnvelope eventData = new TestEventEnvelope(payload.getId(), payload, RAISED_AT);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new DefaultDeliveryPlanner("kafka").plan(eventData))
                .withMessageContaining(messagePart);
    }

    private static void assertLocalPlan(BaseEvent payload) {
        TestEventEnvelope eventData = new TestEventEnvelope(payload.getId(), payload, payload.getRaisedAt());

        List<OutboxDelivery> deliveries = new DefaultDeliveryPlanner(null).plan(eventData);

        assertThat(deliveries).hasSize(1);
        OutboxDelivery delivery = deliveries.getFirst();
        assertThat(delivery.eventData()).isSameAs(eventData);
        assertThat(delivery.channel()).isEqualTo(Channel.LOCAL);
        assertThat(delivery.transportTarget()).isNull();
        assertThat(delivery.topic()).isNull();
        assertThat(delivery.partitionKey()).isEqualTo(payload.getArId());
        assertThat(delivery.eventType()).isEqualTo(payload.getClass().getName());
        assertThat(delivery.schemaVersion()).isEqualTo(1);
        assertThat(delivery.originConsumerId()).isNull();
    }

    private abstract static class BaseEvent implements DomainEvent {
        private final String id;
        private final String arId;

        private BaseEvent(String id, String arId) {
            this.id = id;
            this.arId = arId;
        }

        @Override
        public String getId() {
            return id;
        }

        @Override
        public Instant getRaisedAt() {
            return RAISED_AT;
        }

        @Override
        public String getArId() {
            return arId;
        }

        @Override
        public Long getVersion() {
            return 1L;
        }
    }

    private static final class PlainEvent extends BaseEvent {
        private PlainEvent(String id, String arId) {
            super(id, arId);
        }
    }

    @Published
    private static final class ExplicitLocalEvent extends BaseEvent {
        private ExplicitLocalEvent(String id, String arId) {
            super(id, arId);
        }
    }

    @Published(delivery = Delivery.DISTRIBUTED, topic = "orders.snapshot")
    @RegisteredEvent(type = "orders.snapshot.published", version = 3)
    private static final class DistributedEvent extends BaseEvent {
        private DistributedEvent(String id, String arId) {
            super(id, arId);
        }
    }

    @Published(delivery = Delivery.LOCAL_FIRST, topic = "orders.local-first")
    @RegisteredEvent(type = "orders.local-first.published", version = 2)
    private static final class LocalFirstEvent extends BaseEvent {
        private LocalFirstEvent(String id, String arId) {
            super(id, arId);
        }
    }

    @Published(delivery = Delivery.DISTRIBUTED)
    @RegisteredEvent(type = "orders.missing-topic", version = 1)
    private static final class MissingTopicEvent extends BaseEvent {
        private MissingTopicEvent(String id, String arId) {
            super(id, arId);
        }
    }

    @Published(delivery = Delivery.DISTRIBUTED, topic = "   ")
    @RegisteredEvent(type = "orders.blank-topic", version = 1)
    private static final class BlankTopicEvent extends BaseEvent {
        private BlankTopicEvent(String id, String arId) {
            super(id, arId);
        }
    }

    @Published(delivery = Delivery.DISTRIBUTED, topic = "orders.missing-registration")
    private static final class MissingRegistrationEvent extends BaseEvent {
        private MissingRegistrationEvent(String id, String arId) {
            super(id, arId);
        }
    }

    @Published(delivery = Delivery.DISTRIBUTED, topic = "orders.blank-type")
    @RegisteredEvent(type = "   ", version = 1)
    private static final class BlankRegisteredTypeEvent extends BaseEvent {
        private BlankRegisteredTypeEvent(String id, String arId) {
            super(id, arId);
        }
    }

    @Published(delivery = Delivery.DISTRIBUTED, topic = "orders.invalid-version")
    @RegisteredEvent(type = "orders.invalid-version", version = 0)
    private static final class InvalidRegisteredVersionEvent extends BaseEvent {
        private InvalidRegisteredVersionEvent(String id, String arId) {
            super(id, arId);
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
}
