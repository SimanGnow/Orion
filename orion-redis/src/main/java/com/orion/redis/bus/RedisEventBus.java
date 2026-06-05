package com.orion.redis.bus;

import com.orion.eventbus.redis.RedisStreamService;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;

/**
 * @deprecated 已迁至 {@link com.orion.eventbus.redis.RedisEventBus}（P1-6）。兼容转发壳。
 */
@Deprecated
public class RedisEventBus extends com.orion.eventbus.redis.RedisEventBus {

    public RedisEventBus(RedisStreamService redisStreamService, RedisStreamProperties properties) {
        super(redisStreamService, properties);
    }
}
