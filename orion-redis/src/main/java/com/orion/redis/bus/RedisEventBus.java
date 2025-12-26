package com.orion.redis.bus;

import com.orion.core.event.bus.IntegrationEventBus;
import com.orion.core.event.data.IntegrationEventData;
import com.orion.core.util.JsonUtil;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.CompletableFuture;

@Slf4j
@AllArgsConstructor
public class RedisEventBus implements IntegrationEventBus {
    private static final String STREAM_KEY_PREFIX = "event:stream:";

    private final RedisStreamService redisStreamService;


    @Override
    public CompletableFuture<String> publish(IntegrationEventData<?> event) {
        try {
            String eventStr = JsonUtil.toJSONString(event);
            String key = STREAM_KEY_PREFIX + event.getPayload().getTopic();
            redisStreamService.sendMessage(key, eventStr);

            return CompletableFuture.completedFuture(event.getEventId());
        } catch (Throwable t) {
            return CompletableFuture.failedFuture(t);
        }
    }
}
