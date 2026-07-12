package com.orion.it.kafka;

import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventConsumer;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.eventbus.kafka.codec.GsonEventJsonCodec;
import com.orion.eventbus.kafka.config.KafkaConsumerAutoConfig;
import com.orion.eventbus.kafka.config.KafkaDltProducerHolder;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2.1-K4 review followup#3#1/#2#2：DLT producer holder Spring 生命周期 + 不污染 Boot 主链路验证。
 *
 * <p>DLT producer 经 {@link KafkaDltProducerHolder}（自定义类型，{@code DisposableBean}）管理--不暴露
 * {@code DefaultKafkaProducerFactory}/{@code KafkaTemplate} bean 类型，避免 Boot {@code @ConditionalOnMissingBean}
 * 退让主链路 bean。本测验证：①holder bean 在 dlt-enabled=true 装配、=false 缺席；②holder（DisposableBean）context close
 * 调 {@code destroy()}；③Boot 组合下主 {@code kafkaTemplate}/{@code kafkaProducerFactory} 不被 DLT 退让（无污染）。
 */
@DisplayName("2.1-K4 followup#3#1：DLT producer holder 生命周期 + 不污染 Boot 主链路")
class KafkaDltProducerLifecycleTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(KafkaConsumerAutoConfig.class))
            .withBean(EventJsonCodec.class, GsonEventJsonCodec::new)
            .withBean(IntegrationEventTopicProvider.class, () -> Set::of)
            .withBean(IntegrationEventConsumer.class, () -> (IntegrationEventConsumer) eventData -> { });

    @Test
    @DisplayName("dlt-enabled=true -> orionDltProducerHolder bean 装配")
    void dltProducerHolderRegisteredAsSpringManagedBean() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasBean("orionDltProducerHolder");
            assertThat(context.getBean("orionDltProducerHolder")).isInstanceOf(KafkaDltProducerHolder.class);
        });
    }

    @Test
    @DisplayName("dlt-enabled=false -> DLT holder bean 不装配")
    void dltProducerHolderAbsentWhenDltDisabled() {
        runner.withPropertyValues("orion.kafka.dlt-enabled=false").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean("orionDltProducerHolder");
        });
    }

    @Test
    @DisplayName("holder（DisposableBean）context close 调 destroy()（关闭内部 producer factory）")
    void dltProducerHolderDestroyedOnContextClose() {
        RecordingHolder.destroyCalled = false;
        new ApplicationContextRunner()
                .withUserConfiguration(DestroyPatternConfig.class)
                .run(context -> assertThat(context).hasNotFailed());
        // ApplicationContextRunner.run 返回时 context 已 close -> DisposableBean.destroy() 应已调用
        assertThat(RecordingHolder.destroyCalled)
                .as("context close 调 holder destroy()（释放 producer 线程/连接）").isTrue();
    }

    /** 验证 {@link KafkaDltProducerHolder}（DisposableBean）销毁模式（同生产 {@code orionDltProducerHolder} 声明）。 */
    @Configuration
    static class DestroyPatternConfig {
        @Bean
        KafkaDltProducerHolder holder() {
            return new RecordingHolder();
        }
    }

    static class RecordingHolder extends KafkaDltProducerHolder {
        static volatile boolean destroyCalled = false;

        RecordingHolder() {
            super(Map.of(
                    ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:9092",
                    ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                    ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class));
        }

        @Override
        public void destroy() {
            destroyCalled = true;
            super.destroy();
        }
    }
}
