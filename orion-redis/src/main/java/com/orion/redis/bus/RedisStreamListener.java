package com.orion.redis.bus;

import com.orion.core.event.integration.IntegrationEventConsumer;
import com.orion.core.event.integration.IntegrationEventTypeResolver;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * @deprecated 已迁至 {@link com.orion.eventbus.redis.RedisStreamListener}（P1-6）。兼容转发壳。
 */
@Deprecated
public class RedisStreamListener extends com.orion.eventbus.redis.RedisStreamListener {

    public RedisStreamListener(IntegrationEventConsumer eventConsumer,
                               StringRedisTemplate redisTemplate,
                               RedisStreamProperties properties,
                               IntegrationEventTypeResolver typeResolver) {
        super(eventConsumer, redisTemplate, properties, typeResolver);
    }
}
