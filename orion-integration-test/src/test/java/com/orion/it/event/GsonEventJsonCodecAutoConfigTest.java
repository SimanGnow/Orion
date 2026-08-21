package com.orion.it.event;

import com.orion.event.codec.gson.GsonEventJsonCodec;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.eventbus.kafka.config.OrionEventBusKafkaAutoConfig;
import com.orion.eventbus.redis.config.OrionEventBusRedisAutoConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.RedisClusterConnection;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisSentinelConnection;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * U7 Task 9：验证两个 adapter 的默认 codec 与 EventJsonCodec 扩展点覆盖语义。
 *
 * <p>runner 只装配真实 adapter auto-config，broker client 使用 mock 依赖避免连接外部服务；
 * Kafka runner 过滤 RedisEventBus，避免触发双 broker classpath 守卫。</p>
 */
@DisplayName("U7：Gson codec auto-configuration default/override semantics")
class GsonEventJsonCodecAutoConfigTest {

    private final ApplicationContextRunner redisRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(OrionEventBusRedisAutoConfig.class))
            .withBean(RedisConnectionFactory.class, NoopRedisConnectionFactory::new);

    private final ApplicationContextRunner kafkaRunner = new ApplicationContextRunner()
            .withClassLoader(new FilteredClassLoader("com.orion.eventbus.redis"))
            .withConfiguration(AutoConfigurations.of(OrionEventBusKafkaAutoConfig.class))
            .withBean(KafkaTemplate.class, () -> new KafkaTemplate<>(new NoopProducerFactory()));

    @Test
    @DisplayName("Redis 无用户 codec -> 默认共享 Gson codec")
    void redisUsesSharedGsonCodecByDefault() {
        redisRunner.run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(EventJsonCodec.class);
            assertThat(context.getBean(EventJsonCodec.class))
                    .isExactlyInstanceOf(GsonEventJsonCodec.class);
        });
    }

    @Test
    @DisplayName("Redis 有用户 codec -> 覆盖默认 codec")
    void redisUserCodecOverridesDefault() {
        EventJsonCodec customCodec = new CustomCodec();
        redisRunner.withBean(EventJsonCodec.class, () -> customCodec).run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(EventJsonCodec.class);
            assertThat(context.getBean(EventJsonCodec.class)).isSameAs(customCodec);
        });
    }

    @Test
    @DisplayName("Kafka 无用户 codec -> 默认共享 Gson codec")
    void kafkaUsesSharedGsonCodecByDefault() {
        kafkaRunner.run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(EventJsonCodec.class);
            assertThat(context.getBean(EventJsonCodec.class))
                    .isExactlyInstanceOf(GsonEventJsonCodec.class);
        });
    }

    @Test
    @DisplayName("Kafka 有用户 codec -> 覆盖默认 codec")
    void kafkaUserCodecOverridesDefault() {
        EventJsonCodec customCodec = new CustomCodec();
        kafkaRunner.withBean(EventJsonCodec.class, () -> customCodec).run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(EventJsonCodec.class);
            assertThat(context.getBean(EventJsonCodec.class)).isSameAs(customCodec);
        });
    }

    private static final class CustomCodec implements EventJsonCodec {
        @Override
        public String encode(Object event) {
            return "";
        }

        @Override
        public <T> T decode(String json, Class<T> type) {
            return null;
        }

        @Override
        public Object decodeWithUpgrade(String json, String eventType, int fromVersion, int toVersion) {
            return null;
        }
    }

    private static final class NoopRedisConnectionFactory implements RedisConnectionFactory {
        @Override
        public RedisConnection getConnection() {
            return null;
        }

        @Override
        public RedisClusterConnection getClusterConnection() {
            return null;
        }

        @Override
        public boolean getConvertPipelineAndTxResults() {
            return false;
        }

        @Override
        public RedisSentinelConnection getSentinelConnection() {
            return null;
        }

        @Override
        public DataAccessException translateExceptionIfPossible(RuntimeException ex) {
            return null;
        }
    }

    private static final class NoopProducerFactory implements ProducerFactory<String, String> {
        @Override
        public org.apache.kafka.clients.producer.Producer<String, String> createProducer() {
            return null;
        }
    }
}
