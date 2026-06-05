package com.orion.redis.config;

/**
 * @deprecated 已迁至 {@link com.orion.eventbus.redis.config.RedisStreamConsumerAutoConfig}（P1-6）。
 * 兼容旧 import 的转发壳（非 {@code @Configuration}，不重复注册 listener container）。
 */
@Deprecated
public class RedisStreamConsumerAutoConfig extends com.orion.eventbus.redis.config.RedisStreamConsumerAutoConfig {

    public RedisStreamConsumerAutoConfig(com.orion.eventbus.redis.config.properties.RedisStreamProperties properties) {
        super(properties);
    }
}
