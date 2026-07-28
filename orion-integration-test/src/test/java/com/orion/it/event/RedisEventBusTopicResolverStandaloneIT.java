package com.orion.it.event;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.event.bus.IntegrationEventBus;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.eventbus.redis.RedisStreamService;
import com.orion.eventbus.redis.config.OrionEventBusRedisAutoConfig;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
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
 * P3-1b 验收 ① ⑨：standalone redis（无 starter-core）下 publish 路径 topic 解析。
 *
 * <p>切片：仅 {@link RedisAutoConfiguration} + {@link OrionEventBusRedisAutoConfig}，无任何
 * {@link com.orion.event.core.integration.TopicResolver} bean（验收⑦：对象级兜底）。验证
 * {@link com.orion.event.core.integration.DefaultTopicResolver} 仅读 api @{@code @Subscribe}，
 * 未命中走 {@code payload.getTopic()} 的类名 fallback。
 *
 * <ol>
 *   <li>① api @{@code @Subscribe} 自定义 topic → 发布 stream key = api 注解值（Default resolver 命中）。</li>
 *   <li>⑨ 无注解事件 → 发布 stream key = {@code IntegrationEvent} 构造期生成的类名 topic。</li>
 * </ol>
 */
@SpringBootTest(classes = RedisEventBusTopicResolverStandaloneIT.TestApp.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RedisEventBusTopicResolverStandaloneIT {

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
        // 没有 TopicResolver bean：ObjectProvider.getIfAvailable() 返回 null → RedisEventBus 惰性
        // new DefaultTopicResolver()（仅读 api @Subscribe）→ 未命中回退 payload.getTopic()。
    }

    @Autowired
    private IntegrationEventBus eventBus;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private RedisStreamProperties properties;

    @Autowired
    private RedisStreamService redisStreamService;

    @AfterEach
    void cleanupRedis() {
        // 验收用 stream key 写在专用前缀（orion.redis.stream.stream-key-prefix 默认 event:stream:），
        // 不与其他 IT 共享 redis 时不会有遗留，清理避免意外污染。
        redisTemplate.delete(redisTemplate.keys(properties.getStreamKeyPrefix() + "*"));
    }

    /**
     * ①：{@link ApiSubscribeEvent} 带 {@code api.@Subscribe("api.subscribe.topic")}；
     * Default resolver 命中 → 发布 stream key 反映 api 注解值。
     */
    @Test
    void apiSubscribeTopicResolvedByDefaultResolver() {
        String topic = "api.subscribe.topic";
        ApiSubscribeEvent event = new ApiSubscribeEvent();
        publish(event);

        String expectedStreamKey = properties.buildStreamKey(topic);
        assertThat(redisTemplate.hasKey(expectedStreamKey))
                .as("api @Subscribe 自定义 topic 在 DefaultTopicResolver 下命中，stream key 反映 resolver 解析值")
                .isTrue();
        long streamLen = redisTemplate.opsForStream().size(expectedStreamKey);
        assertThat(streamLen).as("stream 应至少有一条 entry").isGreaterThan(0);
    }

    /**
     * ⑨：{@link DefaultTopicEvent} 无注解。Default resolver 返回 null，发布路径回退
     * {@code payload.getTopic()}，保留 {@code IntegrationEvent} 的类名 topic。
     */
    @Test
    void unannotatedEventFallsBackToIntegrationEventClassNameTopic() {
        DefaultTopicEvent event = new DefaultTopicEvent();
        publish(event);

        String streamKey = properties.buildStreamKey(event.getTopic());
        assertThat(redisTemplate.hasKey(streamKey))
                .as("无注解事件应通过 payload.getTopic() 类名 fallback 发布")
                .isTrue();
        assertThat(redisTemplate.opsForStream().size(streamKey))
                .as("stream 至少一条 entry").isGreaterThan(0);
    }

    private void publish(IntegrationEvent event) {
        String eventId = "p3-1b-" + UUID.randomUUID();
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
