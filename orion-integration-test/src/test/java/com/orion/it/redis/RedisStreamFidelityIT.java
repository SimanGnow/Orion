package com.orion.it.redis;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.event.bus.IntegrationEventBus;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.event.core.domain.DomainEventHandler;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.event.core.receive.ReceivedEventConsumer;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.event.core.registry.DefaultEventTypeRegistry;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
import com.orion.it.fixture.RedisContainerFixture;
import com.orion.eventbus.redis.RedisStreamPendingRecoveryScheduler;
import com.orion.eventbus.redis.RedisStreamService;
import com.orion.eventbus.redis.config.OrionEventBusRedisAutoConfig;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P0-7 P2 fidelity IT: 用真实 {@link org.springframework.data.redis.stream.StreamMessageListenerContainer}
 * + 真实 {@link IntegrationEventHandlerInvoker} 端到端验证「publish → container 自动消费 →
 * typed handler 调用」生产路径，覆盖 {@link RedisStreamRecoveryIT} 缺失的 fidelity 层。
 * <p>
 * 验证项：
 * <ol>
 *   <li>{@code RedisEventBus.publish} 序列化 typed IntegrationEventData → Redis Stream</li>
 *   <li>{@code StreamMessageListenerContainer} 自动 receive → 走 {@code RedisStreamListener}</li>
 *   <li>{@code IntegrationEventDeserializer} + {@link IntegrationEventTypeResolver} 反序列化 typed payload</li>
 *   <li>{@link IntegrationEventHandlerInvoker} 通过 payload.getClass() 派发到注册的 typed handler</li>
 *   <li>handler 失败 → 消息保留 PEL；recovery scheduler 接管重投 → handler 恢复后成功调用</li>
 * </ol>
 */
@SpringBootTest(classes = RedisStreamFidelityIT.TestApp.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "orion.redis.stream.consumer-group=p07-fidelity",
        "orion.redis.stream.max-delivery-count=10",
        "orion.redis.stream.recovery.min-idle-time-ms=200",
        "orion.redis.stream.recovery.scan-interval-ms=300000"
})
class RedisStreamFidelityIT {

