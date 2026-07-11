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
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;

import java.util.Map;

/**
 * Kafka 消费侧自动配置（2.1-K3）。
 *
 * <p>仅负责 typed decode、手动 ACK 与 per-topic container；重试、DLT 和 topic admin 由 K4 补齐。
 */
@AutoConfiguration(after = OrionEventBusKafkaAutoConfig.class)
@ConditionalOnBean(IntegrationEventConsumer.class)
@EnableConfigurationProperties({KafkaEventBusProperties.class, KafkaProperties.class})
public class KafkaConsumerAutoConfig {

    @Bean("orionKafkaConsumerFactory")
    @ConditionalOnMissingBean(name = "orionKafkaConsumerFactory")
    public ConsumerFactory<String, String> kafkaConsumerFactory(
            KafkaEventBusProperties properties,
            KafkaProperties springKafkaProperties,
            Environment environment) {
        Map<String, Object> consumerProperties = springKafkaProperties.buildConsumerProperties(null);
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
        consumerProperties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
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
}
