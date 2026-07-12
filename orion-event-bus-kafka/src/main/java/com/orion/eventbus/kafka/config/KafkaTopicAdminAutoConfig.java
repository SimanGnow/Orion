package com.orion.eventbus.kafka.config;

import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.core.KafkaAdmin;

import java.util.Map;

/**
 * K4 topic 自动创建自动配置（独立于消费翼，2.1-K4 review followup#1）。
 *
 * <p><b>不挂</b> {@code @ConditionalOnBean(IntegrationEventConsumer)}--publisher-only 模式（K5，无 consumer）下
 * {@code auto-create=true} 亦须生效（KafkaAdmin + provisioner 装配）。仅 {@code @ConditionalOnProperty auto-create=true}
 * 门控（默认 false，保守）。provisioner 经 {@link ObjectProvider} 取 {@link IntegrationEventTopicProvider}，缺省（publisher-only
 * 无订阅 topic 列表）no-op。
 *
 * <p><b>单 KafkaAdmin 策略（review followup#2#4）</b>：{@code @AutoConfiguration(beforeName = KafkaAutoConfiguration)}
 * 声明早于 Boot {@code KafkaAutoConfiguration}，{@code orionKafkaAdmin} 加 {@code @ConditionalOnMissingBean(KafkaAdmin.class)}--
 * Orion admin 先注册，Boot 的 {@code kafkaAdmin}（亦 {@code @ConditionalOnMissingBean(KafkaAdmin.class)}）见之即跳过，
 * 全局单 KafkaAdmin bean（Orion 的，{@code orion.kafka.*||spring.kafka.*}）。用户自定义 {@code KafkaAdmin} 则 Orion/Boot 均退让。
 * bootstrap 镜像 consumer factory，确保 topic 建在 consumer 所在集群（followup#3）。provisioner 按类型注入单 bean（无歧义）。
 */
@AutoConfiguration(beforeName = "org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration")
@ConditionalOnProperty(prefix = "orion.kafka.topic", name = "auto-create", havingValue = "true")
@EnableConfigurationProperties({KafkaEventBusProperties.class, KafkaProperties.class})
public class KafkaTopicAdminAutoConfig {

    @Bean("orionKafkaAdmin")
    @ConditionalOnMissingBean(KafkaAdmin.class)
    public KafkaAdmin orionKafkaAdmin(
            KafkaEventBusProperties properties,
            KafkaProperties springKafkaProperties,
            ObjectProvider<SslBundles> sslBundles) {
        Map<String, Object> adminProperties =
                springKafkaProperties.buildAdminProperties(sslBundles.getIfAvailable());
        if (properties.getBootstrapServers() != null && !properties.getBootstrapServers().isBlank()) {
            adminProperties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, properties.getBootstrapServers());
        }
        return new KafkaAdmin(adminProperties);
    }

    @Bean
    @ConditionalOnMissingBean
    public KafkaTopicProvisioner kafkaTopicProvisioner(
            KafkaAdmin kafkaAdmin,
            ObjectProvider<IntegrationEventTopicProvider> topicProvider,
            KafkaEventBusProperties properties) {
        return new KafkaTopicProvisioner(kafkaAdmin, topicProvider.getIfAvailable(), properties);
    }
}
