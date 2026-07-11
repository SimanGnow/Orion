package com.orion.eventbus.kafka.config;

import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventConsumer;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.eventbus.kafka.KafkaIntegrationEventListener;
import com.orion.eventbus.kafka.codec.KafkaIntegrationEventDeserializer;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;

import java.util.Map;

/**
 * Kafka 消费侧自动配置（2.1-K3）。
 *
 * <p>仅负责 typed decode、手动 ACK 与 per-topic container；重试、DLT 和 topic admin 由 K4 补齐。
 *
 * <p><b>装配时序（followup#2）</b>：类级 {@code @ConditionalOnBean(IntegrationEventConsumer)} 只能看到「已处理」的
 * bean 定义，而生产 {@code IntegrationEventConsumer}（{@code IntegrationEventHandlerInvoker}）由 starter-jpa 的
 * {@code OrionJpaStarterAutoConfig} 装配。故须 {@code afterName} 声明晚于它（字符串引用，不引入 starter-jpa 模块依赖）——
 * 否则 K5 经 imports 同时注册两 auto-config 时，本类按 FQCN 字母序先于 starter-jpa 求值，条件不满足，
 * 应用正常启动但消费翼整体静默跳过。{@code OrionEventBusKafkaAutoConfig} 保留在 after 中以复用其 codec。
 */
@AutoConfiguration(
        after = OrionEventBusKafkaAutoConfig.class,
        afterName = "com.orion.starter.jpa.OrionJpaStarterAutoConfig")
@ConditionalOnBean(IntegrationEventConsumer.class)
@EnableConfigurationProperties({KafkaEventBusProperties.class, KafkaProperties.class})
public class KafkaConsumerAutoConfig {

    @Bean("orionKafkaConsumerFactory")
    @ConditionalOnMissingBean(name = "orionKafkaConsumerFactory")
    public ConsumerFactory<String, String> kafkaConsumerFactory(
            KafkaEventBusProperties properties,
            KafkaProperties springKafkaProperties,
            Environment environment,
            ObjectProvider<SslBundles> sslBundles) {
        // SslBundles 经 ObjectProvider 透传（镜像 Boot KafkaAutoConfiguration）：传 null 时
        // spring.kafka.ssl.bundle / spring.kafka.consumer.ssl.bundle 会在 Ssl.buildProperties 处 NPE（Boot 3.3.6 无 null 防护）。
        Map<String, Object> consumerProperties =
                springKafkaProperties.buildConsumerProperties(sslBundles.getIfAvailable());
        if (properties.getBootstrapServers() != null && !properties.getBootstrapServers().isBlank()) {
            consumerProperties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, properties.getBootstrapServers());
        }
        consumerProperties.put(
                ConsumerConfig.GROUP_ID_CONFIG,
                resolveConsumerGroup(properties, springKafkaProperties, environment));
        consumerProperties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        consumerProperties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        consumerProperties.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        consumerProperties.put(ConsumerConfig.ALLOW_AUTO_CREATE_TOPICS_CONFIG, false);
        applyAutoOffsetReset(consumerProperties, properties);
        return new DefaultKafkaConsumerFactory<>(consumerProperties);
    }

    @Bean
    @ConditionalOnMissingBean
    public KafkaIntegrationEventDeserializer kafkaIntegrationEventDeserializer(
            EventJsonCodec codec,
            KafkaEventBusProperties properties) {
        return new KafkaIntegrationEventDeserializer(codec, properties.getTopicPrefix());
    }

    @Bean
    @ConditionalOnMissingBean
    public KafkaIntegrationEventListener kafkaIntegrationEventListener(
            IntegrationEventConsumer eventConsumer,
            ObjectProvider<IntegrationEventTypeResolver> typeResolver,
            KafkaIntegrationEventDeserializer deserializer) {
        return new KafkaIntegrationEventListener(
                eventConsumer,
                typeResolver.getIfAvailable(),
                deserializer);
    }

    @Bean
    @ConditionalOnMissingBean
    public KafkaConsumerEndpointRegistrar kafkaConsumerEndpointRegistrar(
            @Qualifier("orionKafkaConsumerFactory") ConsumerFactory<String, String> consumerFactory,
            IntegrationEventTopicProvider topicProvider,
            KafkaIntegrationEventListener listener,
            KafkaEventBusProperties properties) {
        return new KafkaConsumerEndpointRegistrar(consumerFactory, topicProvider, listener, properties);
    }

    private static String resolveConsumerGroup(
            KafkaEventBusProperties properties,
            KafkaProperties springKafkaProperties,
            Environment environment) {
        if (properties.getConsumerGroup() != null && !properties.getConsumerGroup().isBlank()) {
            return properties.getConsumerGroup();
        }
        if (springKafkaProperties.getConsumer().getGroupId() != null
                && !springKafkaProperties.getConsumer().getGroupId().isBlank()) {
            return springKafkaProperties.getConsumer().getGroupId();
        }
        return environment.getProperty("spring.application.name", properties.getConsumerGroupOrDefault());
    }

    /**
     * auto.offset.reset 优先级：显式 {@code orion.kafka.auto-offset-reset} 覆盖 → 否则尊重业务
     * {@code spring.kafka.consumer.auto-offset-reset}（{@code buildConsumerProperties} 已拷入）→ 二者皆缺省时兜底
     * {@code earliest}。缺省 earliest 保证 K2 已发布到新消费组时不漏历史事件，但与 Redis 新组从 latest 起
     * 语义不同（P2 review followup：原硬编码 earliest 会静默吞掉用户 =latest 配置）。
     */
    private static void applyAutoOffsetReset(
            Map<String, Object> consumerProperties, KafkaEventBusProperties properties) {
        String configured = properties.getAutoOffsetReset();
        if (configured != null && !configured.isBlank()) {
            consumerProperties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, configured.trim());
            return;
        }
        consumerProperties.putIfAbsent(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
    }
}
