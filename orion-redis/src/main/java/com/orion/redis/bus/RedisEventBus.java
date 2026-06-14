package com.orion.redis.bus;

import com.orion.eventbus.redis.RedisStreamService;
import com.orion.eventbus.redis.codec.GsonEventJsonCodec;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;

/**
 * @deprecated 已迁至 {@link com.orion.eventbus.redis.RedisEventBus}（P1-6）。兼容转发壳。
 */
@Deprecated
public class RedisEventBus extends com.orion.eventbus.redis.RedisEventBus {

    public RedisEventBus(RedisStreamService redisStreamService, RedisStreamProperties properties) {
        // P2-8：父类构造器新增 EventJsonCodec 形参；兼容壳保留旧 2 参签名，默认注入无升级链的
        // GsonEventJsonCodec（仅 encode 转发，字节格式与原 GsonKit 一致）。
        super(redisStreamService, properties, new GsonEventJsonCodec());
    }
}

