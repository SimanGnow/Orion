package com.orion.eventbus.redis.codec;

import com.orion.api.event.DomainEvent;
import com.orion.event.codec.gson.CanonicalReceivedEvent;
import com.orion.event.codec.gson.CanonicalReceivedEventDecoder;
import com.orion.event.codec.gson.ParsedCanonicalEvent;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;

import java.util.Objects;

/** 解码 canonical 中性 Redis 封装；旧 Integration 解码已在 U5 退役。 */
public final class RedisReceivedEventDeserializer {
    private final CanonicalReceivedEventDecoder decoder;
    private final RedisStreamProperties properties;

    public RedisReceivedEventDeserializer(EventJsonCodec codec, RedisStreamProperties properties) {
        this.decoder = new CanonicalReceivedEventDecoder(Objects.requireNonNull(codec, "codec must not be null"));
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    public ReceivedEventEnvelope<? extends DomainEvent> deserialize(String json, String streamKey, String recordId) {
        ParsedCanonicalEvent parsed = decoder.parse(json);
        String expectedStreamKey = properties.buildStreamKey(parsed.topic());
        if (!Objects.equals(expectedStreamKey, streamKey)) {
            throw new IllegalArgumentException("Redis stream key does not match canonical topic");
        }
        CanonicalReceivedEvent decoded = decoder.decode(parsed);
        return ReceivedEventEnvelope.canonical(decoded.eventId(), decoded.timestamp(), decoded.eventType(),
                decoded.schemaVersion(), decoded.topic(), decoded.partitionKey(), decoded.originConsumerId(),
                decoded.payload(), BrokerPosition.redis(streamKey, recordId));
    }
}
