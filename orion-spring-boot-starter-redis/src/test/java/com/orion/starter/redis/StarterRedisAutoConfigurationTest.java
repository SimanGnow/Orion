package com.orion.starter.redis;

import com.orion.eventbus.redis.RedisEventBus;
import com.orion.eventbus.redis.RedisStreamListener;
import com.orion.eventbus.redis.config.OrionEventBusRedisAutoConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.stream.StreamMessageListenerContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * P1-7 starter-redis：仅引入 starter-redis（无 MySQL）应能启动。
 * <p>无 {@code IntegrationEventConsumer}（消费侧去重需 jpa 的 ReceivedEventRepository）时：
 * {@code RedisEventBus}（发布）装配，{@code RedisStreamListener} + {@code StreamMessageListenerContainer}
 * 经 {@code @ConditionalOnBean} 退让——上下文不因缺消费者而启动失败（用 mock 连接工厂，不真连库）。
 * 真容器端到端由 RedisStreamFidelityIT / RedisLockReleaseIT（Testcontainers）覆盖。
 */
@DisplayName("starter-redis 自动配置（无消费者时 container 退让，可独立启动）")
class StarterRedisAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(OrionEventBusRedisAutoConfig.class,
                    com.orion.eventbus.redis.config.RedisStreamConsumerAutoConfig.class))
            .withBean(RedisConnectionFactory.class, () -> mock(RedisConnectionFactory.class));

    @Test
    @DisplayName("无 IntegrationEventConsumer：RedisEventBus 在、listener/container 退让、上下文起")
    void redisBusStartsWithoutConsumer() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(RedisEventBus.class);
            assertThat(context).doesNotHaveBean(RedisStreamListener.class);
            assertThat(context).doesNotHaveBean(StreamMessageListenerContainer.class);
        });
    }
}
