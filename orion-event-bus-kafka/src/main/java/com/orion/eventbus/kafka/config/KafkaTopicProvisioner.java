package com.orion.eventbus.kafka.config;

import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.kafka.core.KafkaAdmin;

import java.util.Set;
import java.util.stream.Stream;

/**
 * K4 topic 自动创建：{@code orion.kafka.topic.auto-create=true} 时按 {@link IntegrationEventTopicProvider#getTopics()}
 * 构造业务 + DLT {@link NewTopic}，经 {@link KafkaAdmin#createOrModifyTopics} 显式创建（≠ broker
 * {@code auto.create.topics.enable}，ADR-0005 §2.6）。{@code autoCreate=false}（默认）时 no-op。
 *
 * <p>{@link SmartInitializingSingleton}：上下文刷新后（所有 singleton 就绪）再经 {@link ObjectProvider} 惰性解析
 * {@link KafkaAdmin}，避开同 {@code @Configuration} 内 {@code @ConditionalOnBean} 时序（K3 followup#2 同型坑）。
 * 业务 + DLT topic 同 {@code partitions}/{@code replicationFactor}（取 {@link KafkaEventBusProperties.Topic}）。
 */
public class KafkaTopicProvisioner implements SmartInitializingSingleton {

    private final ObjectProvider<KafkaAdmin> kafkaAdminProvider;
    private final IntegrationEventTopicProvider topicProvider;
    private final KafkaEventBusProperties properties;

    public KafkaTopicProvisioner(ObjectProvider<KafkaAdmin> kafkaAdminProvider,
                                 IntegrationEventTopicProvider topicProvider,
                                 KafkaEventBusProperties properties) {
        this.kafkaAdminProvider = kafkaAdminProvider;
        this.topicProvider = topicProvider;
        this.properties = properties;
    }

    @Override
    public void afterSingletonsInstantiated() {
        NewTopic[] topics = buildTopics();
        if (topics.length == 0) {
            return;
        }
        KafkaAdmin admin = kafkaAdminProvider.getIfAvailable();
        if (admin == null) {
            // defensive：autoCreate=true 但无 KafkaAdmin bean（不应发生--Orion/Boot admin 同 @ConditionalOnProperty 门控）
            return;
        }
        admin.createOrModifyTopics(topics);
    }

    /**
     * 构造业务 + DLT {@link NewTopic} 列表。{@code autoCreate=false} 或无 topic 时返回空数组。
     * 包私有以便单测直接断言命名/分区/副本（真 broker 创建由 {@code KafkaDltRecoveryIT} 验证）。
     */
    NewTopic[] buildTopics() {
        if (!properties.getTopic().isAutoCreate()) {
            return new NewTopic[0];
        }
        Set<String> topics = topicProvider.getTopics();
        if (topics == null) {
            return new NewTopic[0];
        }
        int partitions = properties.getTopic().getPartitions();
        short replicationFactor = (short) properties.getTopic().getReplicationFactor();
        return topics.stream()
                .filter(topic -> topic != null && !topic.isBlank())
                .distinct()
                .sorted()
                .flatMap(topic -> Stream.of(
                        new NewTopic(properties.buildTopic(topic), partitions, replicationFactor),
                        new NewTopic(properties.buildDltTopic(topic), partitions, replicationFactor)))
                .toArray(NewTopic[]::new);
    }
}
