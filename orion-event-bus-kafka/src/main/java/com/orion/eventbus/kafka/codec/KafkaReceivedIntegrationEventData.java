package com.orion.eventbus.kafka.codec;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEvent;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Kafka 接收侧 typed 集成事件数据。
 *
 * <p>仅承载 broker record 解码后的元数据与 payload；消费幂等继续委托
 * {@code IntegrationEventConsumer}，本 adapter 不触碰 received_event。
 */
@Getter
@Setter
@NoArgsConstructor
public class KafkaReceivedIntegrationEventData implements IntegrationEventData<IntegrationEvent> {

    private String eventId;
    private Instant timestamp;
    private String topic;
    private IntegrationEvent payload;

    @Override
    public Class<IntegrationEvent> getType() {
        return IntegrationEvent.class;
    }
}
