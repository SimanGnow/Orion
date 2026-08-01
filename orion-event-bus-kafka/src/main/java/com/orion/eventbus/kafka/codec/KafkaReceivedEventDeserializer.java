package com.orion.eventbus.kafka.codec;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.orion.api.event.DomainEvent;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.eventbus.kafka.KafkaIntegrationEventConsumptionException;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.apache.kafka.clients.consumer.ConsumerRecord;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Objects;

/**
 * Kafka receive adapter that normalizes broker records into the neutral receive envelope.
 */
public final class KafkaReceivedEventDeserializer {

    private final EventJsonCodec codec;
    private final KafkaEventBusProperties properties;
    private final KafkaIntegrationEventDeserializer legacyDeserializer;

    public KafkaReceivedEventDeserializer(
            EventJsonCodec codec,
            KafkaEventBusProperties properties,
            KafkaIntegrationEventDeserializer legacyDeserializer) {
        this.codec = Objects.requireNonNull(codec, "codec must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.legacyDeserializer = Objects.requireNonNull(
                legacyDeserializer, "legacyDeserializer must not be null");
    }

    public ReceivedEventEnvelope<? extends DomainEvent> deserialize(
            ConsumerRecord<String, String> record,
            IntegrationEventTypeResolver legacyResolver) {
        if (record == null) {
            throw new IllegalArgumentException("Kafka record must not be null");
        }
        JsonObject root = parseRoot(record.value());
        if (root.has("partitionKey")) {
            return decodeCanonical(record, root);
        }
        return decodeLegacy(record, root, legacyResolver);
    }

    private ReceivedEventEnvelope<? extends DomainEvent> decodeCanonical(
            ConsumerRecord<String, String> record,
            JsonObject root) {
        String eventId = requiredText(root, "eventId");
        Instant timestamp = requiredInstant(root, "timestamp");
        String eventType = requiredText(root, "eventType");
        int schemaVersion = requiredPositiveInt(root, "schemaVersion");
        String topic = requiredText(root, "topic");
        String partitionKey = requiredText(root, "partitionKey");
        JsonObject payloadJson = requiredObject(root, "payload");
        String originConsumerId = optionalText(root, "originConsumerId");

        String logicalRecordTopic = resolveLogicalTopic(record.topic());
        if (!Objects.equals(topic, logicalRecordTopic)) {
            throw new IllegalArgumentException(
                    "Kafka record topic does not match canonical topic: expected="
                            + topic + ", actual=" + logicalRecordTopic);
        }
        if (!Objects.equals(partitionKey, record.key())) {
            throw new IllegalArgumentException(
                    "Kafka record key does not match canonical partitionKey: expected="
                            + partitionKey + ", actual=" + record.key());
        }

        Object decoded = codec.decodeToLatest(payloadJson.toString(), eventType, schemaVersion);
        if (!(decoded instanceof DomainEvent payload)) {
            throw new IllegalArgumentException(
                    "Canonical Kafka payload must decode to DomainEvent: "
                            + (decoded == null ? "null" : decoded.getClass().getName()));
        }

        return ReceivedEventEnvelope.canonical(
                eventId,
                timestamp,
                eventType,
                schemaVersion,
                topic,
                partitionKey,
                originConsumerId,
                payload,
                BrokerPosition.kafka(record.topic(), record.partition(), record.offset()));
    }

    private ReceivedEventEnvelope<? extends DomainEvent> decodeLegacy(
            ConsumerRecord<String, String> record,
            JsonObject root,
            IntegrationEventTypeResolver legacyResolver) {
        KafkaReceivedIntegrationEventData decoded = legacyDeserializer.deserialize(
                record, root, legacyResolver);
        DomainEvent payload = decoded.getPayload();
        if (payload == null) {
            throw new KafkaIntegrationEventConsumptionException(
                    record.topic(), record.partition(), record.offset());
        }

        String eventType = text(root, "eventType");
        if (eventType == null) {
            eventType = payload.getClass().getName();
        }
        int schemaVersion = positiveInt(root, "schemaVersion", 1);
        String topic = text(root, "topic");
        if (topic == null && payload instanceof com.orion.api.event.IntegrationEvent integrationEvent) {
            topic = integrationEvent.getTopic();
        }
        if (topic == null) {
            topic = decoded.getTopic();
        }
        String partitionKey = nonBlank(record.key());
        if (partitionKey == null) {
            partitionKey = nonBlank(payload.getArId());
        }
        if (partitionKey == null) {
            partitionKey = payload.getId();
        }

        return ReceivedEventEnvelope.legacy(
                decoded.getEventId(),
                decoded.getTimestamp(),
                eventType,
                schemaVersion,
                topic,
                partitionKey,
                null,
                payload,
                BrokerPosition.kafka(record.topic(), record.partition(), record.offset()));
    }

    private static JsonObject parseRoot(String json) {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException("Kafka event envelope must not be blank");
        }
        try {
            JsonElement parsed = JsonParser.parseString(json);
            if (!parsed.isJsonObject()) {
                throw new IllegalArgumentException("Kafka event envelope must be a JSON object");
            }
            return parsed.getAsJsonObject();
        } catch (IllegalArgumentException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new IllegalArgumentException("Kafka event envelope is malformed JSON", failure);
        }
    }

    private static JsonObject requiredObject(JsonObject root, String name) {
        JsonElement value = root.get(name);
        if (value == null || !value.isJsonObject()) {
            throw new IllegalArgumentException(name + " must be a JSON object");
        }
        return value.getAsJsonObject();
    }

    private static String requiredText(JsonObject root, String name) {
        JsonElement value = root.get(name);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException(name + " must be a non-blank string");
        }
        return requireNonBlank(value.getAsString(), name);
    }

    private static String optionalText(JsonObject root, String name) {
        JsonElement value = root.get(name);
        if (value == null || value.isJsonNull()) {
            return null;
        }
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException(name + " must be a string or null");
        }
        return requireNonBlank(value.getAsString(), name);
    }

    private static Instant requiredInstant(JsonObject root, String name) {
        String value = requiredText(root, name);
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException failure) {
            throw new IllegalArgumentException(name + " must be an ISO-8601 instant", failure);
        }
    }

    private static int requiredPositiveInt(JsonObject root, String name) {
        JsonElement value = root.get(name);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(name + " must be a positive integer");
        }
        try {
            BigDecimal decimal = value.getAsBigDecimal();
            int parsed = decimal.intValueExact();
            if (parsed <= 0) {
                throw new IllegalArgumentException(name + " must be a positive integer");
            }
            return parsed;
        } catch (ArithmeticException | NumberFormatException failure) {
            throw new IllegalArgumentException(name + " must be a positive integer", failure);
        }
    }

    private static String requireNonBlank(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    private String resolveLogicalTopic(String recordTopic) {
        String topicPrefix = properties.getTopicPrefix();
        if (topicPrefix != null && !topicPrefix.isEmpty() && recordTopic.startsWith(topicPrefix)) {
            return recordTopic.substring(topicPrefix.length());
        }
        return recordTopic;
    }

    private static int positiveInt(JsonObject root, String name, int fallback) {
        if (!root.has(name) || root.get(name).isJsonNull()) {
            return fallback;
        }
        try {
            int value = root.get(name).getAsInt();
            return value > 0 ? value : fallback;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    private static String text(JsonObject root, String name) {
        if (!root.has(name) || root.get(name).isJsonNull()) {
            return null;
        }
        try {
            return nonBlank(root.get(name).getAsString());
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static String nonBlank(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
