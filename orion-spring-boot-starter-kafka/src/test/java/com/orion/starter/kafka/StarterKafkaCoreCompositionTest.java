package com.orion.starter.kafka;

import com.orion.event.bus.IntegrationEventBus;
import com.orion.eventbus.inmemory.NoOpIntegrationEventBus;
import com.orion.eventbus.kafka.KafkaEventBus;
import com.orion.eventbus.kafka.config.OrionEventBusKafkaAutoConfig;
import com.orion.starter.autoconfigure.OrionAutoConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.kafka.core.KafkaTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 2.1-K5 验收④：starter-kafka + starter-core 真实组合--{@link KafkaEventBus} 抢先 starter-core 的
 * {@link NoOpIntegrationEventBus} 兜底注册为 {@link IntegrationEventBus}（镜像 {@code StarterRedisCoreCompositionTest}）。
 *
 * <p>starter-kafka 依赖 starter-core，业务方仅引 starter-kafka 时 core 的 {@link OrionAutoConfig} 亦在场。
 * core 经 {@code EventBusConfig} 在缺 {@code IntegrationEventBus} 时注册 {@link NoOpIntegrationEventBus}（fallback），
 * kafka 的 {@link KafkaEventBus} 同为 {@code @ConditionalOnMissingBean(IntegrationEventBus)}。二者若无明确 ordering，
 * core fallback 先注册会让 KafkaEventBus 退让--业务方拿到 NoOp（静默不发 Kafka）。本测试加载真实组合，钉死
 * {@link IntegrationEventBus} 必须装配为 {@link KafkaEventBus}（{@code @AutoConfigureBefore(OrionAutoConfig)} 抢先）。
 *
 * <p>本模块（starter-kafka）test classpath 无 redis（enforcer 守卫），故 {@link OrionEventBusKafkaAutoConfig} 的
 * 双 broker 守卫不触发；mock {@link KafkaTemplate} 不触 broker（真容器端到端归 {@code StarterKafkaBootIT}）。
 */
@DisplayName("2.1-K5 验收④：starter-kafka + starter-core 组合 IntegrationEventBus = KafkaEventBus（非 NoOp）")
class StarterKafkaCoreCompositionTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    OrionAutoConfig.class, OrionEventBusKafkaAutoConfig.class))
            .withBean(KafkaTemplate.class, () -> mock(KafkaTemplate.class));

    @Test
    @DisplayName("Kafka bus 胜出 core NoOp fallback")
    void kafkaBusWinsOverCoreNoOpFallback() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(IntegrationEventBus.class);
            assertThat(context.getBean(IntegrationEventBus.class)).isInstanceOf(KafkaEventBus.class);
            assertThat(context).doesNotHaveBean(NoOpIntegrationEventBus.class);
        });
    }

    /**
     * 钉死 {@code @AutoConfigureBefore(OrionAutoConfig)} ordering 契约本身（非仅「kafka bus 存在」）。
     *
     * <p>行为用例 {@link #kafkaBusWinsOverCoreNoOpFallback} 移除 {@code @AutoConfigureBefore} 后仍绿（kafka FQCN
     * 字母序先于 OrionAutoConfig 巧合胜出），不能钉死 ordering 契约。本元数据断言直接校验注解声明在场--
     * 移除 {@code @AutoConfigureBefore} 即 RED（注解缺失），还原即 GREEN。避免依赖字母序巧合。
     */
    @Test
    @DisplayName("@AutoConfigureBefore(OrionAutoConfig) 显式声明（ordering 契约元数据，移除即 RED）")
    void orionEventBusKafkaAutoConfigDeclaresAutoConfigureBeforeOrionAutoConfig() {
        AutoConfigureBefore before = OrionEventBusKafkaAutoConfig.class.getAnnotation(AutoConfigureBefore.class);
        assertThat(before)
                .as("@AutoConfigureBefore 须显式声明（抢先 NoOp fallback 的 ordering 契约，非依赖字母序巧合）")
                .isNotNull();
        assertThat(before.name())
                .as("须声明 before OrionAutoConfig（name 形式免对 starter-core 反向编译依赖）")
                .contains("com.orion.starter.autoconfigure.OrionAutoConfig");
    }
}
