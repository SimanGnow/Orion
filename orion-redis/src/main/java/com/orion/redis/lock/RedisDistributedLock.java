package com.orion.redis.lock;

import org.redisson.api.RedissonClient;

/**
 * @deprecated 已迁至 {@link com.orion.lock.redis.RedisDistributedLock}（P1-6）。兼容转发壳；
 * 请更新 import 到 {@code com.orion.lock.redis}。
 */
@Deprecated
public class RedisDistributedLock extends com.orion.lock.redis.RedisDistributedLock {

    public RedisDistributedLock(RedissonClient redisson) {
        super(redisson);
    }
}
