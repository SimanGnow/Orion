package com.orion.it.redis;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.transport.EventTransport;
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
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.resps.StreamEntry;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = RedisNeutralPublisherFidelityIT.TestApp.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = "orion.redis.stream.stream-key-prefix=u3:neutral:")
class RedisNeutralPublisherFidelityIT {

    private static final Instant RAISED_AT = Instant.parse("2026-07-31T12:00:00Z");
    private static final String TOPIC = "orders.redis.fidelity";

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
    private EventTransport eventTransport;

    @Autowired
    private RedisStreamProperties properties;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @AfterEach
    void cleanupRedis() {
        redisTemplate.delete(redisTemplate.keys(properties.getStreamKeyPrefix() + "*"));
    }

    @Test
    void productionAdapterPublishesCanonicalEnvelopeToTheRealStream() {
        RedisFidelityEvent payload = new RedisFidelityEvent(
                "event-redis-fidelity", "aggregate-redis", RAISED_AT, "accepted");
        OutboxDelivery delivery = new OutboxDelivery(
                new TestEventEnvelope(payload.getId(), payload, payload.getRaisedAt()),
                Channel.DISTRIBUTED,
                "redis",
                TOPIC,
                payload.getArId(),
                "orders.redis.published",
                5,
                "redis-origin");

        eventTransport.send(delivery);

        String streamKey = properties.buildStreamKey(TOPIC);
        try (Jedis jedis = RedisContainerFixture.newClient(REDIS)) {
            List<StreamEntry> entries = jedis.xrange(streamKey, "-", "+");
            assertThat(entries).singleElement().satisfies(entry -> {
                assertThat(entry.getFields()).hasSize(1);
                String json = entry.getFields().values().iterator().next();
                assertCanonicalEnvelope(JsonParser.parseString(json).getAsJsonObject());
            });
        }
    }

    private static void assertCanonicalEnvelope(JsonObject root) {
        assertThat(root.get("eventId").getAsString()).isEqualTo("event-redis-fidelity");
        assertThat(root.get("timestamp").getAsString()).isEqualTo(RAISED_AT.toString());
        assertThat(root.get("eventType").getAsString()).isEqualTo("orders.redis.published");
        assertThat(root.get("schemaVersion").getAsInt()).isEqualTo(5);
        assertThat(root.get("topic").getAsString()).isEqualTo(TOPIC);
        assertThat(root.get("partitionKey").getAsString()).isEqualTo("aggregate-redis");
        assertThat(root.get("originConsumerId").getAsString()).isEqualTo("redis-origin");
        assertThat(root.getAsJsonObject("payload").get("status").getAsString())
                .isEqualTo("accepted");
        assertThat(root.has("channel")).isFalse();
        assertThat(root.has("transportTarget")).isFalse();
    }

    private record RedisFidelityEvent(String id, String arId, Instant raisedAt, String status)
            implements DomainEvent {
        @Override
        public String getId() {
            return id;
        }

        @Override
        public String getArId() {
            return arId;
        }

        @Override
        public Instant getRaisedAt() {
            return raisedAt;
        }

        @Override
        public Long getVersion() {
            return 1L;
        }
    }

    private record TestEventEnvelope(String eventId, DomainEvent payload, Instant timestamp)
            implements DomainEventEnvelope<DomainEvent> {
        @Override
        public String getEventId() {
            return eventId;
        }

        @Override
        public DomainEvent getPayload() {
            return payload;
        }

        @Override
        public Instant getTimestamp() {
            return timestamp;
        }

        @Override
        public String getArId() {
            return payload.getArId();
        }
    }
}
