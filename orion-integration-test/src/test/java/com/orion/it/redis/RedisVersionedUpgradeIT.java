package com.orion.it.redis;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.orion.api.annotation.Subscribe;
import com.orion.core.event.data.GenericIntegrationEventData;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.event.core.registry.DefaultEventTypeRegistry;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.event.core.registry.EventUpgrader;
import com.orion.event.core.registry.EventUpgraderFactory;
import com.orion.event.core.registry.RegisteredEvent;
import com.orion.eventbus.redis.RedisEventBus;
import com.orion.eventbus.redis.RedisStreamService;
import com.orion.eventbus.redis.codec.GsonEventJsonCodec;
import com.orion.eventbus.redis.codec.IntegrationEventDeserializer;
import com.orion.eventbus.redis.codec.ReceivedIntegrationEventData;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import com.orion.it.fixture.RedisContainerFixture;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P2-11：Redis 在途版本化 envelope upgrade-on-read 端到端（真 Redis）。
 *
 * <p>验证：{@link RedisEventBus#publish} 对 {@code @RegisteredEvent} 事件在 envelope 根注入 eventType/schemaVersion；
 * {@link IntegrationEventDeserializer} dual-path——versioned envelope 经 {@link GsonEventJsonCodec#decodeToLatest}
 * 升级到最新版本类（registry 升级链 + 类型路由），legacy/未注解 envelope 沿用 topic→TypeResolver 不升级。
 * 事件真发布到 Redis Stream、读回 envelope 再反序列化（不 mock）。</p>
 */
@Testcontainers
class RedisVersionedUpgradeIT {

    private static final String ETYPE = "p2-11.order.created";
    private static final String TOPIC = "p2-11-order-topic";
    private static final String PLAIN_TOPIC = "p2-11-plain-topic";

    @Container
    static final GenericContainer<?> REDIS = RedisContainerFixture.newContainer();

    private static LettuceConnectionFactory connectionFactory;
    private static StringRedisTemplate redisTemplate;
    private static RedisStreamService streamService;
    private static RedisStreamProperties properties;
    private static RedisEventBus eventBus;
    private static IntegrationEventDeserializer deserializer;
    private static IntegrationEventTypeResolver typeResolver;

    @BeforeAll
    static void setUpInfra() {
        RedisStandaloneConfiguration cfg = new RedisStandaloneConfiguration(
                REDIS.getHost(), REDIS.getMappedPort(RedisContainerFixture.REDIS_PORT));
        connectionFactory = new LettuceConnectionFactory(cfg);
        connectionFactory.afterPropertiesSet();
        redisTemplate = new StringRedisTemplate();
        redisTemplate.setDefaultSerializer(new StringRedisSerializer());
        redisTemplate.setConnectionFactory(connectionFactory);
        redisTemplate.afterPropertiesSet();
        streamService = new RedisStreamService(redisTemplate);
        properties = new RedisStreamProperties();

        // registry：v1/v2 + v1→v2 升级器（补 currency）；codec 经 registry.resolveForRead 升到最新
        EventUpgrader addCurrency = new EventUpgrader() {
            @Override
            public String eventType() {
                return ETYPE;
            }

            @Override
            public int fromVersion() {
                return 1;
            }

            @Override
            public String upgrade(String json) {
                JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
                obj.addProperty("currency", "CNY");
                return obj.toString();
            }
        };
        DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry(List.of(), new EventUpgraderFactory(List.of(addCurrency)));
        registry.register(ETYPE, 1, OrderV1.class);
        registry.register(ETYPE, 2, OrderV2.class);

        GsonEventJsonCodec codec = new GsonEventJsonCodec(null, registry);
        eventBus = new RedisEventBus(streamService, properties, codec);
        deserializer = new IntegrationEventDeserializer(codec);
        // legacy 路径用 TypeResolver（仅未注解/旧 envelope 需要）；versioned 路径走 eventType 不用它
        typeResolver = topic -> PLAIN_TOPIC.equals(topic) ? PlainEvent.class : null;
    }

    @AfterAll
    static void tearDownInfra() {
        if (connectionFactory != null) connectionFactory.destroy();
    }

    @BeforeEach
    void cleanStreams() {
        redisTemplate.delete(properties.buildStreamKey(TOPIC));
        redisTemplate.delete(properties.buildStreamKey(PLAIN_TOPIC));
    }

    @Test
    void versionedEnvelopeUpgradedToLatestOnConsume() {
        // P2-11 followup [P1]：用真实生产侧 DTO GenericIntegrationEventData.fromEvent——验证 type 字段已 transient
        // 不再 Gson 序列化抛错（DomainEventBatchProcessor + EventPublisherListener 即用此 DTO）
        eventBus.publish(GenericIntegrationEventData.fromEvent(new OrderV1("o1"))).join();

        String envelope = readLastEnvelope(properties.buildStreamKey(TOPIC));
        // 发布侧已注入版本字段（@RegisteredEvent v1）；不应有 "type":"…OrderV1" 字段（transient 跳过）
        assertThat(envelope).contains("\"eventType\":\"" + ETYPE + "\"").contains("\"schemaVersion\":1");
        assertThat(envelope).as("type 字段（Class<T>）经 transient 不应进 envelope").doesNotContain("\"type\":");

        ReceivedIntegrationEventData data = deserializer.deserialize(envelope, typeResolver);

        assertThat(data.getPayload()).as("versioned 分支升级到最新版本类").isInstanceOf(OrderV2.class);
        assertThat(((OrderV2) data.getPayload()).orderId).isEqualTo("o1");
        assertThat(((OrderV2) data.getPayload()).currency).as("v1→v2 升级器补入").isEqualTo("CNY");
    }

    @Test
    void unannotatedEventHasNoVersionFieldsAndUsesLegacyPath() {
        eventBus.publish(GenericIntegrationEventData.fromEvent(new PlainEvent("keep"))).join();

        String envelope = readLastEnvelope(properties.buildStreamKey(PLAIN_TOPIC));
        assertThat(envelope).as("未注解事件不注入版本字段").doesNotContain("schemaVersion");

        ReceivedIntegrationEventData data = deserializer.deserialize(envelope, typeResolver);

        assertThat(data.getPayload()).as("legacy 分支：topic→TypeResolver，不升级").isInstanceOf(PlainEvent.class);
        assertThat(((PlainEvent) data.getPayload()).name).isEqualTo("keep");
    }

    @Test
    void legacyEnvelopeWithoutVersionStillConsumable() {
        // P2-11 之前发布的在途/PEL envelope（无版本字段）必须照常消费（向后兼容）
        String legacy = "{\"eventId\":\"e-legacy\",\"timestamp\":\"2026-01-01T00:00:00Z\","
                + "\"payload\":{\"id\":\"e-legacy\",\"topic\":\"" + PLAIN_TOPIC + "\",\"raisedAt\":\"2026-01-01T00:00:00Z\"}}";

        ReceivedIntegrationEventData data = deserializer.deserialize(legacy, typeResolver);

        assertThat(data.getPayload()).isInstanceOf(PlainEvent.class);
        assertThat(data.getEventId()).isEqualTo("e-legacy");
    }

    @Test
    void versionedDecodeFailureLeavesPayloadNullAndDoesNotFallBackToLegacy() {
        // P2-11 followup [P1]：versioned envelope 配错 registry → decodeToLatest 失败时<b>不</b>退化到 legacy topic 路径
        // （否则会 silent data downgrade：按旧 topic class 解、丢失 upgrader 应补的字段）；payload 留 null，
        // listener 不 ACK 保留 PEL → recovery → DLQ。语义同「topic 未注册」。
        IntegrationEventDeserializer noRegistryDeserializer = new IntegrationEventDeserializer(new GsonEventJsonCodec());
        // 手工构造 versioned envelope 的 payload topic 指向 PLAIN_TOPIC（typeResolver 能解析 PlainEvent）——
        // 若错误地退化 legacy，payload 会被解到 PlainEvent（silent downgrade）；按预期应 payload 留 null
        String envelope = "{\"eventId\":\"e-bad\",\"timestamp\":\"2026-01-01T00:00:00Z\","
                + "\"eventType\":\"" + ETYPE + "\",\"schemaVersion\":1,"
                + "\"payload\":{\"id\":\"e-bad\",\"topic\":\"" + PLAIN_TOPIC + "\",\"raisedAt\":\"2026-01-01T00:00:00Z\"}}";

        ReceivedIntegrationEventData data = noRegistryDeserializer.deserialize(envelope, typeResolver);

        assertThat(data.getPayload()).as("versioned 失败<b>不</b>退化到 legacy；payload 留 null 让 listener 保 PEL → recovery → DLQ").isNull();
        assertThat(data.getEventId()).isEqualTo("e-bad");
    }

    private static String readLastEnvelope(String streamKey) {
        List<MapRecord<String, Object, Object>> records = redisTemplate.opsForStream().range(streamKey, Range.unbounded());
        assertThat(records).as("stream 应有已发布 entry").isNotEmpty();
        return records.get(records.size() - 1).getValue().values().iterator().next().toString();
    }

    // ---------- 测试事件 ----------

    @Subscribe(TOPIC)
    @RegisteredEvent(type = ETYPE, version = 1)
    public static class OrderV1 extends IntegrationEvent {
        public String orderId;

        public OrderV1() {
        }

        public OrderV1(String orderId) {
            this.orderId = orderId;
        }
    }

    @RegisteredEvent(type = ETYPE, version = 2)
    public static class OrderV2 extends IntegrationEvent {
        public String orderId;
        public String currency;

        public OrderV2() {
        }
    }

    @Subscribe(PLAIN_TOPIC)
    public static class PlainEvent extends IntegrationEvent {
        public String name;

        public PlainEvent() {
        }

        public PlainEvent(String name) {
            this.name = name;
        }
    }
}
