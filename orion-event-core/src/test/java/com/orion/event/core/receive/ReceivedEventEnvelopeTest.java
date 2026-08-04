package com.orion.event.core.receive;

import com.orion.api.event.DomainEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

class ReceivedEventEnvelopeTest {

    private static final Instant RAISED_AT = Instant.parse("2026-08-01T00:00:00Z");

    @Test
    void createsCanonicalEnvelopeWithWireAndAdapterMetadata() {
        TestEvent event = new TestEvent("evt-1", RAISED_AT);
        BrokerPosition brokerPosition = BrokerPosition.kafka("orders", 0, 7L);

        ReceivedEventEnvelope<TestEvent> envelope = ReceivedEventEnvelope.canonical(
                "evt-1",
                RAISED_AT,
                "order.created",
                2,
                "orders",
                "order-1",
                "consumer-origin",
                event,
                brokerPosition);

        assertThat(envelope.getEventId()).isEqualTo("evt-1");
        assertThat(envelope.getTimestamp()).isEqualTo(RAISED_AT);
        assertThat(envelope.getPayload()).isSameAs(event);
        assertThat(envelope.eventType()).isEqualTo("order.created");
        assertThat(envelope.schemaVersion()).isEqualTo(2);
        assertThat(envelope.topic()).isEqualTo("orders");
        assertThat(envelope.partitionKey()).isEqualTo("order-1");
        assertThat(envelope.getArId()).isEqualTo("order-1");
        assertThat(envelope.originConsumerId()).isEqualTo("consumer-origin");
        assertThat(envelope.brokerPosition()).isEqualTo(brokerPosition);
    }

    @Test
    void rejectsBlankCanonicalMetadata() {
        TestEvent event = new TestEvent("evt-1", RAISED_AT);
        BrokerPosition position = BrokerPosition.kafka("orders", 0, 7L);

        assertThatIllegalArgumentException().isThrownBy(() -> ReceivedEventEnvelope.canonical(
                " ", RAISED_AT, "order.created", 1, "orders", "order-1", null, event, position));
        assertThatIllegalArgumentException().isThrownBy(() -> ReceivedEventEnvelope.canonical(
                "evt-1", RAISED_AT, " ", 1, "orders", "order-1", null, event, position));
        assertThatIllegalArgumentException().isThrownBy(() -> ReceivedEventEnvelope.canonical(
                "evt-1", RAISED_AT, "order.created", 1, " ", "order-1", null, event, position));
        assertThatIllegalArgumentException().isThrownBy(() -> ReceivedEventEnvelope.canonical(
                "evt-1", RAISED_AT, "order.created", 1, "orders", " ", null, event, position));
    }

    @Test
    void rejectsNonPositiveSchemaVersion() {
        TestEvent event = new TestEvent("evt-1", RAISED_AT);

        assertThatIllegalArgumentException().isThrownBy(() -> ReceivedEventEnvelope.canonical(
                "evt-1",
                RAISED_AT,
                "order.created",
                0,
                "orders",
                "order-1",
                null,
                event,
                BrokerPosition.kafka("orders", 0, 7L)));
    }

    @Test
    void rejectsNullTimestampPayloadAndCanonicalPosition() {
        TestEvent event = new TestEvent("evt-1", RAISED_AT);
        BrokerPosition position = BrokerPosition.kafka("orders", 0, 7L);

        assertThatNullPointerException().isThrownBy(() -> ReceivedEventEnvelope.canonical(
                "evt-1", null, "order.created", 1, "orders", "order-1", null, event, position));
        assertThatNullPointerException().isThrownBy(() -> ReceivedEventEnvelope.canonical(
                "evt-1", RAISED_AT, "order.created", 1, "orders", "order-1", null, null, position));
        assertThatNullPointerException().isThrownBy(() -> ReceivedEventEnvelope.canonical(
                "evt-1", RAISED_AT, "order.created", 1, "orders", "order-1", null, event, null));
    }

    @Test
    void rejectsCanonicalEventIdMismatch() {
        TestEvent event = new TestEvent("payload-id", RAISED_AT);

        assertThatIllegalArgumentException().isThrownBy(() -> ReceivedEventEnvelope.canonical(
                "envelope-id",
                RAISED_AT,
                "order.created",
                1,
                "orders",
                "order-1",
                null,
                event,
                BrokerPosition.kafka("orders", 0, 7L)));
    }

    @Test
    void preservesLegacyIdMismatchAndAllowsMissingPosition() {
        TestEvent event = new TestEvent("payload-id", RAISED_AT);

        ReceivedEventEnvelope<TestEvent> envelope = ReceivedEventEnvelope.legacy(
                "envelope-id",
                RAISED_AT,
                "order.created",
                1,
                "orders",
                "payload-id",
                null,
                event,
                null);

        assertThat(envelope.eventId()).isEqualTo("envelope-id");
        assertThat(envelope.payload()).isSameAs(event);
        assertThat(envelope.brokerPosition()).isNull();
    }

    @Test
    void domainEventsWithoutAggregateMetadataReturnNullDefaults() {
        TestEvent event = new TestEvent("evt-1", RAISED_AT);

        assertThat(event.getArId()).isNull();
        assertThat(event.getVersion()).isNull();
    }

    private record TestEvent(String id, Instant raisedAt) implements DomainEvent {
        @Override
        public String getId() {
            return id;
        }

        @Override
        public Instant getRaisedAt() {
            return raisedAt;
        }
    }
}
