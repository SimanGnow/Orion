package com.orion.it.event;

import com.orion.api.event.IntegrationEvent;
import com.orion.api.event.data.IntegrationEventData;
import com.orion.event.bus.IntegrationEventBus;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.receive.EventTopicProvider;
import com.orion.event.core.receive.ReceivedEventConsumer;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.event.core.integration.TopicResolver;
import com.orion.eventbus.redis.config.OrionEventBusRedisAutoConfig;
import com.orion.eventbus.redis.config.RedisStreamConsumerAutoConfig;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import com.orion.it.fixture.RedisContainerFixture;
import com.orion.it.violation.PublishedDistributedNoTopicWithSubscribeEvent;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * P3-1b 验收 ② ⑧：redis publish 路径 {@link TopicResolver} 接管证明（非死代码 +
 * registered bean 抢占 DefaultTopicResolver）。
 *
 * <p>切片：{@link RedisAutoConfiguration} + {@link OrionEventBusRedisAutoConfig} +
 * {@link RedisStreamConsumerAutoConfig}（仅消费侧以装配完整链路），并在 TestApp 注册一个
 * <b>stub {@link TopicResolver} bean</b>（返回固定 {@code STUB_TOPIC}，与事件自身
 * {@code getTopic()} 不同 → 直接证明 resolver 在发布路径生效，非死代码）。
 *
 * <ol>
 *   <li>② 注入打桩 resolver 改变 topic → 发布 stream key 随之变（证明 RedisEventBus publish
 *       实际走 TopicResolver 注入的 bean，{@code getTopic()} 不被先调用）。</li>
 *   <li>⑧ 任何注册的 {@link TopicResolver} bean 都会接管 DefaultTopicResolver 的对象级兜底
 *       （lazy {@code ObjectProvider.getIfAvailable()} 优先返回容器 bean，验收⑦/⑧）。</li>
 * </ol>
 */
