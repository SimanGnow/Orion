package com.orion.it.kafka;

import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.eventbus.kafka.codec.GsonEventJsonCodec;
import com.orion.eventbus.kafka.config.KafkaTopicAdminAutoConfig;
import com.orion.eventbus.kafka.config.OrionEventBusKafkaAutoConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.kafka.core.KafkaAdmin;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2.1-K4 review followup#2#4：Orion 与 Boot {@link KafkaAdmin} 共存确定性测试。
 *
 * <p>{@code KafkaTopicAdminAutoConfig} 声明 {@code @AutoConfiguration(beforeName = KafkaAutoConfiguration)} 早于 Boot，
 * {@code orionKafkaAdmin} 加 {@code @ConditionalOnMissingBean(KafkaAdmin.class)}--Orion admin 先注册，Boot 的
 * {@code kafkaAdmin}（亦 {@code @ConditionalOnMissingBean(KafkaAdmin.class)}）见之即跳过，全局单 KafkaAdmin bean
 *（Orion 的，{@code orion.kafka.*||spring.kafka.*}）。空 topic provider（0 topic）确保 provisioner no-op、SmartLifecycle
 * 不触 broker；KafkaAdmin {@code fatalIfBrokerNotAvailable=false}（默认）连接失败仅日志不抛。
 */
@DisplayName("2.1-K4 followup#2#4：Boot KafkaAutoConfiguration 在场时单 Orion KafkaAdmin")
class KafkaTopicAdminAssemblyTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    KafkaAutoConfiguration.class, OrionEventBusKafkaAutoConfig.class, KafkaTopicAdminAutoConfig.class))
            .withBean(EventJsonCodec.class, GsonEventJsonCodec::new)
            .withBean(IntegrationEventTopicProvider.class, () -> Set::of);

    @Test
    @DisplayName("auto-create=true + Boot KafkaAutoConfiguration -> 单 orionKafkaAdmin（Boot 的见之跳过）")
    void singleOrionKafkaAdminWhenBootKafkaAutoConfigurationPresent() {
        runner.withPropertyValues(
                "orion.kafka.topic.auto-create=true",
                "orion.kafka.bootstrap-servers=orion-broker:9092"
        ).run(context -> {
            assertThat(context).hasNotFailed();
            String[] adminNames = context.getBeanNamesForType(KafkaAdmin.class);
            assertThat(adminNames).as("单 KafkaAdmin bean（Boot 的 @ConditionalOnMissingBean 见 Orion 的即跳过）")
                    .containsExactly("orionKafkaAdmin");
        });
    }
}
