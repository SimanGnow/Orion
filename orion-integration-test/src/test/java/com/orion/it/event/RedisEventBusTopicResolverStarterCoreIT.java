package com.orion.it.event;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.bus.IntegrationEventBus;
import com.orion.event.core.integration.TopicResolver;
import com.orion.eventbus.redis.config.OrionEventBusRedisAutoConfig;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import com.orion.it.fixture.RedisContainerFixture;
import com.orion.spring.event.integration.TopicRegistry;
import com.orion.starter.autoconfigure.OrionAutoConfig;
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
 * P3-1b review followup #2 验收 ⑧ 真实链路：starter-core + starter-redis 装配下 publish
 * 路径走 {@link TopicResolver}（adapter 委托 {@link TopicRegistry}），legacy
 * {@code core.application.annotation.@Subscribe} 事件解析为自定义 topic。
 *
 * <p>覆盖原 {@link RedisEventBusTopicResolverStubIT} 未触达的真实 starter-core 装配链：
 * 本 IT 加载完整 {@link OrionAutoConfig}（含 {@link CoreEventConfig} 注册 {@link TopicRegistry}
 * + adapter {@link TopicResolver}）+ {@link OrionEventBusRedisAutoConfig}，发布
 * {@link LegacyCoreSubscribeEvent}（legacy {@code core.@Subscribe("legacy.core.subscribe.topic")}），
 * 断言：
 * <ol>
 *   <li>publish stream key = {@code buildStreamKey("legacy.core.subscribe.topic")}——证明
 *       {@link TopicResolver} adapter（委托 {@link TopicRegistry#resolveTopic}，读 legacy
 *       {@code core.@Subscribe}）在发布路径生效，非 {@link com.orion.event.core.integration.DefaultTopicResolver}
 *       的对象级兜底（Default resolver 不读 legacy 注解，会回退 {@code payload.getTopic()}）。</li>
 *   <li>{@link TopicResolver} 注入候选 = adapter bean（非 {@link TopicRegistry} 自身）——证明
 *       starter-core {@link CoreEventConfig#topicResolver(TopicRegistry)} adapter 装配成功。</li>
 * </ol>
 *
 * <p>与 {@link RedisEventBusTopicResolverStandaloneIT}（standalone redis，无 starter-core）互补：
 * 那里 legacy topic 由 {@code payload.getTopic()} fallback 兜底；这里由 starter-core adapter
 * 直接解析，证明两条路径都到同一 stream key（验收⑧「starter-redis 场景 publish 实际用
 * starter-core 装饰 resolver」）。
 */
@SpringBootTest(classes = RedisEventBusTopicResolverStarterCoreIT.TestApp.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RedisEventBusTopicResolverStarterCoreIT {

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
            OrionAutoConfig.class,
            OrionEventBusRedisAutoConfig.class
    })
    static class TestApp {
        // 完整 starter-core + starter-redis 装配链：
        // - OrionAutoConfig → CoreEventConfig 注册 TopicRegistry + adapter @ConditionalOnMissingBean(TopicResolver)
        // - OrionEventBusRedisAutoConfig 注册 RedisEventBus（持 ObjectProvider<TopicResolver>）
        // 无 stub resolver——adapter 委托 TopicRegistry::resolveTopic，读 legacy core.@Subscribe。
    }

    @Autowired
    private IntegrationEventBus eventBus;

    @Autowired
    private TopicResolver topicResolver;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private RedisStreamProperties properties;

    @AfterEach
    void cleanupRedis() {
        redisTemplate.delete(redisTemplate.keys(properties.getStreamKeyPrefix() + "*"));
    }

    /**
     * ⑧：starter-core + starter-redis 装配下，publish {@link LegacyCoreSubscribeEvent}
     * （legacy {@code core.@Subscribe("legacy.core.subscribe.topic")}）→ stream key 反映
     * legacy 自定义 topic。证明 {@link TopicResolver} adapter（委托 {@link TopicRegistry}，
     * 读 legacy 注解）在发布路径生效。
     *
     * <p>关键断言：{@link TopicResolver} 注入候选 = adapter bean（非 {@link TopicRegistry} 自身），
     * 证明 {@link CoreEventConfig#topicResolver(TopicRegistry)} 装配成功、未被 fallback 抢占。
     */
    @Test
    void starterCoreAdapterResolvesLegacyCoreSubscribeTopic() {
        // 装配断言：TopicResolver 是 adapter（method reference 代理），非 TopicRegistry 自身
        assertThat(topicResolver)
                .as("TopicResolver 注入候选 = adapter bean，非 TopicRegistry 自身（review followup #1 修复）")
                .isNotInstanceOf(TopicRegistry.class);

        // adapter 应读 legacy core.@Subscribe
        String resolved = topicResolver.resolveTopic(LegacyCoreSubscribeEvent.class);
        assertThat(resolved)
                .as("starter-core adapter（委托 TopicRegistry::resolveTopic）应读 legacy core.@Subscribe")
                .isEqualTo("legacy.core.subscribe.topic");

        // publish 端到端：stream key 反映 legacy 自定义 topic
        publish(new LegacyCoreSubscribeEvent());

        String legacyStreamKey = properties.buildStreamKey("legacy.core.subscribe.topic");
        assertThat(redisTemplate.hasKey(legacyStreamKey))
                .as("starter-core + starter-redis 装配下 publish 走 adapter resolver，stream key 反映 legacy topic")
                .isTrue();
        assertThat(redisTemplate.opsForStream().size(legacyStreamKey))
                .as("stream 至少一条 entry").isGreaterThan(0);
    }

    private void publish(com.orion.core.event.integration.IntegrationEvent event) {
        String eventId = "p3-1b-starter-" + UUID.randomUUID();
        eventBus.publish(new TestEventData(eventId, event, Instant.now()));
    }

    private static class TestEventData implements IntegrationEventData<com.orion.core.event.integration.IntegrationEvent> {
        private final String eventId;
        private final com.orion.core.event.integration.IntegrationEvent payload;
        private final Instant timestamp;

        TestEventData(String eventId, com.orion.core.event.integration.IntegrationEvent payload, Instant timestamp) {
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
}