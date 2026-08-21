package com.orion.event.codec.gson;

import com.google.gson.JsonElement;

import java.time.Instant;

public final class ParsedCanonicalEvent {
    private final String eventId;
    private final Instant timestamp;
    private final String eventType;
    private final int schemaVersion;
    private final String topic;
    private final String partitionKey;
    private final JsonElement payloadTree;
    private final JsonElement originConsumerIdTree;

    ParsedCanonicalEvent(String eventId, Instant timestamp, String eventType, int schemaVersion,
                         String topic, String partitionKey, JsonElement payloadTree,
                         JsonElement originConsumerIdTree) {
        this.eventId = eventId;
        this.timestamp = timestamp;
        this.eventType = eventType;
        this.schemaVersion = schemaVersion;
        this.topic = topic;
        this.partitionKey = partitionKey;
        this.payloadTree = payloadTree;
        this.originConsumerIdTree = originConsumerIdTree;
    }

    public String eventId() {
        return eventId;
    }

    public Instant timestamp() {
        return timestamp;
    }

    public String eventType() {
        return eventType;
    }

    public int schemaVersion() {
        return schemaVersion;
    }

    public String topic() {
        return topic;
    }

    public String partitionKey() {
        return partitionKey;
    }

    JsonElement payloadTree() {
        return payloadTree;
    }

    JsonElement originConsumerIdTree() {
        return originConsumerIdTree;
    }
}
