package com.orion.lock.redis.config;

import com.orion.lock.DistributedLock;
import com.orion.lock.redis.RedisDistributedLock;
import org.redisson.api.RedissonClient;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

/**
 * Redisson 分布式锁自动配置（P1-6 从 {@code OrionRedisAutoConfig} 摘出到独立锁模块）。
 * <p>仅在上下文存在 {@link RedissonClient} 时注册 {@link RedisDistributedLock}；
 * 不涉及 Redis Stream / event-bus，保证「仅引入 orion-lock-redis 不会启动 stream container」。
 */
@AutoConfiguration
@ConditionalOnClass(RedissonClient.class)
public class OrionLockRedisAutoConfig {

    @Bean
    // P1-9 Step 4：单一类型已足够——com.orion.core.lock.DistributedLock 是
    // com.orion.lock.DistributedLock 的 @Deprecated 子接口，任何 core.lock.DistributedLock 型
    // bean 也满足 lock.DistributedLock 类型匹配。原 dual-check（含 com.orion.core.lock.DistributedLock）
    // 已成冗余，去掉以摘除 orion-core 依赖。
    @ConditionalOnMissingBean(DistributedLock.class)
    @ConditionalOnBean(RedissonClient.class)
    public DistributedLock redisDistributedLock(RedissonClient redisson) {
        return new RedisDistributedLock(redisson);
    }
}
