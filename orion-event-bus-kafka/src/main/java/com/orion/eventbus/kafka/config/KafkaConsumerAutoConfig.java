package com.orion.eventbus.kafka.config;

import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.event.core.receive.ReceivedEventConsumer;
import com.orion.eventbus.kafka.KafkaIntegrationEventListener;
import com.orion.eventbus.kafka.codec.KafkaIntegrationEventDeserializer;
import com.orion.eventbus.kafka.codec.KafkaReceivedEventDeserializer;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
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
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

import java.time.Duration;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * Kafka 消费侧自动配置（2.1-K3 typed decode / 手动 ACK / per-topic container；2.1-K4 重试 + DLT error handler）。
 *
 * <p>负责 typed decode、手动 ACK、per-topic container（K3）+ {@link DefaultErrorHandler} + {@link DeadLetterPublishingRecoverer}
 * 重试/死信闭环（K4）。topic 自动创建独立于消费翼，由 {@link KafkaTopicAdminAutoConfig}（不挂 consumer 门控）装配（review followup#1）。
 *
 * <p><b>装配时序（followup#2）</b>：类级 {@code @ConditionalOnBean(ReceivedEventConsumer)} 只能看到「已处理」的
 * bean 定义，而生产 {@code ReceivedEventConsumer}（{@code ReceivedEventHandlerInvoker}）由 starter-jpa 的
 * {@code OrionJpaStarterAutoConfig} 装配。故须 {@code afterName} 声明晚于它（字符串引用，不引入 starter-jpa 模块依赖）——
 * 否则 K5 经 imports 同时注册两 auto-config 时，本类按 FQCN 字母序先于 starter-jpa 求值，条件不满足，
 * 应用正常启动但消费翼整体静默跳过。{@code OrionEventBusKafkaAutoConfig} 保留在 after 中以复用其 codec。
 *
 * <p><b>error handler 门控（review followup#2）</b>：{@code @ConditionalOnProperty(orion.kafka.dlt-enabled, matchIfMissing=true)}
 * 非 {@code @ConditionalOnBean(KafkaTemplate)}--DLT producer 自建（{@link KafkaDltProducerHolder}，{@code orion.kafka.*||spring.kafka.*}），
 * 不依赖外部 KafkaTemplate bean，消 auto-config 排序时序（KafkaTemplate 缺场不致 error handler 静默跳过）。{@code dlt-enabled=false}
 * 回退 Spring Kafka 隐式默认（K3 行为，K3 IT 显式置 false）。
 */
@AutoConfiguration(
        after = OrionEventBusKafkaAutoConfig.class,
        afterName = "com.orion.starter.jpa.OrionJpaStarterAutoConfig")
