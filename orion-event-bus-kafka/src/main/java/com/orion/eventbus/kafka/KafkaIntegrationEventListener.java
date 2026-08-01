package com.orion.eventbus.kafka;

import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.event.core.receive.ReceivedEventConsumer;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.eventbus.kafka.codec.KafkaReceivedEventDeserializer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.listener.AcknowledgingMessageListener;
import org.springframework.kafka.support.Acknowledgment;

/**
 * Kafka 集成事件手动 ACK listener。
 *
 * <p>严格按 deserialize -> consume -> acknowledge 顺序执行。解析或业务消费失败时异常向容器传播，
 * offset 不提交，由 K4 error handler 负责重试与 DLT。
 */
public final class KafkaIntegrationEventListener implements AcknowledgingMessageListener<String, String> {

    private final ReceivedEventConsumer eventConsumer;
    private final IntegrationEventTypeResolver typeResolver;
    private final KafkaReceivedEventDeserializer deserializer;

    public KafkaIntegrationEventListener(
            ReceivedEventConsumer eventConsumer,
            IntegrationEventTypeResolver typeResolver,
            KafkaReceivedEventDeserializer deserializer) {
        this.eventConsumer = eventConsumer;
        this.typeResolver = typeResolver;
        this.deserializer = deserializer;
    }

    @Override
    public void onMessage(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) {
        ReceivedEventEnvelope<?> data = deserializer.deserialize(record, typeResolver);
        eventConsumer.consume(data);
        acknowledgment.acknowledge();
    }
}
