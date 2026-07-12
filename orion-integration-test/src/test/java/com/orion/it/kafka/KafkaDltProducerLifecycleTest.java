package com.orion.it.kafka;

import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventConsumer;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.eventbus.kafka.codec.GsonEventJsonCodec;
import com.orion.eventbus.kafka.config.KafkaConsumerAutoConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2.1-K4 review followup#2#2：DLT producer Spring 生命周期管理验证。
 *
 * <p>原 followup 自建 {@code KafkaTemplate}/{@code DefaultKafkaProducerFactory} 非 bean，context close 不销毁 -> 残留
 * producer 网络线程/连接。修复：拆为 Spring 管理 bean（{@code orionDltProducerFactory} + {@code orionDltKafkaTemplate}，
 * {@code destroyMethod="destroy"}）。本测验证：①两 bean 在 dlt-enabled=true 时装配；②{@code @Bean(destroyMethod="destroy")}
 * 在 context close 时调用 {@code destroy()}（用 RecordingProducerFactory 钉死）。
 */
@DisplayName("2.1-K4 followup#2#2：DLT producer Spring bean + context-close 销毁")
class KafkaDltProducerLifecycleTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(KafkaConsumerAutoConfig.class))
            .withBean(EventJsonCodec.class, GsonEventJsonCodec::new)
            .withBean(IntegrationEventTopicProvider.class, () -> Set::of)
            .withBean(IntegrationEventConsumer.class, () -> (IntegrationEventConsumer) eventData -> { });

    @Test
    @DisplayName("dlt-enabled=true -> orionDltProducerFactory + orionDltKafkaTemplate Spring bean 装配")
    void dltProducerBeansRegisteredAsSpringManagedBeans() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasBean("orionDltProducerFactory");
            assertThat(context).hasBean("orionDltKafkaTemplate");
            assertThat(context.getBean("orionDltProducerFactory")).isInstanceOf(DefaultKafkaProducerFactory.class);
            assertThat(context.getBean("orionDltKafkaTemplate")).isInstanceOf(KafkaTemplate.class);
        });
    }

    @Test
    @DisplayName("dlt-enabled=false -> DLT producer bean 不装配（回退隐式默认）")
    void dltProducerBeansAbsentWhenDltDisabled() {
        runner.withPropertyValues("orion.kafka.dlt-enabled=false").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean("orionDltProducerFactory");
            assertThat(context).doesNotHaveBean("orionDltKafkaTemplate");
        });
    }

    @Test
    @DisplayName("@Bean(destroyMethod=\"destroy\") -> context close 调用 DefaultKafkaProducerFactory.destroy()")
    void dltProducerFactoryDestroyedOnContextClose() {
        RecordingProducerFactory.destroyCalled = false;
        new ApplicationContextRunner()
                .withUserConfiguration(DestroyPatternConfig.class)
                .run(context -> assertThat(context).hasNotFailed());
        // ApplicationContextRunner.run 返回时 context 已 close -> destroy 应已调用
        assertThat(RecordingProducerFactory.destroyCalled)
                .as("context close 经 destroyMethod=\"destroy\" 调用 producer factory destroy").isTrue();
    }

    /** 验证 {@code @Bean(destroyMethod="destroy")} 销毁模式（同生产 {@code orionDltProducerFactory} 声明）。 */
    @Configuration
    static class DestroyPatternConfig {
        @Bean(destroyMethod = "destroy")
        DefaultKafkaProducerFactory<String, String> dltFactory() {
            return new RecordingProducerFactory();
        }
    }

    static class RecordingProducerFactory extends DefaultKafkaProducerFactory<String, String> {
        static volatile boolean destroyCalled = false;

        RecordingProducerFactory() {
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
