package com.orion.starter.redis;

import com.orion.event.bus.IntegrationEventBus;
import com.orion.eventbus.inmemory.NoOpIntegrationEventBus;
import com.orion.eventbus.redis.RedisEventBus;
import com.orion.eventbus.redis.config.OrionEventBusRedisAutoConfig;
import com.orion.eventbus.redis.config.RedisStreamConsumerAutoConfig;
import com.orion.starter.autoconfigure.OrionAutoConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.connection.RedisConnectionFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * P1-7 review followup [P1]：真实 starter classpath 组合——starter-redis 依赖 starter-core，
 * 故业务方仅引 starter-redis 时 core 的 {@link OrionAutoConfig} 也在场。
 *
 * <p>core 经 {@code EventBusConfig} 在缺 {@code IntegrationEventBus} 时注册 {@link NoOpIntegrationEventBus}
 * （fallback），redis 的 {@link RedisEventBus} 同为 {@code @ConditionalOnMissingBean(IntegrationEventBus)}。
 * 二者若无明确 ordering，core fallback 先注册会让 RedisEventBus 退让——业务方拿到 NoOp（静默不发 Redis），
 * 违反 P1-7「redis starter 使用 Redis」验收目标。本测试加载真实组合，钉死 {@code IntegrationEventBus}
 * 必须装配为 {@link RedisEventBus}。
 */
@DisplayName("starter-redis + starter-core 组合：IntegrationEventBus = RedisEventBus（非 NoOp）")
class StarterRedisCoreCompositionTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    OrionAutoConfig.class,
                    OrionEventBusRedisAutoConfig.class,
                    RedisStreamConsumerAutoConfig.class))
            .withBean(RedisConnectionFactory.class, () -> mock(RedisConnectionFactory.class));

    @Test
    @DisplayName("Redis bus 胜出 core NoOp fallback")
    void redisBusWinsOverCoreNoOpFallback() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(IntegrationEventBus.class);
            assertThat(context.getBean(IntegrationEventBus.class)).isInstanceOf(RedisEventBus.class);
            assertThat(context).doesNotHaveBean(NoOpIntegrationEventBus.class);
        });
    }
}
