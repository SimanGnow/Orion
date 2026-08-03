package com.orion.eventbus.kafka;

import com.orion.event.core.receive.ReceivedEventConsumer;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.eventbus.kafka.codec.KafkaReceivedEventDeserializer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.listener.AcknowledgingMessageListener;
import org.springframework.kafka.support.Acknowledgment;

/** Kafka listener for canonical neutral event envelopes. */
public final class KafkaEventListener implements AcknowledgingMessageListener<String, String> {
    private final ReceivedEventConsumer eventConsumer;
    private final KafkaReceivedEventDeserializer deserializer;

    public KafkaEventListener(ReceivedEventConsumer eventConsumer, KafkaReceivedEventDeserializer deserializer) {
        this.eventConsumer = eventConsumer;
        this.deserializer = deserializer;
    }

    @Override
    public void onMessage(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) {
        ReceivedEventEnvelope<?> data = deserializer.deserialize(record);
        eventConsumer.consume(data);
        acknowledgment.acknowledge();
    }
}
