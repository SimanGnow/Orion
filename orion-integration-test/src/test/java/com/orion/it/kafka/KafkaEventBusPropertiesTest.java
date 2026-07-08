package com.orion.it.kafka;

import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2.1-K1 ⑤：{@code KafkaEventBusProperties} 绑定 {@code orion.kafka.*} 切片测试。
 *
 * <p>验证 {@code @ConfigurationProperties(prefix="orion.kafka")} relaxed binding（kebab-case -> camelCase、
 * 嵌套 {@code topic.*}）+ 默认值（含 topic 创建策略字段 {@code autoCreate}/{@code partitions}/{@code replicationFactor}）。
 * 不启 Testcontainers / 全量 Spring Boot scan--{@code @SpringJUnitConfig} 最小 context 仅注册 properties bean。
 */
@SpringJUnitConfig(KafkaEventBusPropertiesTest.TestConfig.class)
@TestPropertySource(properties = {
        "orion.kafka.bootstrap-servers=localhost:9092",
        "orion.kafka.consumer-group=test-group",
        "orion.kafka.topic-prefix=orion-",
        "orion.kafka.dlt-suffix=.DLT",
        "orion.kafka.max-attempts=7",
        "orion.kafka.ack-mode=MANUAL",
        // topic 创建策略字段取非默认值，以证明 binding 真实生效（非回退默认）
        "orion.kafka.topic.auto-create=true",
        "orion.kafka.topic.partitions=5",
        "orion.kafka.topic.replication-factor=3"
})
@DisplayName("2.1-K1 KafkaEventBusProperties orion.kafka.* 绑定")
class KafkaEventBusPropertiesTest {

    @Configuration
    @EnableConfigurationProperties(KafkaEventBusProperties.class)
    static class TestConfig {
    }

    @Autowired
    private KafkaEventBusProperties properties;

    @Test
    @DisplayName("顶层字段 relaxed binding 全量生效")
    void bindsTopLevelFields() {
        assertThat(properties.getBootstrapServers()).isEqualTo("localhost:9092");
        assertThat(properties.getConsumerGroupOrDefault()).isEqualTo("test-group");
        assertThat(properties.getTopicPrefix()).isEqualTo("orion-");
        assertThat(properties.getDltSuffix()).isEqualTo(".DLT");
        assertThat(properties.getMaxAttempts()).isEqualTo(7);
        assertThat(properties.getAckMode()).isEqualTo("MANUAL");
    }

    @Test
    @DisplayName("topic 创建策略字段（autoCreate/partitions/replicationFactor）绑定")
    void bindsTopicCreationStrategy() {
        KafkaEventBusProperties.Topic topic = properties.getTopic();
        assertThat(topic.isAutoCreate()).isTrue();
        assertThat(topic.getPartitions()).isEqualTo(5);
        assertThat(topic.getReplicationFactor()).isEqualTo(3);
    }

    @Test
    @DisplayName("默认值：autoCreate=false / partitions=3 / replicationFactor=1 / maxAttempts=5 / ackMode=MANUAL_IMMEDIATE / dltSuffix=.dlt / consumerGroup=default-service")
    void defaultsWhenNotSet() {
        KafkaEventBusProperties defaults = new KafkaEventBusProperties();
        assertThat(defaults.getTopic().isAutoCreate()).isFalse();
        assertThat(defaults.getTopic().getPartitions()).isEqualTo(3);
        assertThat(defaults.getTopic().getReplicationFactor()).isEqualTo(1);
        assertThat(defaults.getMaxAttempts()).isEqualTo(5);
        assertThat(defaults.getAckMode()).isEqualTo("MANUAL_IMMEDIATE");
        assertThat(defaults.getDltSuffix()).isEqualTo(".dlt");
        assertThat(defaults.getTopicPrefix()).isEqualTo("");
        assertThat(defaults.getConsumerGroupOrDefault()).isEqualTo("default-service");
    }

    @Test
    @DisplayName("buildTopic / buildDltTopic 拼接 topicPrefix + dltSuffix")
    void buildTopicAndDlt() {
        assertThat(properties.buildTopic("orders")).isEqualTo("orion-orders");
        assertThat(properties.buildDltTopic("orders")).isEqualTo("orion-orders.DLT");
    }
}
