package com.orion.redis.config;

import com.orion.core.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEventConsumer;
import com.orion.core.event.integration.IntegrationEventTopicProvider;
import com.orion.core.util.JsonUtil;
import com.orion.redis.bus.RedisStreamListener;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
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
public class RedisStreamConsumerAutoConfig {
    @Value("${spring.application.name}")
    private String serviceName;
    private static final String STREAM_KEY_PREFIX = "event:stream:";
    private static final String CONSUMER_GROUP_PREFIX = "consumer:group:";

    @Bean
    @ConditionalOnBean({IntegrationEventTopicProvider.class, IntegrationEventConsumer.class})
    public StreamMessageListenerContainer<String, ObjectRecord<String, String>> listenerContainer(
            RedisConnectionFactory factory,
            IntegrationEventTopicProvider topicProvider,
            RedisStreamListener redisStreamListener) {
        var options = StreamMessageListenerContainer.StreamMessageListenerContainerOptions
                .builder()
                .batchSize(10)
                .executor(new SimpleAsyncTaskExecutor("aurora-integration-event-"))
                .targetType(String.class)
                .errorHandler(t -> log.error("出现异常", t))
                .pollTimeout(Duration.ofSeconds(1))
                .build();

        var container = StreamMessageListenerContainer.create(factory, options);

        topicProvider.getTopics().forEach(topic -> {
            String streamKey = STREAM_KEY_PREFIX + topic;
            String consumerGroup = CONSUMER_GROUP_PREFIX + serviceName;
            String consumerName = serviceName + "-" + topic;

            container.receiveAutoAck(
                    from(consumerGroup, consumerName),
                    create(streamKey,  lastConsumed()),
                    redisStreamListener);
        });

        container.start();

        return container;
    }

}
