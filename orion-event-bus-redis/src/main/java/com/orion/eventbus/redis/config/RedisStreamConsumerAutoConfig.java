package com.orion.eventbus.redis.config;

import com.orion.event.core.integration.IntegrationEventConsumer;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.eventbus.redis.RedisStreamListener;
import com.orion.eventbus.redis.RedisStreamService;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.stream.ObjectRecord;
import org.springframework.data.redis.stream.StreamMessageListenerContainer;

import java.time.Duration;

import static org.springframework.data.redis.connection.stream.Consumer.from;
import static org.springframework.data.redis.connection.stream.ReadOffset.lastConsumed;
import static org.springframework.data.redis.connection.stream.StreamOffset.create;

/**
 * Redis Stream 集成事件消费者自动配置
 *
 * <p>负责配置 Redis Stream 的消费者监听器。
 * 通过依赖抽象接口（{@link IntegrationEventTopicProvider}, {@link IntegrationEventConsumer}）
 * 实现与业务逻辑的解耦，符合依赖倒置原则（DIP）。
 *
 * <p>主要职责：
 * <ul>
 *   <li>创建 StreamMessageListenerContainer</li>
 *   <li>为每个 Topic 注册消费者</li>
 *   <li>将接收到的消息委托给 IntegrationEventConsumer 处理</li>
 * </ul>
 */
@Slf4j
@AutoConfiguration(after = OrionEventBusRedisAutoConfig.class)
@RequiredArgsConstructor
public class RedisStreamConsumerAutoConfig {

    private final RedisStreamProperties properties;

    @Bean(destroyMethod = "stop")
    @ConditionalOnBean(IntegrationEventConsumer.class)
    public StreamMessageListenerContainer<String, ObjectRecord<String, String>> listenerContainer(
            RedisConnectionFactory factory,
            IntegrationEventTopicProvider topicProvider,
            RedisStreamListener redisStreamListener,
            RedisStreamService redisStreamService) {
        var options = StreamMessageListenerContainer.StreamMessageListenerContainerOptions
                .builder()
                .batchSize(properties.getBatchSize())
                .executor(new SimpleAsyncTaskExecutor("orion-integration-event-"))
                .targetType(String.class)
                .errorHandler(t -> log.error("Redis Stream 消费异常", t))
                .pollTimeout(Duration.ofSeconds(properties.getPollTimeoutSeconds()))
                .build();

        var container = StreamMessageListenerContainer.create(factory, options);

        topicProvider.getTopics().forEach(topic -> {
            String streamKey = properties.buildStreamKey(topic);
            String consumerGroup = properties.getFullConsumerGroup();
            String consumerName = properties.buildConsumerName(topic);

            log.info("注册 Redis Stream 消费者 - Stream: {}, Group: {}, Consumer: {}",
                    streamKey, consumerGroup, consumerName);

            redisStreamService.streamBindingGroup(streamKey, consumerGroup);

            // P0-7: 改为 receive（手动 ACK），不再用 receiveAutoAck；
            // listener 在业务成功后才调 acknowledge；异常时保留 PEL 由 RedisStreamPendingRecoveryScheduler 兜底
            container.receive(
                    from(consumerGroup, consumerName),
                    create(streamKey, lastConsumed()),
                    redisStreamListener);
        });

        container.start();

        return container;
    }

}
