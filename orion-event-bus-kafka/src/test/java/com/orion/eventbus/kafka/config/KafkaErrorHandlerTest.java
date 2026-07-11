package com.orion.eventbus.kafka.config;

import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DefaultErrorHandler;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.function.BiFunction;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2.1-K4 error handler 装配单测。
 *
 * <p>验证 {@code KafkaConsumerAutoConfig} 构建的 DLT 目标解析器与 {@link DefaultErrorHandler}：
 * DLT topic 命名契约（物理 topic + dltSuffix，对齐 redis {@code .dlq}）+ {@code commitRecovered=true}
 * （MANUAL_IMMEDIATE + DLT 下必须 true，否则已恢复 record 无限重投 DLT）。
 *
 * <p>重试次数（FixedBackOff off-by-one）、DLT payload/header 内容、offset 推进等 broker 语义由
 * {@code KafkaDltRecoveryIT}（Testcontainers 真 broker）权威验证--本测不 mock broker。
 * {@code KafkaTemplate} 用真 {@code DefaultKafkaProducerFactory} 构造（构造期不连 broker；
 * {@code DeadLetterPublishingRecoverer} 仅在 accept() 恢复时才用 template）。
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
        KafkaEventBusProperties properties = new KafkaEventBusProperties();
        properties.setMaxAttempts(5);
        properties.setRetryIntervalMs(100);
        KafkaTemplate<String, String> template = new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(
                Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:9092",
                        ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                        ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class)));

        DefaultErrorHandler handler = KafkaConsumerAutoConfig.buildErrorHandler(template, properties);

        assertThat(handler).isInstanceOf(DefaultErrorHandler.class);
        // commitRecovered 无 public 访问器（FailedRecordProcessor protected/private）；白盒反射断言
        // --MANUAL_IMMEDIATE + DLT 下 commitRecovered=false 会让已恢复 record 无限重投 DLT（IT 钉死）。
        assertThat(booleanField(handler, "commitRecovered")).isTrue();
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
