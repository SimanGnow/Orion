package com.orion.eventbus.kafka.codec;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.event.core.integration.BrokerPosition;
import com.orion.event.core.integration.PositionedIntegrationEventData;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Kafka 接收侧 typed 集成事件数据。
 *
 * <p>C3a：实现 {@link PositionedIntegrationEventData}，携带 {@link BrokerPosition}
 *（shard = {@code kafka:<topic>:<partition>}，position = {@code Long.toString(offset)}，kind = KAFKA_OFFSET）。
 * 由 {@link KafkaIntegrationEventDeserializer} 从 {@code ConsumerRecord} 构造。</p>
 */
@Getter
@Setter
@NoArgsConstructor
public class KafkaReceivedIntegrationEventData
        implements PositionedIntegrationEventData<IntegrationEvent> {

    private String eventId;
    private Instant timestamp;
    private String topic;
    private IntegrationEvent payload;
    /** C3a: broker 位点（由 deserializer 从 ConsumerRecord 填充）。 */
    private BrokerPosition brokerPosition;

    @Override
    public Class<IntegrationEvent> getType() {
        return IntegrationEvent.class;
    }
}
