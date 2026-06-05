package com.orion.redis.bus;

import com.orion.core.event.integration.IntegrationEventConsumer;
import com.orion.core.event.integration.IntegrationEventTopicProvider;
import com.orion.core.event.integration.IntegrationEventTypeResolver;
import com.orion.eventbus.redis.DeadLetterPublisher;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * @deprecated 已迁至 {@link com.orion.eventbus.redis.RedisStreamPendingRecoveryScheduler}（P1-6）。兼容转发壳。
 */
@Deprecated
public class RedisStreamPendingRecoveryScheduler extends com.orion.eventbus.redis.RedisStreamPendingRecoveryScheduler {

    public RedisStreamPendingRecoveryScheduler(StringRedisTemplate redisTemplate,
                                               IntegrationEventTopicProvider topicProvider,
                                               IntegrationEventConsumer eventConsumer,
                                               RedisStreamProperties properties,
                                               DeadLetterPublisher deadLetterPublisher,
                                               IntegrationEventTypeResolver typeResolver) {
        super(redisTemplate, topicProvider, eventConsumer, properties, deadLetterPublisher, typeResolver);
    }
}
