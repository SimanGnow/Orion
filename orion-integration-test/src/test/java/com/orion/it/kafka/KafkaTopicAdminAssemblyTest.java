package com.orion.it.kafka;

import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.eventbus.kafka.codec.GsonEventJsonCodec;
import com.orion.eventbus.kafka.config.KafkaTopicAdminAutoConfig;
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
                    KafkaAutoConfiguration.class, KafkaTopicAdminAutoConfig.class))
            // 2.1-K5：不导入 OrionEventBusKafkaAutoConfig--其 @Bean 双 broker 守卫在本模块（redis 在 test
            // classpath）会 fail-fast。本测试聚焦 KafkaAdmin 装配（在 KafkaTopicAdminAutoConfig），自带 codec
            // bean，不依赖 publisher auto-config。全 kafka 三 config + Boot 组合由 starter-kafka 模块的
            // StarterKafkaCoreCompositionTest / StarterKafkaBootIT（redis-free）覆盖。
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
