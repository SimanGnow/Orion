package com.orion.it.event;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.PublishedEventEnvelope;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class NeutralWireEnvelopeParityTest {

    private static final Instant RAISED_AT = Instant.parse("2026-07-31T12:00:00Z");

    @Test
    void redisAndKafkaEncodeTheSameCanonicalDomainEventEnvelope() {
        PureDomainEvent payload = new PureDomainEvent(
                "event-parity", "aggregate-parity", RAISED_AT, "confirmed");
        OutboxDelivery delivery = new OutboxDelivery(
                new TestEventEnvelope(payload.getId(), payload, payload.getRaisedAt()),
                Channel.DISTRIBUTED,
                "redis",
                "orders.parity",
                payload.getArId(),
                "orders.parity.published",
                4,
                "origin-consumer");
        PublishedEventEnvelope<?> envelope = PublishedEventEnvelope.from(delivery, "redis");

        String redisJson = new com.orion.eventbus.redis.codec.GsonEventJsonCodec().encode(envelope);
        String kafkaJson = new com.orion.eventbus.kafka.codec.GsonEventJsonCodec().encode(envelope);
        JsonObject redisRoot = JsonParser.parseString(redisJson).getAsJsonObject();
        JsonObject kafkaRoot = JsonParser.parseString(kafkaJson).getAsJsonObject();

        assertThat(kafkaRoot).isEqualTo(redisRoot);
        assertThat(redisRoot.keySet()).containsExactlyInAnyOrder(
                "eventId",
                "timestamp",
                "eventType",
                "schemaVersion",
                "topic",
                "partitionKey",
                "originConsumerId",
                "payload");
        assertThat(redisRoot.get("eventId").getAsString()).isEqualTo("event-parity");
        assertThat(redisRoot.get("timestamp").getAsString()).isEqualTo(RAISED_AT.toString());
        assertThat(redisRoot.get("eventType").getAsString()).isEqualTo("orders.parity.published");
        assertThat(redisRoot.get("schemaVersion").getAsInt()).isEqualTo(4);
        assertThat(redisRoot.get("topic").getAsString()).isEqualTo("orders.parity");
        assertThat(redisRoot.get("partitionKey").getAsString()).isEqualTo("aggregate-parity");
        assertThat(redisRoot.get("originConsumerId").getAsString()).isEqualTo("origin-consumer");
        assertThat(redisRoot.has("channel")).isFalse();
        assertThat(redisRoot.has("transportTarget")).isFalse();

        JsonObject payloadJson = redisRoot.getAsJsonObject("payload");
        assertThat(payloadJson.get("id").getAsString()).isEqualTo("event-parity");
        assertThat(payloadJson.get("arId").getAsString()).isEqualTo("aggregate-parity");
        assertThat(payloadJson.get("raisedAt").getAsString()).isEqualTo(RAISED_AT.toString());
        assertThat(payloadJson.get("status").getAsString()).isEqualTo("confirmed");
    }

    private record PureDomainEvent(String id, String arId, Instant raisedAt, String status)
            implements DomainEvent {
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
}
