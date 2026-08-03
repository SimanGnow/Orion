package com.orion.eventbus.redis.codec;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.orion.api.event.DomainEvent;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;

import java.time.Instant;
import java.util.Objects;

/** Decodes canonical neutral Redis envelopes. Legacy Integration decoding is retired in U5. */
public final class RedisReceivedEventDeserializer {
    private final EventJsonCodec codec;
    private final RedisStreamProperties properties;

    public RedisReceivedEventDeserializer(EventJsonCodec codec, RedisStreamProperties properties) {
        this.codec = Objects.requireNonNull(codec, "codec must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    public ReceivedEventEnvelope<? extends DomainEvent> deserialize(String json, String streamKey, String recordId) {
        JsonObject root = parseRoot(json);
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
        String expectedStreamKey = properties.buildStreamKey(topic);
        if (!Objects.equals(expectedStreamKey, streamKey)) {
            throw new IllegalArgumentException("Redis stream key does not match canonical topic");
        }
        Object decoded = codec.decodeToLatest(payloadElement.toString(), eventType, schemaVersion);
        if (!(decoded instanceof DomainEvent payload)) {
            throw new IllegalArgumentException("Canonical Redis payload must decode to DomainEvent");
        }
        return ReceivedEventEnvelope.canonical(eventId, timestamp, eventType, schemaVersion, topic, partitionKey,
                optionalText(root, "originConsumerId"), payload, BrokerPosition.redis(streamKey, recordId));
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
