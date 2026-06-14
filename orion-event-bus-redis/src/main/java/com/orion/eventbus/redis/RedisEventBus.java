package com.orion.eventbus.redis;

import com.orion.core.event.bus.IntegrationEventBus;
import com.orion.api.event.data.IntegrationEventData;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.CompletableFuture;

/**
 * Redis Stream 集成事件发布器。
 * <p>
 * P0-7 P2 修复：注入 {@link RedisStreamProperties}，与消费端共享 stream key 命名规则；
 * 不再硬编码 {@code "event:stream:"} 前缀。业务方自定义 {@code orion.redis.stream.stream-key-prefix}
 * 时，consumer / recovery / publisher 三处一致使用同一 key，不会出现「写入和监听不在同一 stream」的错配。
 * <p>
 * P2-8：序列化改用注入的 {@link EventJsonCodec}（event-bus-redis 自持 Gson），不再依赖 orion-core 的 GsonKit。
 */
@Slf4j
@RequiredArgsConstructor
public class RedisEventBus implements IntegrationEventBus {

    private final RedisStreamService redisStreamService;
    private final RedisStreamProperties properties;
    private final EventJsonCodec codec;

    @Override
    public CompletableFuture<String> publish(IntegrationEventData<?> event) {
        try {
            String eventStr = codec.encode(event);
            String key = properties.buildStreamKey(event.getPayload().getTopic());
            redisStreamService.sendMessage(key, eventStr);

            return CompletableFuture.completedFuture(event.getEventId());
        } catch (Throwable t) {
            return CompletableFuture.failedFuture(t);
        }
    }
}
