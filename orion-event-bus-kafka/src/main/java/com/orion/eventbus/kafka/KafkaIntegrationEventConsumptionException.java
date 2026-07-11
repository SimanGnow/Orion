package com.orion.eventbus.kafka;

/**
 * Kafka record 无法形成 typed payload 时的消费异常。
 *
 * <p>异常向 Spring Kafka 容器传播且不 ACK；K4 将由 error handler 接管后续重试/DLT。
 */
public class KafkaIntegrationEventConsumptionException extends RuntimeException {

    public KafkaIntegrationEventConsumptionException(String topic, int partition, long offset) {
        super("Kafka 集成事件无法 typed dispatch topic=" + topic
                + " partition=" + partition + " offset=" + offset);
    }
}
