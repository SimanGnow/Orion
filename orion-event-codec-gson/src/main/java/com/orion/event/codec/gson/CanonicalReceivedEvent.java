package com.orion.event.codec.gson;

import com.orion.api.event.DomainEvent;

import java.time.Instant;

public record CanonicalReceivedEvent(
        String eventId,
        Instant timestamp,
        String eventType,
        int schemaVersion,
        String topic,
        String partitionKey,
        String originConsumerId,
        DomainEvent payload) {
}
