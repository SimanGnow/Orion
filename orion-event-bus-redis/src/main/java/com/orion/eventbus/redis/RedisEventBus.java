package com.orion.eventbus.redis;

import com.orion.core.event.bus.IntegrationEventBus;
import com.orion.api.event.data.IntegrationEventData;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.registry.RegisteredEvent;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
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
            // P2-11：注册了 @RegisteredEvent 的事件，在 envelope 根注入 eventType/schemaVersion，
            // 供消费侧 upgrade-on-read（versioned 分支）；未注解事件原样 envelope（legacy，行为不变）。
            RegisteredEvent meta = event.getPayload().getClass().getAnnotation(RegisteredEvent.class);
            if (meta != null) {
                JsonObject root = JsonParser.parseString(eventStr).getAsJsonObject();
                root.addProperty("eventType", meta.type());
                root.addProperty("schemaVersion", meta.version());
                eventStr = root.toString();
            }
            String key = properties.buildStreamKey(event.getPayload().getTopic());
            redisStreamService.sendMessage(key, eventStr);

            return CompletableFuture.completedFuture(event.getEventId());
        } catch (Throwable t) {
            return CompletableFuture.failedFuture(t);
        }
    }
}