    static final String TOPIC = "p07_fidelity_event";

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
            com.orion.eventbus.redis.config.RedisStreamConsumerAutoConfig.class
    })
    static class TestApp {

        @Bean
        IntegrationEventTopicProvider topicProvider() {
            return () -> Set.of(TOPIC);
        }

        @Bean
        IntegrationEventTypeResolver typeResolver() {
            return topic -> TOPIC.equals(topic) ? FidelityEvent.class : null;
        }

        @Bean
        ReceivedEventRepository inMemoryReceivedEventRepository() {
            return new InMemoryReceivedEventRepository();
        }

        @Bean
        EventHandlerRegistry eventHandlerRegistry() {
            return new EventHandlerRegistry();
        }

        @Bean
        ReceivedEventConsumer receivedEventConsumer(
                ReceivedEventRepository repo,
                EventHandlerRegistry registry) {
            return new ReceivedEventHandlerInvoker(repo, registry, "__default__");
        }

        @Bean
        EventTypeRegistry eventTypeRegistry() {
            DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry();
            registry.register("fidelity.pure-domain", 1, PureCanonicalEvent.class);
            return registry;
        }

        @Bean
        FidelityHandler fidelityHandler(ReceivedEventConsumer consumer) {
            FidelityHandler handler = new FidelityHandler();
            ((ReceivedEventHandlerInvoker) consumer).registerHandler(handler);
            return handler;
        }

        @Bean
        PureCanonicalHandler pureCanonicalHandler(ReceivedEventConsumer consumer) {
            PureCanonicalHandler handler = new PureCanonicalHandler();
            ((ReceivedEventHandlerInvoker) consumer).registerHandler(handler);
            return handler;
        }
    }

    @Autowired
    private IntegrationEventBus eventBus;

    @Autowired
    private FidelityHandler handler;

    @Autowired
    private PureCanonicalHandler pureCanonicalHandler;

    @Autowired
    private RedisStreamService streamService;

    @Autowired
    private RedisStreamProperties redisProperties;

    @Autowired
    private RedisStreamPendingRecoveryScheduler recoveryScheduler;

    @AfterEach
    void resetHandler() {
        handler.reset();
        pureCanonicalHandler.count.set(0);
    }

    /**
     * 验证：RedisEventBus.publish → 真实 ListenerContainer 自动 receive →
     * IntegrationEventHandlerInvoker 派发到 FidelityHandler，typed payload 字段可读
     */
    @Test
    void publishViaBusInvokesTypedHandlerWithRealContainer() {
        String eventId = "evt-fidelity-" + UUID.randomUUID();
        FidelityEvent event = new FidelityEvent();
        eventBus.publish(new FidelityEventData(eventId, event, Instant.now()));

        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(100))
                .untilAsserted(() -> {
                    assertThat(handler.invokedTimes.get())
                            .as("typed handler 应被真实 ListenerContainer 链路调用").isEqualTo(1);
                    assertThat(handler.lastEvent.get())
                            .as("handler 拿到的是真实的 FidelityEvent typed payload，不是 null")
                            .isInstanceOf(FidelityEvent.class);
                });
    }

    /**
     * 验证：handler 失败 → 消息保留 PEL；handler 修复后由 recovery scheduler 接管重投，
     * typed handler 真实再次调用并成功。
     */
    @Test
    void handlerFailureLeavesPelAndRecoverySchedulerRedispatches() throws Exception {
        handler.shouldFail.set(true);
        String eventId = "evt-fidelity-recover-" + UUID.randomUUID();
        eventBus.publish(new FidelityEventData(eventId, new FidelityEvent(), Instant.now()));

        // 等待真实 ListenerContainer 投递一次（handler 抛异常 → 不 ACK）
        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(100))
                .untilAsserted(() -> assertThat(handler.invokedTimes.get()).isGreaterThanOrEqualTo(1));

        int afterFirstFailure = handler.invokedTimes.get();

        // 切到成功模式 + 等过 min-idle-time
        handler.shouldFail.set(false);
        Thread.sleep(250);

        // recovery scheduler 主动 runOnce（生产由 @Scheduled 定期触发，IT 不等周期）
        recoveryScheduler.runOnce();

        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(100))
                .untilAsserted(() ->
                        assertThat(handler.invokedTimes.get())
                                .as("recovery 应重投至少一次到真实 handler")
                                .isGreaterThan(afterFirstFailure));
    }

    @Test
    void rawCanonicalPureDomainEnvelopeTraversesRealRedisContainer() {
        String eventId = "evt-pure-domain-" + UUID.randomUUID();
        String json = "{\"eventId\":\"" + eventId + "\","
                + "\"timestamp\":\"2026-08-01T01:02:03Z\","
                + "\"eventType\":\"fidelity.pure-domain\",\"schemaVersion\":1,"
                + "\"topic\":\"" + TOPIC + "\",\"partitionKey\":\"aggregate-1\","
                + "\"originConsumerId\":\"origin-A\","
                + "\"payload\":{\"id\":\"" + eventId + "\","
                + "\"raisedAt\":\"2026-08-01T01:02:03Z\"}}";

        streamService.sendMessage(redisProperties.buildStreamKey(TOPIC), json);

        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(100))
                .untilAsserted(() -> assertThat(pureCanonicalHandler.count).hasValue(1));
    }

    // ---------- 真实测试用 IntegrationEvent + Data + Handler ----------

    @com.orion.api.annotation.Subscribe(TOPIC)
    public static class FidelityEvent extends IntegrationEvent {
        private String payload;

        public FidelityEvent() {
            super();
        }

        public String getPayload() { return payload; }
        public void setPayload(String payload) { this.payload = payload; }
    }

    public static class FidelityEventData implements IntegrationEventData<FidelityEvent> {
        private final String eventId;
        private final FidelityEvent payload;
        private final Instant timestamp;

        public FidelityEventData(String eventId, FidelityEvent payload, Instant timestamp) {
            this.eventId = eventId;
            this.payload = payload;
            this.timestamp = timestamp;
        }

        @Override public String getEventId() { return eventId; }
        @Override public FidelityEvent getPayload() { return payload; }
        @Override public Instant getTimestamp() { return timestamp; }
        @Override public String getTopic() { return payload != null ? payload.getTopic() : null; }
        @Override public Class<FidelityEvent> getType() { return FidelityEvent.class; }
    }

    public static class FidelityHandler implements DomainEventHandler<FidelityEvent> {
        final AtomicInteger invokedTimes = new AtomicInteger();
        final java.util.concurrent.atomic.AtomicReference<FidelityEvent> lastEvent = new java.util.concurrent.atomic.AtomicReference<>();
        final AtomicBoolean shouldFail = new AtomicBoolean(false);

        @Override
        public void handle(FidelityEvent integrationEvent) {
            invokedTimes.incrementAndGet();
            lastEvent.set(integrationEvent);
            if (shouldFail.get()) {
                throw new RuntimeException("test-induced handler failure");
            }
        }

        void reset() {
            invokedTimes.set(0);
            lastEvent.set(null);
            shouldFail.set(false);
        }
    }

    public static class PureCanonicalEvent implements com.orion.api.event.DomainEvent {
        private String id;
        private Instant raisedAt;

        public PureCanonicalEvent() {
        }

        @Override public String getId() { return id; }
        @Override public Instant getRaisedAt() { return raisedAt; }
    }

    public static class PureCanonicalHandler implements DomainEventHandler<PureCanonicalEvent> {
        final AtomicInteger count = new AtomicInteger();

        @Override
        public void handle(PureCanonicalEvent event) {
            count.incrementAndGet();
        }
    }

    /**
     * 简单的 in-memory ReceivedEventRepository，避免 IT 拖入 JPA 全家桶。
     */
    static class InMemoryReceivedEventRepository implements ReceivedEventRepository {
        private final Map<String, Boolean> seen = new HashMap<>();

        @Override
        public synchronized void save(
                com.orion.api.event.data.EventData<? extends com.orion.api.event.DomainEvent> eventData,
                String consumerId) {
            if (eventData == null || eventData.getEventId() == null) return;
            // 简化：允许重复 save（IT 不验证幂等，只验证 handler 调用）
            seen.put(consumerId + "::" + eventData.getEventId(), true);
        }

        @Override
        public synchronized boolean exists(String consumerId, String eventId) {
            return eventId != null && seen.containsKey(consumerId + "::" + eventId);
        }
    }
}
