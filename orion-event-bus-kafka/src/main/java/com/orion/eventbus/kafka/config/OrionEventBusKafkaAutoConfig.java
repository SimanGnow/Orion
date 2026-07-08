package com.orion.eventbus.kafka.config;

import com.orion.event.bus.IntegrationEventBus;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.TopicResolver;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.event.core.registry.EventUpgraderFactory;
import com.orion.eventbus.kafka.KafkaEventBus;
import com.orion.eventbus.kafka.codec.GsonEventJsonCodec;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.core.KafkaTemplate;

/**
 * Kafka 集成事件总线自动配置（2.1-K2 发布路径装配骨架）。
 *
 * <p>仅装配发布侧 bean（{@link KafkaEventBus} + 自持 {@link GsonEventJsonCodec} + {@link KafkaEventBusProperties}）。
 * <b>K5 补全条件装配</b>：{@code @AutoConfigureBefore(name="com.orion.starter.autoconfigure.OrionAutoConfig")}
 * 抢先 NoOp fallback、{@code @PostConstruct} 双 starter（redis+kafka）fail-fast 守卫、
 * {@code META-INF/spring/...AutoConfiguration.imports} 自动注册、{@code KafkaConsumerAutoConfig}（消费侧）。
 *
 * <p>{@link KafkaEventBus} 用 {@code ObjectProvider<TopicResolver>} 惰性兜底（不在本 auto-config 注册 fallback
 * resolver bean，避免 {@code @AutoConfigureBefore} 抢先 starter-core 装饰 resolver，镜像 redis）。
 */
@AutoConfiguration
@EnableConfigurationProperties(KafkaEventBusProperties.class)
public class OrionEventBusKafkaAutoConfig {

    /**
     * 事件 JSON codec（Kafka adapter 自持 Gson，ADR-0005 §2.3）。注入 P2-5 升级器工厂 + P2-4 类型注册表
     * （均可选，纯 kafka 上下文无 starter-core 装配时按无升级处理）。
     */
    @Bean
    @ConditionalOnMissingBean
    public EventJsonCodec eventJsonCodec(ObjectProvider<EventUpgraderFactory> upgraderFactory,
                                         ObjectProvider<EventTypeRegistry> registry) {
        return new GsonEventJsonCodec(upgraderFactory.getIfAvailable(), registry.getIfAvailable());
    }

    /**
     * Kafka 集成事件发布器。{@code @ConditionalOnMissingBean(IntegrationEventBus.class)} 让位业务自定义总线；
     * K5 补 {@code @AutoConfigureBefore(OrionAutoConfig)} 抢先 starter-core 的 {@code NoOpIntegrationEventBus} 兜底
     * （K5 双 starter 守卫保证 redis 不在场，唯一竞争者为 NoOp）。
     */
    @Bean
    @ConditionalOnMissingBean(IntegrationEventBus.class)
    public KafkaEventBus kafkaEventBus(KafkaTemplate<String, String> kafkaTemplate,
                                       KafkaEventBusProperties properties,
                                       EventJsonCodec codec,
                                       ObjectProvider<TopicResolver> topicResolverProvider) {
        return new KafkaEventBus(kafkaTemplate, properties, codec, topicResolverProvider);
    }
}
