package com.orion.redis.config;

import com.orion.core.event.bus.IntegrationEventBus;
import com.orion.core.event.integration.IntegrationEventConsumer;
import com.orion.core.event.integration.IntegrationEventTopicProvider;
import com.orion.core.event.integration.IntegrationEventTypeResolver;
import com.orion.core.lock.DistributedLock;
import com.orion.redis.bus.DeadLetterPublisher;
import com.orion.redis.bus.RedisEventBus;
import com.orion.redis.bus.RedisStreamListener;
import com.orion.redis.bus.RedisStreamPendingRecoveryScheduler;
import com.orion.redis.bus.RedisStreamService;
import com.orion.redis.config.properties.RedisStreamProperties;
import com.orion.redis.lock.RedisDistributedLock;
import org.redisson.api.RedissonClient;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.scheduling.annotation.EnableScheduling;

@AutoConfiguration
@EnableConfigurationProperties(RedisStreamProperties.class)
@EnableScheduling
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
    public RedisStreamListener redisStreamListener(IntegrationEventConsumer eventConsumer,
                                                   StringRedisTemplate redisTemplate,
                                                   RedisStreamProperties properties,
                                                   org.springframework.beans.factory.ObjectProvider<IntegrationEventTypeResolver> typeResolverProvider) {
        return new RedisStreamListener(eventConsumer, redisTemplate, properties,
                typeResolverProvider.getIfAvailable());
    }

    @Bean
    public RedisStreamService redisStreamService(StringRedisTemplate stringRedisTemplate) {
        return new RedisStreamService(stringRedisTemplate);
    }

    @Bean
    @ConditionalOnMissingBean({DistributedLock.class, com.orion.lock.DistributedLock.class})
    @ConditionalOnClass(RedissonClient.class)
    @ConditionalOnBean(RedissonClient.class)
    public DistributedLock redisDistributedLock(RedissonClient redisson) {
        return new RedisDistributedLock(redisson);
    }

    @Bean
    @ConditionalOnMissingBean(com.orion.event.bus.IntegrationEventBus.class)
    public RedisEventBus redisEventBus(RedisStreamService redisStreamService,
                                       RedisStreamProperties properties) {
        return new RedisEventBus(redisStreamService, properties);
    }

    /**
     * P0-7: DLQ 发布器
     */
    @Bean
    @ConditionalOnMissingBean
    public DeadLetterPublisher deadLetterPublisher(StringRedisTemplate redisTemplate,
                                                   RedisStreamProperties properties) {
        return new DeadLetterPublisher(redisTemplate, properties);
    }

    /**
     * P0-7: PEL 恢复调度器。
     * <p>受 {@code orion.redis.stream.recovery.enabled} 控制（默认开启）；
     * 关闭时业务方需自行管理 PEL（提供退路）。
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean({IntegrationEventTopicProvider.class, IntegrationEventConsumer.class})
    @ConditionalOnProperty(prefix = "orion.redis.stream.recovery", name = "enabled",
            havingValue = "true", matchIfMissing = true)
    public RedisStreamPendingRecoveryScheduler redisStreamPendingRecoveryScheduler(
            StringRedisTemplate redisTemplate,
            IntegrationEventTopicProvider topicProvider,
            IntegrationEventConsumer eventConsumer,
            RedisStreamProperties properties,
            DeadLetterPublisher deadLetterPublisher,
            org.springframework.beans.factory.ObjectProvider<IntegrationEventTypeResolver> typeResolverProvider) {
        return new RedisStreamPendingRecoveryScheduler(
                redisTemplate, topicProvider, eventConsumer, properties, deadLetterPublisher,
                typeResolverProvider.getIfAvailable());
    }
}
