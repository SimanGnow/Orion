package com.orion.starter.kafka;

import com.orion.eventbus.kafka.KafkaEventBus;
import com.orion.eventbus.kafka.KafkaIntegrationEventListener;
import com.orion.eventbus.kafka.config.KafkaConsumerAutoConfig;
import com.orion.eventbus.kafka.config.KafkaConsumerEndpointRegistrar;
import com.orion.eventbus.kafka.config.OrionEventBusKafkaAutoConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.kafka.core.KafkaTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 2.1-K5 验收①：starter-kafka 单独引入（无 starter-jpa / 无 {@code IntegrationEventConsumer}）应能启动--
 * 仅发布（{@link KafkaEventBus} 装配），消费翼经类级 {@code @ConditionalOnBean(IntegrationEventConsumer)} 退让
 *（镜像 {@code StarterRedisAutoConfigurationTest}）。
 *
 * <p>无 {@code IntegrationEventConsumer}（消费幂等需 starter-jpa 的 {@code ReceivedEventRepository}）时：
 * {@link KafkaEventBus}（发布）装配，{@link KafkaIntegrationEventListener} + {@link KafkaConsumerEndpointRegistrar}
 * 经 {@code @ConditionalOnBean} 退让--上下文不因缺消费者而启动失败（mock KafkaTemplate，不真连 broker）。
 * 真容器端到端由 {@code StarterKafkaBootIT} 覆盖；消费 + 幂等由 K3 IT（starter-jpa 在场）覆盖。
 *
 * <p>消费能力边界（ADR-0005 §2.4）：starter-kafka 单独 = 仅发布；消费+幂等须同时引入 starter-jpa。
 */
@DisplayName("2.1-K5 验收①：starter-kafka 自动配置（无消费者时消费翼退让，可独立启动）")
class StarterKafkaAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    OrionEventBusKafkaAutoConfig.class, KafkaConsumerAutoConfig.class))
            .withBean(KafkaTemplate.class, () -> mock(KafkaTemplate.class));

    @Test
    @DisplayName("无 IntegrationEventConsumer：KafkaEventBus 在、listener/registrar 退让、上下文起")
    void kafkaBusStartsWithoutConsumer() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(KafkaEventBus.class);
            assertThat(context).doesNotHaveBean(KafkaIntegrationEventListener.class);
            assertThat(context).doesNotHaveBean(KafkaConsumerEndpointRegistrar.class);
        });
    }
}