@SpringBootTest(classes = RedisEventBusTopicResolverStubIT.TestApp.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RedisEventBusTopicResolverStubIT {

    /** stub 覆盖值——区别于任何被发布事件自身的 topic。 */
    static final String STUB_TOPIC = "p3-1b.stub.override.topic";
    private static final AtomicReference<String> RESOLVED_TOPIC = new AtomicReference<>(STUB_TOPIC);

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
            OrionEventBusRedisAutoConfig.class,
            RedisStreamConsumerAutoConfig.class
    })
    static class TestApp {

        /**
         * ②⑧：注册 stub {@link TopicResolver} bean，固定返回 {@link #STUB_TOPIC}。
         * 任何 {@link com.orion.eventbus.redis.RedisEventBus#publish} 走该 bean 而非
         * {@link com.orion.event.core.integration.DefaultTopicResolver} 对象级兜底。
         */
        @Bean
        TopicResolver stubTopicResolver() {
            return eventClass -> RESOLVED_TOPIC.get();
        }

        @Bean
        EventTopicProvider topicProvider() {
            return () -> Set.of(STUB_TOPIC);
        }

        @Bean
        IntegrationEventTypeResolver typeResolver() {
            return topic -> STUB_TOPIC.equals(topic) ? ApiSubscribeEvent.class : null;
        }

        @Bean
        ReceivedEventRepository inMemoryReceivedEventRepository() {
            return new InMemoryReceivedEventRepository();
        }

        @Bean
        ReceivedEventConsumer receivedEventConsumer(ReceivedEventRepository repo) {
            return new ReceivedEventHandlerInvoker(repo, new EventHandlerRegistry(), "__default__");
        }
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

    @BeforeEach
    void resetResolver() {
        RESOLVED_TOPIC.set(STUB_TOPIC);
    }

    /**
     * ②⑧：发布带 api @{@code @Subscribe("api.subscribe.topic")} 的 {@link ApiSubscribeEvent}。
     * stub resolver 固定返回 {@link #STUB_TOPIC}；流 key 应为 {@code buildStreamKey(STUB_TOPIC)}，
     * 不应是 {@code buildStreamKey("api.subscribe.topic")}——否则说明 DefaultTopicResolver 被用、
     * 或 resolver 被绕过（死代码）。
     */
    @Test
    void stubTopicResolverOverridesEventInherentTopic() {
        publish(new ApiSubscribeEvent());

        String stubStreamKey = properties.buildStreamKey(STUB_TOPIC);
        String inherentStreamKey = properties.buildStreamKey("api.subscribe.topic");
        assertThat(redisTemplate.hasKey(stubStreamKey))
                .as("stub resolver 应让发布路径走 STUB_TOPIC 对应 stream key（非死代码）")
                .isTrue();
        assertThat(redisTemplate.hasKey(inherentStreamKey))
                .as("事件自身 api @Subscribe topic 不应被采用——证明 resolver 不被绕过")
                .isFalse();
    }

    @Test
    void customResolverWinsOverBlankPublishedTopic() {
        String customTopic = "sr3b.custom.blank-published";
        RESOLVED_TOPIC.set(customTopic);

        publish(new PublishedDistributedNoTopicWithSubscribeEvent());

        assertThat(redisTemplate.hasKey(properties.buildStreamKey(customTopic)))
                .as("custom resolver 的非空 topic 应接管空 @Published.topic")
                .isTrue();
    }

    @Test
    void customWhitespaceTopicIsPreserved() {
        RESOLVED_TOPIC.set("   ");

        publish(new PublishedDistributedNoTopicWithSubscribeEvent());

        assertThat(redisTemplate.hasKey(properties.buildStreamKey("   ")))
                .as("resolved != null && !resolved.isEmpty() 保留自定义空白 topic")
                .isTrue();
    }

    @Test
    void nullAndEmptyCustomResolverTopicsPreservePublishedFailFast() {
        assertPublishedMissingTopicFails(null);
        assertPublishedMissingTopicFails("");
    }

    private void assertPublishedMissingTopicFails(String resolverTopic) {
        RESOLVED_TOPIC.set(resolverTopic);

        CompletableFuture<String> result = eventBus.publish(new StubEventData(
                "sr3b-published-" + UUID.randomUUID(),
                new PublishedDistributedNoTopicWithSubscribeEvent(),
                Instant.now()));

        assertThat(result).isCompletedExceptionally();
        assertThatThrownBy(result::join)
                .hasCauseInstanceOf(IllegalStateException.class)
                .hasMessageContaining("缺失 topic");
    }

    private void publish(com.orion.core.event.integration.IntegrationEvent event) {
        String eventId = "p3-1b-stub-" + UUID.randomUUID();
        eventBus.publish(new StubEventData(eventId, event, Instant.now()));
    }

    private static class StubEventData implements IntegrationEventData<com.orion.core.event.integration.IntegrationEvent> {
        private final String eventId;
        private final com.orion.core.event.integration.IntegrationEvent payload;
        private final Instant timestamp;

        StubEventData(String eventId, com.orion.core.event.integration.IntegrationEvent payload, Instant timestamp) {
            this.eventId = eventId;
            this.payload = payload;
            this.timestamp = timestamp;
        }

        @Override public String getEventId() { return eventId; }
        @Override public com.orion.core.event.integration.IntegrationEvent getPayload() { return payload; }
        @Override public Instant getTimestamp() { return timestamp; }
        @Override public String getTopic() { return payload != null ? payload.getTopic() : null; }
        @Override public Class<com.orion.core.event.integration.IntegrationEvent> getType() {
            return payload != null ? (Class<com.orion.core.event.integration.IntegrationEvent>) payload.getClass()
                    : com.orion.core.event.integration.IntegrationEvent.class;
        }
    }

    static class InMemoryReceivedEventRepository implements ReceivedEventRepository {
        private final Map<String, Boolean> seen = new HashMap<>();
        @Override
        public synchronized void save(
                com.orion.api.event.data.EventData<? extends com.orion.api.event.DomainEvent> eventData,
                String consumerId) {
            if (eventData == null || eventData.getEventId() == null) return;
            seen.put(consumerId + "::" + eventData.getEventId(), true);
        }
        @Override
        public synchronized boolean exists(String consumerId, String eventId) {
            return eventId != null && seen.containsKey(consumerId + "::" + eventId);
        }
    }
}
