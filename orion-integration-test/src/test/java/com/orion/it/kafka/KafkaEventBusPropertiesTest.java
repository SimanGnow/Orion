package com.orion.it.kafka;

import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2.1-K1 ⑤：{@code KafkaEventBusProperties} 绑定 {@code orion.kafka.*} 测试。
 *
 * <p>2.1-K1 review P2：用 {@link Binder} + {@link MockEnvironment} 直绑验证
 * {@code @ConfigurationProperties(prefix="orion.kafka")} 的 relaxed binding（kebab-case -> camelCase、嵌套 topic.*）
 * + 默认值，<b>不启 Spring TestContext</b>。原 {@code @SpringJUnitConfig} 版无 mock 却经 Boot test listener 触发
 * Mockito/Byte Buddy self-attach，沙箱内动态 agent 受限时 4 用例失败；本版零 context、零 mock，不依赖动态 agent 能力。
 */
@DisplayName("2.1-K1 KafkaEventBusProperties orion.kafka.* 绑定（Binder 直绑）")
class KafkaEventBusPropertiesTest {

    /** 按 orion.kafka 前缀直绑 properties（@Data JavaBean setter binding；未设字段保留字段初始值即默认值）。 */
    private static KafkaEventBusProperties bind(MockEnvironment env) {
        return Binder.get(env)
                .bind("orion.kafka", Bindable.of(KafkaEventBusProperties.class))
                .orElseGet(KafkaEventBusProperties::new);
    }

    @Test
    @DisplayName("顶层字段 relaxed binding 全量生效")
    void bindsTopLevelFields() {
        MockEnvironment env = new MockEnvironment();
        env.setProperty("orion.kafka.bootstrap-servers", "localhost:9092");
        env.setProperty("orion.kafka.consumer-group", "test-group");
        env.setProperty("orion.kafka.topic-prefix", "orion-");
        env.setProperty("orion.kafka.dlt-suffix", ".DLT");
        env.setProperty("orion.kafka.max-attempts", "7");
        env.setProperty("orion.kafka.retry-interval-ms", "1500");
        env.setProperty("orion.kafka.ack-mode", "MANUAL");

        KafkaEventBusProperties props = bind(env);

        assertThat(props.getBootstrapServers()).isEqualTo("localhost:9092");
        assertThat(props.getConsumerGroupOrDefault()).isEqualTo("test-group");
        assertThat(props.getTopicPrefix()).isEqualTo("orion-");
        assertThat(props.getDltSuffix()).isEqualTo(".DLT");
        assertThat(props.getMaxAttempts()).isEqualTo(7);
        assertThat(props.getRetryIntervalMs()).isEqualTo(1500);
        assertThat(props.getAckMode()).isEqualTo("MANUAL");
    }

    @Test
    @DisplayName("topic 创建策略字段（autoCreate/partitions/replicationFactor）绑定")
    void bindsTopicCreationStrategy() {
        MockEnvironment env = new MockEnvironment();
        env.setProperty("orion.kafka.topic.auto-create", "true");
        env.setProperty("orion.kafka.topic.partitions", "5");
        env.setProperty("orion.kafka.topic.replication-factor", "3");

        KafkaEventBusProperties props = bind(env);

        assertThat(props.getTopic().isAutoCreate()).isTrue();
        assertThat(props.getTopic().getPartitions()).isEqualTo(5);
        assertThat(props.getTopic().getReplicationFactor()).isEqualTo(3);
    }

    @Test
    @DisplayName("默认值：autoCreate=false / partitions=3 / replicationFactor=1 / maxAttempts=5 / ackMode=MANUAL_IMMEDIATE / dltSuffix=.dlt / topicPrefix=\"\" / consumerGroup=default-service")
    void defaultsWhenNotSet() {
        KafkaEventBusProperties defaults = new KafkaEventBusProperties();

        assertThat(defaults.getTopic().isAutoCreate()).isFalse();
        assertThat(defaults.getTopic().getPartitions()).isEqualTo(3);
        assertThat(defaults.getTopic().getReplicationFactor()).isEqualTo(1);
        assertThat(defaults.getMaxAttempts()).isEqualTo(5);
        assertThat(defaults.getRetryIntervalMs()).isZero();
        assertThat(defaults.getAckMode()).isEqualTo("MANUAL_IMMEDIATE");
        assertThat(defaults.getDltSuffix()).isEqualTo(".dlt");
        assertThat(defaults.getTopicPrefix()).isEqualTo("");
        assertThat(defaults.getConsumerGroupOrDefault()).isEqualTo("default-service");
    }

    @Test
    @DisplayName("buildTopic / buildDltTopic 拼接 topicPrefix + dltSuffix")
    void buildTopicAndDlt() {
        MockEnvironment env = new MockEnvironment();
        env.setProperty("orion.kafka.topic-prefix", "orion-");
        env.setProperty("orion.kafka.dlt-suffix", ".DLT");

        KafkaEventBusProperties props = bind(env);

        assertThat(props.buildTopic("orders")).isEqualTo("orion-orders");
        assertThat(props.buildDltTopic("orders")).isEqualTo("orion-orders.DLT");
    }
}
