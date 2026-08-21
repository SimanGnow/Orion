package com.orion.eventbus.kafka.codec;

import com.orion.api.event.DomainEvent;
import com.orion.event.codec.gson.CanonicalReceivedEvent;
import com.orion.event.codec.gson.CanonicalReceivedEventDecoder;
import com.orion.event.codec.gson.ParsedCanonicalEvent;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.apache.kafka.clients.consumer.ConsumerRecord;

import java.util.Objects;

/** 解码 canonical 中性 Kafka 封装；旧 Integration 解码已在 U5 退役。 */
public final class KafkaReceivedEventDeserializer {
    private final CanonicalReceivedEventDecoder decoder;
    private final KafkaEventBusProperties properties;

    public KafkaReceivedEventDeserializer(EventJsonCodec codec, KafkaEventBusProperties properties) {
        this.decoder = new CanonicalReceivedEventDecoder(Objects.requireNonNull(codec, "codec must not be null"));
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    public ReceivedEventEnvelope<? extends DomainEvent> deserialize(ConsumerRecord<String, String> record) {
        if (record == null) throw new IllegalArgumentException("Kafka record must not be null");
        ParsedCanonicalEvent parsed = decoder.parse(record.value());
        String logicalTopic = record.topic().startsWith(properties.getTopicPrefix())
                ? record.topic().substring(properties.getTopicPrefix().length()) : record.topic();
        if (!Objects.equals(parsed.topic(), logicalTopic) || !Objects.equals(parsed.partitionKey(), record.key())) {
            throw new IllegalArgumentException("Kafka record does not match canonical topic/key");
        }
        CanonicalReceivedEvent decoded = decoder.decode(parsed);
        return ReceivedEventEnvelope.canonical(decoded.eventId(), decoded.timestamp(), decoded.eventType(),
                decoded.schemaVersion(), decoded.topic(), decoded.partitionKey(), decoded.originConsumerId(),
                decoded.payload(),
                BrokerPosition.kafka(record.topic(), record.partition(), record.offset()));
    }
}
