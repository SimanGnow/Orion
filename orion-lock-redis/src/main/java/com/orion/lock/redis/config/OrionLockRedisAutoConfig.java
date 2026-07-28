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
    // 只按正式 DistributedLock 端口装配，锁模块不依赖 orion-core。
    @ConditionalOnMissingBean(DistributedLock.class)
    @ConditionalOnBean(RedissonClient.class)
    public DistributedLock redisDistributedLock(RedissonClient redisson) {
        return new RedisDistributedLock(redisson);
    }
}
