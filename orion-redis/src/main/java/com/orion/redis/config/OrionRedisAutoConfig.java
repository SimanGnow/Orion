package com.orion.redis.config;

import com.orion.core.event.bus.IntegrationEventBus;
import com.orion.core.event.integration.IntegrationEventConsumer;
import com.orion.core.lock.DistributedLock;
import com.orion.redis.bus.RedisEventBus;
import com.orion.redis.bus.RedisStreamListener;
import com.orion.redis.bus.RedisStreamService;
import com.orion.redis.config.properties.RedisStreamProperties;
import com.orion.redis.lock.RedisDistributedLock;
import org.redisson.api.RedissonClient;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.*;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.serializer.StringRedisSerializer;

@AutoConfiguration
@EnableConfigurationProperties(RedisStreamProperties.class)
@Import(RedisStreamConsumerAutoConfig.class)
public class OrionRedisAutoConfig {
    @Bean
    @ConditionalOnMissingBean
    public StringRedisTemplate stringRedisTemplate(RedisConnectionFactory redisConnectionFactory) {
        StringRedisTemplate myStringRedisTemplate = new StringRedisTemplate();
        myStringRedisTemplate.setDefaultSerializer(new StringRedisSerializer());
        myStringRedisTemplate.setConnectionFactory(redisConnectionFactory);
        return myStringRedisTemplate;
    }

    @Bean
    @ConditionalOnBean(IntegrationEventConsumer.class)
    public RedisStreamListener redisStreamListener(IntegrationEventConsumer eventConsumer) {
        return new RedisStreamListener(eventConsumer);
    }

    @Bean
    public RedisStreamService redisStreamService(StringRedisTemplate stringRedisTemplate) {
        return new RedisStreamService(stringRedisTemplate);
    }

    @Bean
    @ConditionalOnMissingBean(DistributedLock.class)
    @ConditionalOnClass(RedissonClient.class)
    public DistributedLock redisDistributedLock(RedissonClient redisson) {
        return new RedisDistributedLock(redisson);
    }

    @Bean
    @ConditionalOnMissingBean(IntegrationEventBus.class)
    public RedisEventBus redisEventBus(RedisStreamService redisStreamService) {
        return new RedisEventBus(redisStreamService);
    }
}
