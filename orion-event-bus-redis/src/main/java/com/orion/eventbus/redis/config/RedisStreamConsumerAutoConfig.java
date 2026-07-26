package com.orion.eventbus.redis.config;

import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventConsumer;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.eventbus.redis.DeadLetterPublisher;
import com.orion.eventbus.redis.RedisStreamListener;
import com.orion.eventbus.redis.RedisStreamPendingRecoveryScheduler;
import com.orion.eventbus.redis.RedisStreamService;
import com.orion.eventbus.redis.codec.IntegrationEventDeserializer;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.stream.ObjectRecord;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.stream.StreamMessageListenerContainer;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Duration;

import static org.springframework.data.redis.connection.stream.Consumer.from;
import static org.springframework.data.redis.connection.stream.ReadOffset.lastConsumed;
import static org.springframework.data.redis.connection.stream.StreamOffset.create;

/**
 * Redis Stream 集成事件消费者自动配置——<b>全部消费组件的唯一装配点</b>
 * （listener / container / PEL recovery / DLQ / deserializer；2.1-C6c #13 归并迁移，
 * 自 {@link OrionEventBusRedisAutoConfig} 迁入，镜像 Kafka 侧 {@code KafkaConsumerAutoConfig} 拓扑）。
 *
 * <p>通过依赖抽象接口（{@link IntegrationEventTopicProvider}, {@link IntegrationEventConsumer}）
 * 实现与业务逻辑的解耦，符合依赖倒置原则（DIP）。
 *
 * <p><b>装配时序（2.1-C6c #13，镜像 Kafka K3-followup#2）</b>：类级
 * {@code @ConditionalOnBean(IntegrationEventConsumer)} 只能看到「已处理」的自动配置注册的 bean；
 * 该 bean 由 {@code OrionJpaStarterAutoConfig} 装配。故须 {@code afterName} 声明晚于它
 * （字符串引用，不引入 starter-jpa 模块依赖）——否则字母序 {@code com.orion.eventbus.redis} &lt;
 * {@code com.orion.starter.jpa} 使本类条件先求值，消费组件静默缺席（生产静默不消费）。
 * 回归守卫：{@code StarterRedisBootIT}（starter-redis，全量自动发现）。
 */
@Slf4j
@AutoConfiguration(after = OrionEventBusRedisAutoConfig.class,
        afterName = "com.orion.starter.jpa.OrionJpaStarterAutoConfig")
@ConditionalOnBean(IntegrationEventConsumer.class)
@EnableScheduling
@RequiredArgsConstructor
public class RedisStreamConsumerAutoConfig {

    private final RedisStreamProperties properties;

    /**
     * P2-8 followup [P1]：消费侧反序列化器，持装配的 {@link EventJsonCodec}（含 registry/upgrader）。
     * listener / recovery 经它反序列化，不再走 static 工具内硬编码的 {@code new GsonEventJsonCodec()}。
     * （2.1-C6c #13 自 OrionEventBusRedisAutoConfig 迁入，实现原样。）
     */
    @Bean
    @ConditionalOnMissingBean
    public IntegrationEventDeserializer integrationEventDeserializer(EventJsonCodec codec) {
        return new IntegrationEventDeserializer(codec);
    }

    /**
     * 消费监听适配器（2.1-C6c #13 自 OrionEventBusRedisAutoConfig 迁入，实现原样；
     * {@code IntegrationEventConsumer} 条件由类级承接）。
     */
    @Bean
    public RedisStreamListener redisStreamListener(IntegrationEventConsumer eventConsumer,
                                                   StringRedisTemplate redisTemplate,
                                                   RedisStreamProperties properties,
                                                   ObjectProvider<IntegrationEventTypeResolver> typeResolverProvider,
                                                   IntegrationEventDeserializer deserializer) {
        return new RedisStreamListener(eventConsumer, redisTemplate, properties,
                typeResolverProvider.getIfAvailable(), deserializer);
    }

    /**
     * P0-7: DLQ 发布器（2.1-C6c #13 自 OrionEventBusRedisAutoConfig 迁入，实现原样——仅
     * recovery 消费链使用，纯发布方应用不再出现此 bean，验收登记兼容口径 C3）。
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
     * （2.1-C6c #13 自 OrionEventBusRedisAutoConfig 迁入，实现原样；{@code @EnableScheduling}
     * 随本类承载——模块内唯一 {@code @Scheduled} 即本调度器。）
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(IntegrationEventTopicProvider.class)
    @ConditionalOnProperty(prefix = "orion.redis.stream.recovery", name = "enabled",
            havingValue = "true", matchIfMissing = true)
    public RedisStreamPendingRecoveryScheduler redisStreamPendingRecoveryScheduler(
            StringRedisTemplate redisTemplate,
            IntegrationEventTopicProvider topicProvider,
            IntegrationEventConsumer eventConsumer,
            RedisStreamProperties properties,
            DeadLetterPublisher deadLetterPublisher,
            ObjectProvider<IntegrationEventTypeResolver> typeResolverProvider,
            IntegrationEventDeserializer deserializer) {
        return new RedisStreamPendingRecoveryScheduler(
                redisTemplate, topicProvider, eventConsumer, properties, deadLetterPublisher,
                typeResolverProvider.getIfAvailable(), deserializer);
    }

    @Bean(destroyMethod = "stop")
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
