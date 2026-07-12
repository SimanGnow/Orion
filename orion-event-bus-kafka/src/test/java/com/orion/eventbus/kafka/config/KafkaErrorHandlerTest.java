package com.orion.eventbus.kafka.config;

import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DefaultErrorHandler;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.function.BiFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 2.1-K4 error handler 装配单测。
 *
 * <p>验证 {@code KafkaConsumerAutoConfig} 构建的 DLT 目标解析器、{@link DefaultErrorHandler}（{@code commitRecovered=true}）、
 * DLT producer 配置一致性（review followup#3：{@code orion.kafka.*} 覆盖 -> 否则 {@code spring.kafka.*}，与 consumer 同集群）、
 * 配置 fail-fast（review followup#5 / #2#3：{@code maxAttempts<1} / {@code dltSuffix} 空白抛异常）。
 *
 * <p>重试次数（FixedBackOff off-by-one）、DLT payload/header 内容、offset 推进等 broker 语义由
 * {@code KafkaDltRecoveryIT}（Testcontainers 真 broker）权威验证--本测不 mock broker。DLT producer 配置经
 * {@code buildProducerProperties} 构造（构造期不连 broker）。
 */
class KafkaErrorHandlerTest {

    @Test
    void dltDestinationResolverAppendsDltSuffixToPhysicalTopic() {
        KafkaEventBusProperties properties = new KafkaEventBusProperties();
        properties.setTopicPrefix("orion.");
        // dltSuffix 默认 ".dlt"

        BiFunction<ConsumerRecord<?, ?>, Exception, TopicPartition> resolver =
                KafkaConsumerAutoConfig.dltDestinationResolver(properties);

        // record.topic() 是物理 topic（已含 topicPrefix）= "orion.orders"；DLT = 物理 + dltSuffix = "orion.orders.dlt"
        TopicPartition tp = resolver.apply(
                new ConsumerRecord<>("orion.orders", 2, 7L, "key", "value"),
                new RuntimeException("boom"));

        assertThat(tp.topic()).isEqualTo("orion.orders.dlt");
        assertThat(tp.partition()).isEqualTo(2);
    }

    @Test
    void buildErrorHandlerReturnsDefaultErrorHandlerWithCommitRecovered() throws Exception {
        DefaultErrorHandler handler = buildHandler(properties(5, 100, "orion-broker:9092", ".dlt"), "spring-broker:9092");

        assertThat(handler).isInstanceOf(DefaultErrorHandler.class);
        // commitRecovered 无 public 访问器（FailedRecordProcessor protected/private）；白盒反射断言
        // --MANUAL_IMMEDIATE + DLT 下 commitRecovered=false 会让已恢复 record 无限重投 DLT（IT 钉死）。
        assertThat(booleanField(handler, "commitRecovered")).isTrue();
    }

    @Test
    void dltProducerUsesOrionBootstrapWhenSet() {
        // review followup#3：orion.kafka.bootstrap-servers 覆盖 -> DLT producer 与 consumer 同集群（非 spring.kafka.*）
        Map<String, Object> config = KafkaConsumerAutoConfig.buildDltProducerConfig(
                springKafka("spring-broker:9092"), properties(5, 0, "orion-broker:9092", ".dlt"), null);

        assertThat(config)
                .containsEntry(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "orion-broker:9092")
                .containsEntry(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, org.apache.kafka.common.serialization.StringSerializer.class)
                .containsEntry(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, org.apache.kafka.common.serialization.StringSerializer.class);
    }

    @Test
    void dltProducerFallsBackToSpringBootstrapWhenOrionMissing() {
        // orion.kafka.bootstrap-servers 未设 -> DLT producer 回退 spring.kafka.*（与 consumer factory 同口径）
        Map<String, Object> config = KafkaConsumerAutoConfig.buildDltProducerConfig(
                springKafka("spring-broker:9092"), properties(5, 0, null, ".dlt"), null);

        // buildProducerProperties 可能以 List<String> 或 String 存 bootstrap，取 toString 含 spring 地址即可
        assertThat(String.valueOf(config.get(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG)))
                .contains("spring-broker:9092");
    }

    @Test
    void buildErrorHandlerFailsFastWhenMaxAttemptsBelowOne() {
        // review followup#5：maxAttempts<1 fail-fast（否则 FixedBackOff 静默成 1 次投递无重试）
        assertThatThrownBy(() -> buildHandler(properties(0, 0, "orion-broker:9092", ".dlt"), "spring-broker:9092"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("max-attempts");
    }

    @Test
    void buildErrorHandlerFailsFastWhenDltSuffixBlank() {
        // review followup#2#3：dltSuffix 空白 -> DLT 目标=原 topic -> 毒消息无限回灌，fail-fast
        assertThatThrownBy(() -> buildHandler(properties(5, 0, "orion-broker:9092", ""), "spring-broker:9092"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("dlt-suffix");
        assertThatThrownBy(() -> buildHandler(properties(5, 0, "orion-broker:9092", "   "), "spring-broker:9092"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("dlt-suffix");
    }

    @Test
    void buildErrorHandlerFailsFastWhenDltSuffixNull() {
        // review followup#3 Minor：dltSuffix=null 同样 fail-fast
        assertThatThrownBy(() -> buildHandler(properties(5, 0, "orion-broker:9092", null), "spring-broker:9092"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("dlt-suffix");
    }

    @Test
    void buildErrorHandlerFailsFastWhenRetryIntervalMsNegative() {
        // review followup#3 Minor：retryIntervalMs<0 fail-fast
        assertThatThrownBy(() -> buildHandler(properties(5, -1, "orion-broker:9092", ".dlt"), "spring-broker:9092"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("retry-interval-ms");
    }

    @Test
    void buildErrorHandlerFailsFastWhenDltMaxBlockMsNegative() {
        // review followup#5 Minor：dltMaxBlockMs<0 fail-fast（否则延迟到 DLT producer 创建时 Kafka 抛 ConfigException）
        KafkaEventBusProperties props = properties(5, 0, "orion-broker:9092", ".dlt");
        props.setDltMaxBlockMs(-1);
        assertThatThrownBy(() -> buildHandler(props, "spring-broker:9092"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("dlt-max-block-ms");
    }

    private static DefaultErrorHandler buildHandler(KafkaEventBusProperties properties, String springBootstrap) {
        KafkaTemplate<String, String> dltTemplate = new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(
                KafkaConsumerAutoConfig.buildDltProducerConfig(springKafka(springBootstrap), properties, null)));
        return KafkaConsumerAutoConfig.buildErrorHandler(dltTemplate, properties);
    }

    private static KafkaProperties springKafka(String bootstrap) {
        KafkaProperties springKafka = new KafkaProperties();
        springKafka.setBootstrapServers(java.util.List.of(bootstrap));
        return springKafka;
    }

    private static KafkaEventBusProperties properties(int maxAttempts, long retryIntervalMs, String bootstrap, String dltSuffix) {
        KafkaEventBusProperties properties = new KafkaEventBusProperties();
        properties.setMaxAttempts(maxAttempts);
        properties.setRetryIntervalMs(retryIntervalMs);
        properties.setDltSuffix(dltSuffix);
        if (bootstrap != null) {
            properties.setBootstrapServers(bootstrap);
        }
        return properties;
    }

    private static boolean booleanField(Object target, String name) throws Exception {
        Class<?> cls = target.getClass();
        while (cls != null) {
            try {
                Field f = cls.getDeclaredField(name);
                f.setAccessible(true);
                return f.getBoolean(target);
            } catch (NoSuchFieldException ignored) {
                cls = cls.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }
}
