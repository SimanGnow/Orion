package com.orion.eventbus.kafka.config;

import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.kafka.core.KafkaAdmin;

import java.util.Set;
import java.util.stream.Stream;

/**
 * K4 topic 自动创建：{@code orion.kafka.topic.auto-create=true} 时按 {@link IntegrationEventTopicProvider#getTopics()}
 * 构造业务 + DLT {@link NewTopic}，经 {@link KafkaAdmin#createOrModifyTopics} 显式创建（≠ broker
 * {@code auto.create.topics.enable}，ADR-0005 §2.6）。{@code autoCreate=false}（默认）或无 topicProvider 时 no-op。
 *
 * <p>{@link SmartInitializingSingleton}：上下文刷新后建 topic。业务 + DLT topic 同 {@code partitions}/{@code replicationFactor}
 * （取 {@link KafkaEventBusProperties.Topic}）。{@code topicProvider} 可空（publisher-only 无订阅列表 -> no-op）。
 *
 * <p>配置 fail-fast（review followup#5）：{@code partitions<1} / {@code replicationFactor∉[1,Short.MAX]} 抛
 * {@link IllegalArgumentException}，避免 {@code NewTopic} int->short 截断或 0 分区静默。
 */
public class KafkaTopicProvisioner implements SmartInitializingSingleton {

    private final KafkaAdmin kafkaAdmin;
    private final IntegrationEventTopicProvider topicProvider;
    private final KafkaEventBusProperties properties;

    public KafkaTopicProvisioner(KafkaAdmin kafkaAdmin,
                                 IntegrationEventTopicProvider topicProvider,
                                 KafkaEventBusProperties properties) {
        this.kafkaAdmin = kafkaAdmin;
        this.topicProvider = topicProvider;
        this.properties = properties;
    }

    @Override
    public void afterSingletonsInstantiated() {
        NewTopic[] topics = buildTopics();
        if (topics.length == 0) {
            return;
        }
        kafkaAdmin.createOrModifyTopics(topics);
    }

    /**
     * 构造业务 + DLT {@link NewTopic} 列表。{@code autoCreate=false} / 无 topicProvider / 无 topic 时返回空数组。
     * 包私有以便单测直接断言命名/分区/副本（真 broker 创建由 {@code KafkaTopicProvisionerIT} 验证）。
     */
    NewTopic[] buildTopics() {
        if (!properties.getTopic().isAutoCreate()) {
            return new NewTopic[0];
        }
        if (topicProvider == null) {
            return new NewTopic[0];
        }
        Set<String> topics = topicProvider.getTopics();
        if (topics == null) {
            return new NewTopic[0];
        }
        int partitions = properties.getTopic().getPartitions();
        int replicationFactor = properties.getTopic().getReplicationFactor();
        if (partitions < 1) {
            throw new IllegalArgumentException(
                    "orion.kafka.topic.partitions 必须 >= 1，实际=" + partitions);
        }
        if (replicationFactor < 1 || replicationFactor > Short.MAX_VALUE) {
            throw new IllegalArgumentException(
                    "orion.kafka.topic.replication-factor 必须 ∈ [1, " + Short.MAX_VALUE + "]，实际=" + replicationFactor);
        }
        short rf = (short) replicationFactor;
        return topics.stream()
                .filter(topic -> topic != null && !topic.isBlank())
                .distinct()
                .sorted()
                .flatMap(topic -> Stream.of(
                        new NewTopic(properties.buildTopic(topic), partitions, rf),
                        new NewTopic(properties.buildDltTopic(topic), partitions, rf)))
                .toArray(NewTopic[]::new);
    }
}
