package com.orion.eventbus.kafka.codec;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.orion.api.event.DomainEvent;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.apache.kafka.clients.consumer.ConsumerRecord;

import java.time.Instant;
import java.util.Objects;

/** Decodes canonical neutral Kafka envelopes. Legacy Integration decoding is retired in U5. */
public final class KafkaReceivedEventDeserializer {
    private final EventJsonCodec codec;
    private final KafkaEventBusProperties properties;

    public KafkaReceivedEventDeserializer(EventJsonCodec codec, KafkaEventBusProperties properties) {
        this.codec = Objects.requireNonNull(codec, "codec must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    public ReceivedEventEnvelope<? extends DomainEvent> deserialize(ConsumerRecord<String, String> record) {
        if (record == null) throw new IllegalArgumentException("Kafka record must not be null");
        JsonObject root = parseRoot(record.value());
        String eventId = requiredText(root, "eventId");
        Instant timestamp = Instant.parse(requiredText(root, "timestamp"));
        String eventType = requiredText(root, "eventType");
        int schemaVersion = root.get("schemaVersion").getAsInt();
        String topic = requiredText(root, "topic");
        String partitionKey = requiredText(root, "partitionKey");
        JsonElement payloadElement = root.get("payload");
        if (payloadElement == null || !payloadElement.isJsonObject()) {
            throw new IllegalArgumentException("payload must be a JSON object");
        }
        String logicalTopic = record.topic().startsWith(properties.getTopicPrefix())
                ? record.topic().substring(properties.getTopicPrefix().length()) : record.topic();
        if (!Objects.equals(topic, logicalTopic) || !Objects.equals(partitionKey, record.key())) {
            throw new IllegalArgumentException("Kafka record does not match canonical topic/key");
        }
        Object decoded = codec.decodeToLatest(payloadElement.toString(), eventType, schemaVersion);
        if (!(decoded instanceof DomainEvent payload)) {
            throw new IllegalArgumentException("Canonical Kafka payload must decode to DomainEvent");
        }
        return ReceivedEventEnvelope.canonical(eventId, timestamp, eventType, schemaVersion, topic, partitionKey,
                optionalText(root, "originConsumerId"), payload,
                BrokerPosition.kafka(record.topic(), record.partition(), record.offset()));
    }

    private static JsonObject parseRoot(String json) {
        if (json == null || json.isBlank()) throw new IllegalArgumentException("envelope must not be blank");
        JsonElement parsed = JsonParser.parseString(json);
        if (!parsed.isJsonObject()) throw new IllegalArgumentException("envelope must be a JSON object");
        return parsed.getAsJsonObject();
    }

    private static String requiredText(JsonObject root, String name) {
        JsonElement value = root.get(name);
        if (value == null || !value.isJsonPrimitive() || value.getAsString().isBlank()) {
            throw new IllegalArgumentException(name + " must be a non-blank string");
        }
        return value.getAsString();
    }

    private static String optionalText(JsonObject root, String name) {
        JsonElement value = root.get(name);
        return value == null || value.isJsonNull() ? null : requiredText(root, name);
    }
}
