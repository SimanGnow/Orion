package com.orion.redis.bus;

import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * @deprecated 已迁至 {@link com.orion.eventbus.redis.RedisStreamService}（P1-6）。兼容转发壳。
 */
@Deprecated
public class RedisStreamService extends com.orion.eventbus.redis.RedisStreamService {

    public RedisStreamService(StringRedisTemplate redisTemplate) {
        super(redisTemplate);
    }
}
