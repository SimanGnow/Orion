package com.orion.redis.config;

import com.orion.core.event.integration.IntegrationEventConsumer;
import com.orion.redis.bus.RedisStreamListener;
import com.orion.redis.bus.RedisStreamService;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.serializer.StringRedisSerializer;

@AutoConfiguration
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
}
