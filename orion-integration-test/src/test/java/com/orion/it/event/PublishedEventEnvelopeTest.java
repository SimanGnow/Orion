package com.orion.it.event;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.PublishedEventEnvelope;
import com.orion.event.transport.TransportTargetMismatchException;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class PublishedEventEnvelopeTest {

    private static final Instant TIMESTAMP = Instant.parse("2026-07-31T12:30:00Z");

    @Test
    void copiesEveryCanonicalWireFieldFromTheSnapshot() {
        WireEvent payload = new WireEvent("event-wire", "aggregate-wire", "approved-value");
        WireEventEnvelope eventData = new WireEventEnvelope(payload.getId(), payload, TIMESTAMP);
        OutboxDelivery delivery = new OutboxDelivery(
                eventData,
                Channel.DISTRIBUTED,
                "kafka",
                "approved.topic",
                "approved-partition",
                "approved.type",
                7,
                "consumer-observation");

        PublishedEventEnvelope<? extends DomainEvent> envelope =
                PublishedEventEnvelope.from(delivery, "kafka");

        assertThat(envelope.eventId()).isEqualTo("event-wire");
        assertThat(envelope.timestamp()).isEqualTo(TIMESTAMP);
        assertThat(envelope.eventType()).isEqualTo("approved.type");
        assertThat(envelope.schemaVersion()).isEqualTo(7);
        assertThat(envelope.topic()).isEqualTo("approved.topic");
        assertThat(envelope.partitionKey()).isEqualTo("approved-partition");
        assertThat(envelope.originConsumerId()).isEqualTo("consumer-observation");
        assertThat(envelope.payload()).isSameAs(payload);
    }

    @Test
    void targetMismatchFailsLoudAndComparisonIsCaseSensitive() {
        OutboxDelivery kafkaDelivery = validDelivery("kafka");
        assertThatExceptionOfType(TransportTargetMismatchException.class)
                .isThrownBy(() -> PublishedEventEnvelope.from(kafkaDelivery, "redis"))
                .withMessageContaining("kafka")
                .withMessageContaining("redis");

        OutboxDelivery mixedCaseDelivery = validDelivery("Kafka");
        assertThatExceptionOfType(TransportTargetMismatchException.class)
                .isThrownBy(() -> PublishedEventEnvelope.from(mixedCaseDelivery, "kafka"))
                .withMessageContaining("Kafka")
                .withMessageContaining("kafka");
    }

    @Test
    void requiresDistributedDeliveryAndEventEnvelope() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> PublishedEventEnvelope.from(null, "kafka"))
                .withMessageContaining("delivery");

        OutboxDelivery valid = validDelivery("kafka");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> PublishedEventEnvelope.from(copy(valid, Channel.LOCAL,
                        valid.eventData(), valid.transportTarget(), valid.topic(), valid.partitionKey(),
                        valid.eventType(), valid.schemaVersion()), "kafka"))
                .withMessageContaining("DISTRIBUTED");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> PublishedEventEnvelope.from(copy(valid, Channel.DISTRIBUTED,
                        null, valid.transportTarget(), valid.topic(), valid.partitionKey(),
                        valid.eventType(), valid.schemaVersion()), "kafka"))
                .withMessageContaining("eventData");
    }

    @Test
    void requiresCompleteAndConsistentEventData() {
        OutboxDelivery valid = validDelivery("kafka");
        WireEvent payload = (WireEvent) valid.eventData().getPayload();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> PublishedEventEnvelope.from(copy(valid, Channel.DISTRIBUTED,
                        new WireEventEnvelope(valid.eventData().getEventId(), null, TIMESTAMP),
                        valid.transportTarget(), valid.topic(), valid.partitionKey(), valid.eventType(),
                        valid.schemaVersion()), "kafka"))
                .withMessageContaining("payload");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> PublishedEventEnvelope.from(copy(valid, Channel.DISTRIBUTED,
                        new WireEventEnvelope(" ", payload, TIMESTAMP), valid.transportTarget(), valid.topic(),
                        valid.partitionKey(), valid.eventType(), valid.schemaVersion()), "kafka"))
                .withMessageContaining("eventId");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> PublishedEventEnvelope.from(copy(valid, Channel.DISTRIBUTED,
                        new WireEventEnvelope("different-id", payload, TIMESTAMP), valid.transportTarget(),
                        valid.topic(), valid.partitionKey(), valid.eventType(), valid.schemaVersion()), "kafka"))
                .withMessageContaining("payload.getId");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> PublishedEventEnvelope.from(copy(valid, Channel.DISTRIBUTED,
                        new WireEventEnvelope(payload.getId(), payload, null), valid.transportTarget(), valid.topic(),
                        valid.partitionKey(), valid.eventType(), valid.schemaVersion()), "kafka"))
                .withMessageContaining("timestamp");
    }

    @Test
    void requiresCompleteTransportSnapshotFields() {
        OutboxDelivery valid = validDelivery("kafka");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> PublishedEventEnvelope.from(copy(valid, Channel.DISTRIBUTED,
                        valid.eventData(), " ", valid.topic(), valid.partitionKey(), valid.eventType(),
                        valid.schemaVersion()), " "))
                .withMessageContaining("transportTarget");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> PublishedEventEnvelope.from(copy(valid, Channel.DISTRIBUTED,
                        valid.eventData(), valid.transportTarget(), " ", valid.partitionKey(), valid.eventType(),
                        valid.schemaVersion()), "kafka"))
                .withMessageContaining("topic");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> PublishedEventEnvelope.from(copy(valid, Channel.DISTRIBUTED,
                        valid.eventData(), valid.transportTarget(), valid.topic(), " ", valid.eventType(),
                        valid.schemaVersion()), "kafka"))
                .withMessageContaining("partitionKey");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> PublishedEventEnvelope.from(copy(valid, Channel.DISTRIBUTED,
                        valid.eventData(), valid.transportTarget(), valid.topic(), valid.partitionKey(), " ",
                        valid.schemaVersion()), "kafka"))
                .withMessageContaining("eventType");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> PublishedEventEnvelope.from(copy(valid, Channel.DISTRIBUTED,
                        valid.eventData(), valid.transportTarget(), valid.topic(), valid.partitionKey(),
                        valid.eventType(), 0), "kafka"))
                .withMessageContaining("schemaVersion");
    }

    private static OutboxDelivery validDelivery(String target) {
        WireEvent payload = new WireEvent("event-wire", "aggregate-wire", "approved-value");
        return new OutboxDelivery(
                new WireEventEnvelope(payload.getId(), payload, TIMESTAMP),
                Channel.DISTRIBUTED,
                target,
                "approved.topic",
                "approved-partition",
                "approved.type",
                7,
                null);
    }

    private static OutboxDelivery copy(
            OutboxDelivery source,
            Channel channel,
            DomainEventEnvelope<? extends DomainEvent> eventData,
            String target,
            String topic,
            String partitionKey,
            String eventType,
            int schemaVersion) {
        return new OutboxDelivery(
                eventData,
                channel,
                target,
                topic,
                partitionKey,
                eventType,
                schemaVersion,
                source.originConsumerId());
    }

    private record WireEvent(String id, String arId, String value) implements DomainEvent {
        @Override
        public String getId() {
            return id;
        }

        @Override
        public Instant getRaisedAt() {
            return TIMESTAMP;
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

    private record WireEventEnvelope(String eventId, WireEvent payload, Instant timestamp)
            implements DomainEventEnvelope<WireEvent> {
        @Override
        public String getEventId() {
            return eventId;
        }

        @Override
        public WireEvent getPayload() {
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