@ConditionalOnBean(ReceivedEventConsumer.class)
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
    public KafkaReceivedEventDeserializer kafkaReceivedEventDeserializer(
            EventJsonCodec codec,
            KafkaEventBusProperties properties,
            KafkaIntegrationEventDeserializer legacyDeserializer) {
        return new KafkaReceivedEventDeserializer(codec, properties, legacyDeserializer);
    }

    @Bean
    @ConditionalOnMissingBean
    public KafkaIntegrationEventListener kafkaIntegrationEventListener(
            ReceivedEventConsumer eventConsumer,
            ObjectProvider<IntegrationEventTypeResolver> typeResolver,
            KafkaReceivedEventDeserializer deserializer) {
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
        // K4：error handler 由 dlt-enabled（默认 true）门控装配；dlt-enabled=false 时 getIfAvailable()=null
        // -> registrar 不挂 error handler，容器回退 Spring Kafka 隐式默认（K3 行为）。
        return new KafkaConsumerEndpointRegistrar(
                consumerFactory, topicProvider, listener, properties, errorHandlerProvider.getIfAvailable());
    }

    /**
     * K4 失败语义闭环：{@link DefaultErrorHandler} + {@link DeadLetterPublishingRecoverer}（投死信 topic）
     * + {@link FixedBackOff}（读 {@code max-attempts}，对齐 redis {@code maxDeliveryCount=5}）。
     *
     * <p>{@code @ConditionalOnProperty(orion.kafka.dlt-enabled, matchIfMissing=true)}（review followup#2）：DLT producer
     * 经 {@link KafkaDltProducerHolder}（Spring 管理，不依赖外部 KafkaTemplate），故无 auto-config 排序时序。
     * {@code dlt-enabled=false} 跳过本 bean -> 回退 Spring Kafka 隐式默认（K3 IT 显式置 false 保留 K3 行为）。
     *
     * <p>{@code commitRecovered=true}：MANUAL_IMMEDIATE + listener-成功才-ack 下，已恢复（DLT）record 必须 commit
     * 推进 offset，否则无限重投 DLT（KafkaDltRecoveryIT 钉死）。
     */
    @Bean
    @ConditionalOnProperty(prefix = "orion.kafka", name = "dlt-enabled", matchIfMissing = true)
    @ConditionalOnMissingBean(CommonErrorHandler.class)
    public CommonErrorHandler kafkaErrorHandler(
            @Qualifier("orionDltProducerHolder") KafkaDltProducerHolder dltProducerHolder,
            KafkaEventBusProperties properties) {
        return buildErrorHandler(dltProducerHolder.getKafkaTemplate(), properties);
    }

    /**
     * DLT 死信 producer 生命周期 holder（review followup#3#1：不暴露 {@code DefaultKafkaProducerFactory}/{@code KafkaTemplate}
     * bean 类型，避免 Boot {@code @ConditionalOnMissingBean(ProducerFactory/KafkaTemplate)} 退让主链路 bean 致
     * {@code KafkaEventBus} 错用 DLT template 丢失 Boot customizer/converter/事务/observation）。内部持 producer factory
     * + template，{@link KafkaDltProducerHolder#destroy()} 关 producer（context close 释放线程/连接，followup#2#2）。
     * bootstrap 镜像 consumer factory（{@code orion.kafka.*||spring.kafka.*}），保证 DLT 投到 consumer 所在集群。
     */
    @Bean("orionDltProducerHolder")
    @ConditionalOnProperty(prefix = "orion.kafka", name = "dlt-enabled", matchIfMissing = true)
    public KafkaDltProducerHolder orionDltProducerHolder(
            KafkaProperties springKafkaProperties,
            KafkaEventBusProperties properties,
            ObjectProvider<SslBundles> sslBundles) {
        return new KafkaDltProducerHolder(
                buildDltProducerConfig(springKafkaProperties, properties, sslBundles.getIfAvailable()));
    }

    /**
     * 构建 {@link DefaultErrorHandler}（DLT + 重试）。包私有以便单测直接断言装配（commitRecovered 等）；
     * broker 行为（重试次数 off-by-one / DLT 内容 / offset 推进）由 {@code KafkaDltRecoveryIT} 验证。
     *
     * <p>配置 fail-fast（review followup#5 / #2#3）：{@code maxAttempts<1} / {@code retryIntervalMs<0} / {@code dltSuffix}
     * 空白（DLT 目标=原 topic 致毒消息无限回灌）抛 {@link IllegalArgumentException}。
     */
    public static DefaultErrorHandler buildErrorHandler(
            KafkaTemplate<String, String> dltKafkaTemplate,
            KafkaEventBusProperties properties) {
        int maxAttempts = properties.getMaxAttempts();
        long retryIntervalMs = properties.getRetryIntervalMs();
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("orion.kafka.max-attempts 必须 >= 1，实际=" + maxAttempts);
        }
        if (retryIntervalMs < 0) {
            throw new IllegalArgumentException("orion.kafka.retry-interval-ms 必须 >= 0，实际=" + retryIntervalMs);
        }
        if (properties.getDltSuffix() == null || properties.getDltSuffix().isBlank()) {
            throw new IllegalArgumentException(
                    "orion.kafka.dlt-suffix 不得为空白--空白时 DLT 目标=原 topic，毒消息无限回灌");
        }
        if (properties.getDltMaxBlockMs() < 0) {
            throw new IllegalArgumentException(
                    "orion.kafka.dlt-max-block-ms 必须 >= 0，实际=" + properties.getDltMaxBlockMs());
        }
        DeadLetterPublishingRecoverer recoverer =
                new DeadLetterPublishingRecoverer(dltKafkaTemplate, dltDestinationResolver(properties));
        // review followup#4：固定异常 header 契约（保留 dlt-exception-fqcn/message/stacktrace）。
        recoverer.setRetainExceptionHeader(true);
        // review followup#3（DLT 发送失败安全）：等待发送结果 + 失败抛异常 -> error handler 重试、原 offset 不提交（record 不丢）。
        recoverer.setFailIfSendResultIsError(true);
        recoverer.setWaitForSendResultTimeout(Duration.ofSeconds(5));
        // FixedBackOff(interval, maxAttempts-1) -> 总投递次数 = maxAttempts（对齐 redis max-delivery-count，KafkaDltRecoveryIT 计数钉死）。
        FixedBackOff backOff = new FixedBackOff(retryIntervalMs, maxAttempts - 1);
        DefaultErrorHandler errorHandler = new DefaultErrorHandler(recoverer, backOff);
        // MANUAL_IMMEDIATE + DLT：已恢复 record 必须 commitRecovered 推进 offset，否则无限重投 DLT（IT 钉死）。
        errorHandler.setCommitRecovered(true);
        // review followup#3（DLT 发送失败安全）：DLT 发送失败（如 DLT topic 缺失）时重置重试状态、重投 record
        //（不静默吞 -> 原 offset 不提交、record 不丢）。
        errorHandler.setResetStateOnRecoveryFailure(true);
        return errorHandler;
    }

    /**
     * DLT producer 配置（review followup#3）：{@code orion.kafka.bootstrap-servers} 覆盖 -> 否则 {@code spring.kafka.*}
     *（镜像 consumer factory），+ {@link StringSerializer}。包私有以便单测断言 bootstrap 一致性。
     */
    static Map<String, Object> buildDltProducerConfig(
            KafkaProperties springKafkaProperties,
            KafkaEventBusProperties properties,
            SslBundles sslBundles) {
        Map<String, Object> producerProperties =
                springKafkaProperties.buildProducerProperties(sslBundles);
        if (properties.getBootstrapServers() != null && !properties.getBootstrapServers().isBlank()) {
            producerProperties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, properties.getBootstrapServers());
        }
        producerProperties.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        producerProperties.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        // review followup#4：max.block.ms 直接设（非依赖 spring.kafka.producer.max-block-ms 绑定）--DLT 发送到缺失
        // topic 时 send() 的 metadata 阻塞受此控，使失败路径确定（IT 置小值，生产默认 10s）。
        producerProperties.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, properties.getDltMaxBlockMs());
        return producerProperties;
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
