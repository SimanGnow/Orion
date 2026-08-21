package com.orion.event.codec.gson;

import com.orion.event.core.codec.EventJsonCodec;
import com.orion.api.event.DomainEvent;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.Objects;

public final class CanonicalReceivedEventDecoder {
    private final EventJsonCodec codec;

    public CanonicalReceivedEventDecoder(EventJsonCodec codec) {
        this.codec = Objects.requireNonNull(codec, "codec must not be null");
    }

    public ParsedCanonicalEvent parse(String json) {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException("canonical envelope must not be blank");
        }
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(json);
        } catch (JsonParseException exception) {
            throw new IllegalArgumentException("canonical envelope must be valid JSON", exception);
        }
        if (!parsed.isJsonObject()) {
            throw new IllegalArgumentException("canonical envelope must be a JSON object");
        }
        JsonObject root = parsed.getAsJsonObject();
        String eventId = requiredText(root, "eventId");
        Instant timestamp = readTimestamp(root);
        String eventType = requiredText(root, "eventType");
        int schemaVersion = readSchemaVersion(root);
        String topic = requiredText(root, "topic");
        String partitionKey = requiredText(root, "partitionKey");
        JsonElement payload = root.get("payload");
        if (payload == null || !payload.isJsonObject()) {
            throw new IllegalArgumentException("payload must be a JSON object");
        }
        return new ParsedCanonicalEvent(eventId, timestamp, eventType, schemaVersion, topic, partitionKey,
                payload, root.get("originConsumerId"));
    }

    public CanonicalReceivedEvent decode(ParsedCanonicalEvent parsed) {
        Objects.requireNonNull(parsed, "parsed must not be null");
        Object decoded;
        try {
            decoded = codec instanceof TreeEventJsonCodec treeCodec
                    ? treeCodec.decodeToLatest(parsed.payloadTree(), parsed.eventType(), parsed.schemaVersion())
                    : codec.decodeToLatest(parsed.payloadTree().toString(), parsed.eventType(), parsed.schemaVersion());
        } catch (RuntimeException exception) {
            throw new CanonicalPayloadDecodingException(
                    "canonical payload decode failed: eventType=" + parsed.eventType()
                            + ", schemaVersion=" + parsed.schemaVersion(), exception);
        }
        if (!(decoded instanceof DomainEvent payload)) {
            throw new IllegalArgumentException("canonical payload must decode to DomainEvent: eventType="
                    + parsed.eventType() + ", schemaVersion=" + parsed.schemaVersion());
        }
        String originConsumerId = readOriginConsumerId(parsed.originConsumerIdTree());
        return new CanonicalReceivedEvent(parsed.eventId(), parsed.timestamp(), parsed.eventType(),
                parsed.schemaVersion(), parsed.topic(), parsed.partitionKey(), originConsumerId, payload);
    }

    private static String requiredText(JsonObject root, String name) {
        JsonElement value = root.get(name);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()
                || value.getAsString().isBlank()) {
            throw new IllegalArgumentException(name + " must be a non-blank JSON string");
        }
        return value.getAsString();
    }

    private static Instant readTimestamp(JsonObject root) {
        String raw = requiredText(root, "timestamp");
        try {
            return Instant.parse(raw);
        } catch (DateTimeException exception) {
            throw new IllegalArgumentException("timestamp must be an ISO-8601 instant", exception);
        }
    }

    private static int readSchemaVersion(JsonObject root) {
        JsonElement value = root.get("schemaVersion");
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("schemaVersion must be a positive 32-bit integer");
        }
        try {
            int schemaVersion = new BigDecimal(value.getAsString()).intValueExact();
            if (schemaVersion <= 0) {
                throw new IllegalArgumentException("schemaVersion must be a positive 32-bit integer");
            }
            return schemaVersion;
        } catch (NumberFormatException | ArithmeticException exception) {
            throw new IllegalArgumentException("schemaVersion must be a positive 32-bit integer", exception);
        }
    }

    private static String readOriginConsumerId(JsonElement value) {
        if (value == null || value.isJsonNull()) {
            return null;
        }
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()
                || value.getAsString().isBlank()) {
            throw new IllegalArgumentException(
                    "originConsumerId must be a non-blank JSON string when present");
        }
        return value.getAsString();
    }
}
