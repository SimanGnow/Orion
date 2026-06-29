package com.orion.it.event;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.bus.IntegrationEventBus;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.eventbus.redis.config.OrionEventBusRedisAutoConfig;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import com.orion.it.violation.PublishedDistributedBlankTopicEvent;
import com.orion.it.violation.PublishedDistributedNoTopicWithSubscribeEvent;
import com.orion.it.fixture.RedisContainerFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * P3-2a review followup 验收④：{@code @Published(delivery≠LOCAL)} 缺/空白 topic 时 publish 路径
 * <b>不 silent fallback</b> 到 {@code @Subscribe}/类名——{@code RedisEventBus} 抛 {@link IllegalStateException}
 * （运行期 fail-fast），不生成错误 stream key。P3-2b 补启动扫描兜底。
 *
 * <p>覆盖两条红线：
 * <ol>
 *   <li>{@link PublishedDistributedNoTopicWithSubscribeEvent}（{@code @Published(DISTRIBUTED)} 缺 topic +
 *       {@code @Subscribe("subscribe.fallback")}）→ publish 失败，不发布到 {@code subscribe.fallback} stream。</li>
 *   <li>{@link PublishedDistributedBlankTopicEvent}（{@code @Published(DISTRIBUTED, topic="   ")}）→ publish 失败，
 *       不生成空白 stream key。</li>
 * </ol>
 */
@SpringBootTest(classes = PublishedMissingTopicFailFastIT.TestApp.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PublishedMissingTopicFailFastIT {

    @Container
    static final GenericContainer<?> REDIS = RedisContainerFixture.newContainer();

    @DynamicPropertySource
    static void registerRedis(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(RedisContainerFixture.REDIS_PORT));
    }

    @SpringBootConfiguration
    @ImportAutoConfiguration({
            RedisAutoConfiguration.class,
            OrionEventBusRedisAutoConfig.class
    })
    static class TestApp {
    }

    @Autowired
    private IntegrationEventBus eventBus;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private RedisStreamProperties properties;

    @AfterEach
    void cleanupRedis() {
        redisTemplate.delete(redisTemplate.keys(properties.getStreamKeyPrefix() + "*"));
    }

    /**
     * ④：{@code @Published(DISTRIBUTED)} 缺 topic + {@code @Subscribe} 存在 → publish 抛异常，
     * 不发布到 {@code subscribe.fallback} stream。
     */
    @Test
    void publishedDistributedMissingTopicFailsFastDoesNotFallBackToSubscribe() {
        CompletableFuture<String> future = publish(new PublishedDistributedNoTopicWithSubscribeEvent());

        assertThat(future).isCompletedExceptionally();
        assertThatThrownBy(future::get)
                .hasCauseInstanceOf(IllegalStateException.class)
                .hasMessageContaining("缺失 topic");

        String subscribeStreamKey = properties.buildStreamKey("subscribe.fallback");
        assertThat(redisTemplate.hasKey(subscribeStreamKey))
                .as("@Published 事件缺 topic 不应 silent fallback 到 @Subscribe stream")
                .isFalse();
    }

    /**
     * ④：{@code @Published(DISTRIBUTED, topic="   ")} 空白 topic → publish 抛异常，不生成空白 stream key。
     */
    @Test
    void publishedDistributedBlankTopicFailsFastDoesNotGenerateBlankKey() {
        CompletableFuture<String> future = publish(new PublishedDistributedBlankTopicEvent());

        assertThat(future).isCompletedExceptionally();
        assertThatThrownBy(future::get)
                .hasCauseInstanceOf(IllegalStateException.class)
                .hasMessageContaining("缺失 topic");

        // 空白 topic stream key（buildStreamKey("   ") = prefix + "   "）不应出现
        String blankStreamKey = properties.buildStreamKey("   ");
        assertThat(redisTemplate.hasKey(blankStreamKey))
                .as("空白 topic 不应生成 stream key")
                .isFalse();
    }

    private CompletableFuture<String> publish(IntegrationEvent event) {
        String eventId = "p3-2a-failfast-" + UUID.randomUUID();
        return eventBus.publish(new TestEventData(eventId, event, Instant.now()));
    }

    private static class TestEventData implements IntegrationEventData<IntegrationEvent> {
        private final String eventId;
        private final IntegrationEvent payload;
        private final Instant timestamp;

        TestEventData(String eventId, IntegrationEvent payload, Instant timestamp) {
            this.eventId = eventId;
            this.payload = payload;
            this.timestamp = timestamp;
        }

        @Override public String getEventId() { return eventId; }
        @Override public IntegrationEvent getPayload() { return payload; }
        @Override public Instant getTimestamp() { return timestamp; }
        @Override public String getTopic() { return payload != null ? payload.getTopic() : null; }
        @Override public Class<IntegrationEvent> getType() {
            return payload != null ? (Class<IntegrationEvent>) payload.getClass() : IntegrationEvent.class;
        }
    }
}