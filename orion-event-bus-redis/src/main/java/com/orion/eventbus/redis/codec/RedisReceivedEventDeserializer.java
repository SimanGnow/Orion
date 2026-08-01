package com.orion.eventbus.redis.codec;

import com.google.gson.JsonObject;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.orion.api.event.DomainEvent;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Objects;

/**
 * Redis receive adapter that normalizes broker records into the neutral receive envelope.
 *
 * <p>The canonical U3 wire path is added independently from the temporary legacy decoder so
 * canonical failures can never fall back to topic-based legacy resolution.</p>
 */
public final class RedisReceivedEventDeserializer {

    private final EventJsonCodec codec;
    private final RedisStreamProperties properties;
    private final IntegrationEventDeserializer legacyDeserializer;

    public RedisReceivedEventDeserializer(
            EventJsonCodec codec,
            RedisStreamProperties properties,
            IntegrationEventDeserializer legacyDeserializer) {
        this.codec = Objects.requireNonNull(codec, "codec must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.legacyDeserializer = Objects.requireNonNull(
                legacyDeserializer, "legacyDeserializer must not be null");
    }

    public ReceivedEventEnvelope<? extends DomainEvent> deserialize(
            String json,
            String streamKey,
            String recordId,
            IntegrationEventTypeResolver legacyResolver) {
        JsonObject root = parseRoot(json);
        if (root.has("partitionKey")) {
            return decodeCanonical(root, streamKey, recordId);
        }
        return decodeLegacy(root, streamKey, recordId, legacyResolver);
    }

    private ReceivedEventEnvelope<? extends DomainEvent> decodeCanonical(
            JsonObject root,
            String streamKey,
            String recordId) {
        String eventId = requiredText(root, "eventId");
        Instant timestamp = requiredInstant(root, "timestamp");
        String eventType = requiredText(root, "eventType");
        int schemaVersion = requiredPositiveInt(root, "schemaVersion");
        String topic = requiredText(root, "topic");
        String partitionKey = requiredText(root, "partitionKey");
        JsonObject payloadJson = requiredObject(root, "payload");
        String originConsumerId = optionalText(root, "originConsumerId");

        String expectedStreamKey = properties.buildStreamKey(topic);
        if (!Objects.equals(expectedStreamKey, streamKey)) {
            throw new IllegalArgumentException(
                    "Redis stream key does not match canonical topic: expected="
                            + expectedStreamKey + ", actual=" + streamKey);
        }
        requireNonBlank(recordId, "recordId");

        Object decoded = codec.decodeToLatest(payloadJson.toString(), eventType, schemaVersion);
        if (!(decoded instanceof DomainEvent payload)) {
            throw new IllegalArgumentException(
                    "Canonical Redis payload must decode to DomainEvent: "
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
                BrokerPosition.redis(streamKey, recordId));
    }

    private ReceivedEventEnvelope<? extends DomainEvent> decodeLegacy(
            JsonObject root,
            String streamKey,
            String recordId,
            IntegrationEventTypeResolver legacyResolver) {
        requireNonBlank(streamKey, "streamKey");
        requireNonBlank(recordId, "recordId");
        ReceivedIntegrationEventData decoded = legacyDeserializer.deserialize(root, legacyResolver);
        DomainEvent payload = decoded.getPayload();
        if (payload == null) {
            throw new IllegalArgumentException("Redis event payload could not be decoded");
        }

        String eventType = text(root, "eventType");
        if (eventType == null) {
            eventType = payload.getClass().getName();
        }
        int schemaVersion = positiveInt(root, "schemaVersion", 1);
        String topic = text(root, "topic");
        if (topic == null) {
            topic = decoded.getTopic();
        }
        String partitionKey = nonBlank(payload.getArId());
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
                BrokerPosition.redis(streamKey, recordId));
    }

    private static JsonObject parseRoot(String json) {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException("Redis event envelope must not be blank");
        }
        try {
            JsonElement parsed = JsonParser.parseString(json);
            if (!parsed.isJsonObject()) {
                throw new IllegalArgumentException("Redis event envelope must be a JSON object");
            }
            return parsed.getAsJsonObject();
        } catch (IllegalArgumentException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new IllegalArgumentException("Redis event envelope is malformed JSON", failure);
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
