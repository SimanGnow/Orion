package com.orion.eventbus.redis.config;

import com.orion.event.core.integration.IntegrationEventConsumer;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.event.core.registry.EventUpgraderFactory;
import com.orion.eventbus.redis.DeadLetterPublisher;
import com.orion.eventbus.redis.RedisEventBus;
import com.orion.eventbus.redis.RedisStreamListener;
import com.orion.eventbus.redis.RedisStreamPendingRecoveryScheduler;
import com.orion.eventbus.redis.RedisStreamService;
import com.orion.eventbus.redis.codec.GsonEventJsonCodec;
import com.orion.eventbus.redis.codec.IntegrationEventDeserializer;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Redis Stream 集成事件总线自动配置（P1-6 从 {@code OrionRedisAutoConfig} 摘出到独立总线模块）。
 * <p>仅承载 Redis Stream（发布 / 消费 / PEL 恢复 / DLQ）；不涉及 Redisson 锁，保证
 * 「仅引入 orion-event-bus-redis 不会注入 Redisson Bean」。
 */
@AutoConfiguration
// P1-7 review followup [P1]：显式声明在 starter-core 的 OrionAutoConfig 之前装配，使本模块的
// RedisEventBus（@ConditionalOnMissingBean(IntegrationEventBus)）先于 core 的 NoOpIntegrationEventBus
// fallback 注册。否则二者无明确 ordering，仅靠 autoconfig 排序的字母序巧合成立；core fallback 一旦抢先，
// RedisEventBus 会退让，业务方仅引 starter-redis 却拿到 NoOp（静默不发 Redis）。用 name 形式避免对
// starter-core 的反向编译依赖；starter-core 缺席时该约束自动忽略。
@AutoConfigureBefore(name = "com.orion.starter.autoconfigure.OrionAutoConfig")
@EnableScheduling
public class OrionEventBusRedisAutoConfig {

    /**
     * P1-6 review followup：显式注册 {@code RedisStreamProperties} 并标记 {@code @Primary}。
     * <p>这样 orion-redis 兼容壳可额外注册旧类型 {@code com.orion.redis.config.properties.RedisStreamProperties}
     * bean（其 {@code extends} 本类型）而<b>不会</b>让按新类型注入产生歧义——新类型注入命中本 primary bean，
     * 旧类型注入命中兼容壳的旧 bean。</p>
     */
    @Bean
    @Primary
    @ConditionalOnMissingBean
    @ConfigurationProperties(prefix = "orion.redis.stream")
    public RedisStreamProperties redisStreamProperties() {
        return new RedisStreamProperties();
    }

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
                                                   ObjectProvider<IntegrationEventTypeResolver> typeResolverProvider,
                                                   IntegrationEventDeserializer deserializer) {
        return new RedisStreamListener(eventConsumer, redisTemplate, properties,
                typeResolverProvider.getIfAvailable(), deserializer);
    }

    @Bean
    public RedisStreamService redisStreamService(StringRedisTemplate stringRedisTemplate) {
        return new RedisStreamService(stringRedisTemplate);
    }

    /**
     * P2-8：事件 JSON codec（event-bus-redis 自持 Gson）。注入 P2-5 升级器工厂 + P2-4 类型注册表（均可选，
     * 纯 redis 上下文无 starter-core 装配时按无升级处理）。
     */
    @Bean
    @ConditionalOnMissingBean
    public EventJsonCodec eventJsonCodec(ObjectProvider<EventUpgraderFactory> upgraderFactory,
                                         ObjectProvider<EventTypeRegistry> registry) {
        return new GsonEventJsonCodec(upgraderFactory.getIfAvailable(), registry.getIfAvailable());
    }

    /**
     * P2-8 followup [P1]：消费侧反序列化器，持装配的 {@link EventJsonCodec}（含 registry/upgrader）。
     * listener / recovery 经它反序列化，不再走 static 工具内硬编码的 {@code new GsonEventJsonCodec()}。
     */
    @Bean
    @ConditionalOnMissingBean
    public IntegrationEventDeserializer integrationEventDeserializer(EventJsonCodec codec) {
        return new IntegrationEventDeserializer(codec);
    }

    /**
     * P3-1b：注入 {@link ObjectProvider}<{@link com.orion.event.core.integration.TopicResolver}>——
     * 不在 auto-config 注册 fallback bean（避免 {@code @AutoConfigureBefore} 抢先 starter-core 装饰 resolver，
     * 验收⑦⑧）。无 starter-core 时 {@code getIfAvailable} 返回 null，{@code RedisEventBus} 惰性
     * {@code new DefaultTopicResolver()}（仅 api {@code @Subscribe}）作为对象级兜底。
     */
    @Bean
    @ConditionalOnMissingBean(com.orion.event.bus.IntegrationEventBus.class)
    public RedisEventBus redisEventBus(RedisStreamService redisStreamService,
                                       RedisStreamProperties properties,
                                       EventJsonCodec codec,
                                       ObjectProvider<com.orion.event.core.integration.TopicResolver> topicResolverProvider) {
        return new RedisEventBus(redisStreamService, properties, codec, topicResolverProvider);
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
            ObjectProvider<IntegrationEventTypeResolver> typeResolverProvider,
            IntegrationEventDeserializer deserializer) {
        return new RedisStreamPendingRecoveryScheduler(
                redisTemplate, topicProvider, eventConsumer, properties, deadLetterPublisher,
                typeResolverProvider.getIfAvailable(), deserializer);
    }
}
