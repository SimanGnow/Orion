package com.orion.redis.bus;

import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * @deprecated 已迁至 {@link com.orion.eventbus.redis.DeadLetterPublisher}（P1-6）。兼容转发壳。
 */
@Deprecated
public class DeadLetterPublisher extends com.orion.eventbus.redis.DeadLetterPublisher {

    public DeadLetterPublisher(StringRedisTemplate redisTemplate, RedisStreamProperties properties) {
        super(redisTemplate, properties);
    }
}
