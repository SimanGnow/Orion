package com.orion.eventbus.kafka.config;

import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventConsumer;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.eventbus.kafka.KafkaIntegrationEventListener;
import com.orion.eventbus.kafka.codec.KafkaIntegrationEventDeserializer;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

import java.util.Map;
import java.util.function.BiFunction;

/**
 * Kafka 消费侧自动配置（2.1-K3 typed decode / 手动 ACK / per-topic container；2.1-K4 重试 + DLT error handler）。
 *
 * <p>负责 typed decode、手动 ACK、per-topic container（K3）+ {@link DefaultErrorHandler} + {@link DeadLetterPublishingRecoverer}
 * 重试/死信闭环（K4）；topic 自动创建由 {@link KafkaTopicProvisioner} + {@code KafkaAdmin} 补（K4）。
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
            KafkaEventBusProperties properties,
            ObjectProvider<CommonErrorHandler> errorHandlerProvider) {
        // K4：error handler 仅在 KafkaTemplate 在场时装配（@ConditionalOnBean，见下）；缺席时 getIfAvailable()=null
        // -> registrar 不挂 error handler，容器回退 Spring Kafka 隐式默认（K3 IT 无 KafkaTemplate 路径）。
        return new KafkaConsumerEndpointRegistrar(
                consumerFactory, topicProvider, listener, properties, errorHandlerProvider.getIfAvailable());
    }

    /**
     * K4 失败语义闭环：{@link DefaultErrorHandler} + {@link DeadLetterPublishingRecoverer}（投死信 topic）
     * + {@link FixedBackOff}（读 {@code max-attempts}，对齐 redis {@code maxDeliveryCount=5}）。
     *
     * <p>{@code @ConditionalOnBean(KafkaTemplate.class)}：DLT recoverer 需 {@code KafkaTemplate} 投死信 topic；
     * K3 IT 仅 {@code @ImportAutoConfiguration(KafkaConsumerAutoConfig.class)} 不引 Boot KafkaAutoConfig -> 上下文无
     * KafkaTemplate -> 本 bean 跳过 -> K3 行为（隐式默认 error handler）不变。生产 starter-kafka（Boot 提供 KafkaTemplate）-> 生效。
     *
     * <p>{@code commitRecovered=true}：MANUAL_IMMEDIATE + listener-成功才-ack 下，已恢复（DLT）record 必须 commit
     * 推进 offset，否则无限重投 DLT（KafkaDltRecoveryIT 钉死）。
     */
    @Bean
    @ConditionalOnBean(KafkaTemplate.class)
    @ConditionalOnMissingBean(CommonErrorHandler.class)
    public CommonErrorHandler kafkaErrorHandler(
            KafkaTemplate<String, String> kafkaTemplate,
            KafkaEventBusProperties properties) {
        return buildErrorHandler(kafkaTemplate, properties);
    }

    /**
     * 构建 {@link DefaultErrorHandler}（DLT + 重试）。包私有以便单测直接断言装配（commitRecovered 等）；
     * broker 行为（重试次数 off-by-one / DLT 内容 / offset 推进）由 {@code KafkaDltRecoveryIT} 验证。
     */
    static DefaultErrorHandler buildErrorHandler(KafkaTemplate<String, String> kafkaTemplate, KafkaEventBusProperties properties) {
        DeadLetterPublishingRecoverer recoverer =
                new DeadLetterPublishingRecoverer(kafkaTemplate, dltDestinationResolver(properties));
        // FixedBackOff(interval, maxAttempts-1) -> 总投递次数 = maxAttempts（对齐 redis max-delivery-count）；
        // off-by-one 由 KafkaDltRecoveryIT 计数钉死，若实际 maxAttempts±1 则调 N 并记设计偏差。
        FixedBackOff backOff = new FixedBackOff(
                properties.getRetryIntervalMs(), Math.max(0, properties.getMaxAttempts() - 1));
        DefaultErrorHandler errorHandler = new DefaultErrorHandler(recoverer, backOff);
        // MANUAL_IMMEDIATE + DLT：已恢复 record 必须 commitRecovered 推进 offset，否则无限重投 DLT（IT 钉死）。
        errorHandler.setCommitRecovered(true);
        return errorHandler;
    }

    /**
     * DLT 目标解析：物理 topic（{@code record.topic()}，已含 {@code topicPrefix}）+ {@code dltSuffix}
     * = {@code {topicPrefix}{logical}{dltSuffix}} = {@code buildDltTopic(logical)}（对齐 redis {@code .dlq}）。
     * 分区沿用原 record 分区（同分区保序口径）。
     */
    static BiFunction<ConsumerRecord<?, ?>, Exception, TopicPartition> dltDestinationResolver(KafkaEventBusProperties properties) {
        String dltSuffix = properties.getDltSuffix();
        return (record, ex) -> new TopicPartition(record.topic() + dltSuffix, record.partition());
    }

    /**
     * K4 topic 自动创建的 {@link KafkaAdmin}（仅 {@code autoCreate=true} 装配）。
     * {@code @ConditionalOnMissingBean} 让 Boot {@code KafkaAutoConfiguration} 的 admin（生产，{@code spring.kafka.*}）优先；
     * Orion 的作 K4 IT（不引 Boot KafkaAutoConfig）兜底。bootstrap 解析镜像 consumer factory
     *（{@code orion.kafka.bootstrap-servers} 覆盖 -> 否则 {@code spring.kafka.*} 经 {@code buildAdminProperties}）。
     */
    @Bean
    @ConditionalOnProperty(prefix = "orion.kafka.topic", name = "auto-create", havingValue = "true")
    @ConditionalOnMissingBean(KafkaAdmin.class)
    public KafkaAdmin kafkaAdmin(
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

    /**
     * K4 topic provisoner：{@code autoCreate=true} 时上下文刷新后建业务 + DLT topic（见 {@link KafkaTopicProvisioner}）。
     * {@link ObjectProvider} 惰性解析 {@link KafkaAdmin}，避开同类 {@code @ConditionalOnBean} 时序（K3 followup#2 同型坑）。
     */
    @Bean
    @ConditionalOnProperty(prefix = "orion.kafka.topic", name = "auto-create", havingValue = "true")
    public KafkaTopicProvisioner kafkaTopicProvisioner(
            ObjectProvider<KafkaAdmin> kafkaAdminProvider,
            IntegrationEventTopicProvider topicProvider,
            KafkaEventBusProperties properties) {
        return new KafkaTopicProvisioner(kafkaAdminProvider, topicProvider, properties);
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
