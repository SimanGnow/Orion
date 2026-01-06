package com.orion.redis.bus;

import com.orion.core.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEventConsumer;
import com.orion.core.kit.GsonKit;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.stream.ObjectRecord;
import org.springframework.data.redis.stream.StreamListener;

@Slf4j
@AllArgsConstructor
public class RedisStreamListener implements StreamListener<String, ObjectRecord<String, String>> {

    private final IntegrationEventConsumer eventConsumer;

    @Override
    public void onMessage(ObjectRecord<String, String> message) {
        String value = message.getValue();
        IntegrationEventData<?> integrationEventData = GsonKit.fromJson(value, IntegrationEventData.class);
        try {
            eventConsumer.consume(integrationEventData);
        } catch (Throwable t) {
            log.error("集成事件消费失败 Topic:[{}] EventId:{}", integrationEventData.getTopic(), integrationEventData.getEventId(), t);
        }
    }
}
