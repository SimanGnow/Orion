package com.orion.it.kafka;

import com.orion.eventbus.kafka.config.OrionEventBusKafkaAutoConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.kafka.core.KafkaTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 2.1-K5 验收⑤：双 broker（redis + kafka）classpath fail-fast（ADR-0005 §2.5）。
 *
 * <p>orion-integration-test 的 test classpath 同时含 {@code orion-event-bus-redis} + {@code orion-event-bus-kafka}
 *（前者供 {@code RedisStreamFidelityIT} / {@code KafkaRedisDeserializerParityTest} 等跨 adapter 测试）--等效「双 broker
 * 在场」。{@link OrionEventBusKafkaAutoConfig} 的 {@code @PostConstruct} 守卫 {@code ClassUtils.isPresent(
 * "com.orion.eventbus.redis.RedisEventBus")} 命中即 throw {@link IllegalStateException}（非静默二选一、非依赖两 candidate
 * 出现）。本测试加载该 auto-config，断言 context 启动失败 + 明确错误信息。
 *
 * <p>提供 mock {@link KafkaTemplate} 使「无 guard 时 context 应成功」--证 RED 为守卫缺失（非缺 bean 的误红）。
 */
@DisplayName("2.1-K5 验收⑤：双 broker（redis+kafka）classpath fail-fast")
class StarterKafkaDualBrokerFailFastTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(OrionEventBusKafkaAutoConfig.class))
            // kafkaEventBus 构造需 KafkaTemplate（mock，不触 broker）--无 guard 时 context 应成功，证 RED 为守卫缺失
            .withBean(KafkaTemplate.class, () -> mock(KafkaTemplate.class));

    @Test
    @DisplayName("redis + kafka 同 classpath -> 启动 throw IllegalStateException（明确错误，非静默）")
    void failsFastWhenRedisAndKafkaBothOnClasspath() {
        runner.run(context -> {
            assertThat(context).hasFailed();
            // guard 经 @Bean 实例化期 throw，Spring 包成 BeanCreationException，root cause 为 IllegalStateException。
            Throwable root = context.getStartupFailure();
            while (root.getCause() != null) {
                root = root.getCause();
            }
            assertThat(root)
                    .as("root cause 应为双 broker fail-fast IllegalStateException（非静默二选一）")
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContainingAll("redis", "kafka", "ADR-0005");
        });
    }
}
