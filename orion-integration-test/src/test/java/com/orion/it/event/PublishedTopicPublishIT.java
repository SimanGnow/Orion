package com.orion.it.event;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.bus.IntegrationEventBus;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.eventbus.redis.config.OrionEventBusRedisAutoConfig;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import com.orion.it.violation.DualTopicEvent;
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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P3-2a 验收 ⑤：{@code @Published.topic} 在 standalone redis 发布路径生效——stream key 反映
 * {@code @Published.topic}（经 {@link com.orion.event.core.integration.DefaultTopicResolver} 最高优先级解析）。
 *
 * <p>关键：headers 解析<b>不触发任何发布扇出</b>——发布模型未动（双总线 + AFTER_COMMIT），
 * {@code @Published} 仅影响 topic 解析（经 {@code TopicResolver}），publish 行为等价 legacy。
 * 本 IT 验证：standalone redis（无 starter-core）发布 {@link PublishedDistributedEvent}
 * （{@code @Published(topic="order.published")}）→ stream key = {@code buildStreamKey("order.published")}，
 * 不回退 {@code @Subscribe}/类名。
 *
 * <p>回归保证：{@link RedisStreamFidelityIT}（legacy {@code core.@Subscribe} 行为不变）+
 * {@link RedisEventBusTopicResolverStandaloneIT}（api @Subscribe / legacy core @Subscribe 行为不变）。
 */
@SpringBootTest(classes = PublishedTopicPublishIT.TestApp.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PublishedTopicPublishIT {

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
        // 无 TopicResolver bean：ObjectProvider.getIfAvailable() 返回 null → RedisEventBus 惰性
        // new DefaultTopicResolver()（P3-2a 扩展读 @Published.topic 最高优先级）。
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
     * ⑤：发布 {@link PublishedDistributedEvent}（{@code @Published(topic="order.published")}）→
     * stream key 反映 {@code @Published.topic}，不回退类名。
     */
    @Test
    void publishedTopicDrivesStreamKey() {
        publish(new PublishedDistributedEvent());

        String publishedStreamKey = properties.buildStreamKey("order.published");
        assertThat(redisTemplate.hasKey(publishedStreamKey))
                .as("@Published.topic 应驱动 stream key（DefaultTopicResolver 最高优先级）")
                .isTrue();
        assertThat(redisTemplate.opsForStream().size(publishedStreamKey))
                .as("stream 至少一条 entry").isGreaterThan(0);
    }

    /**
     * ⑤：发布 {@link DualTopicEvent}（{@code @Published(topic="published.first")} +
     * {@code @Subscribe("subscribe.second")}）→ stream key 反映 {@code @Published.topic}，
     * 不回退 {@code @Subscribe}。
     */
    @Test
    void publishedTopicBeatsSubscribeInPublishPath() {
        publish(new DualTopicEvent());

        String publishedStreamKey = properties.buildStreamKey("published.first");
        String subscribeStreamKey = properties.buildStreamKey("subscribe.second");
        assertThat(redisTemplate.hasKey(publishedStreamKey))
                .as("@Published.topic 应优先于 @Subscribe 驱动 stream key")
                .isTrue();
        assertThat(redisTemplate.hasKey(subscribeStreamKey))
                .as("@Subscribe 值不应被采用——证明 @Published.topic 优先级最高")
                .isFalse();
    }

    private void publish(IntegrationEvent event) {
        String eventId = "p3-2a-" + UUID.randomUUID();
        eventBus.publish(new TestEventData(eventId, event, Instant.now()));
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