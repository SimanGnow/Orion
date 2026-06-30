package com.orion.it.event;

import com.orion.api.event.IntegrationEvent;
import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.bus.IntegrationEventBus;
import com.orion.eventbus.redis.config.OrionEventBusRedisAutoConfig;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import com.orion.it.fixture.RedisContainerFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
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
 * GA-4 验收 ②(c)：外部直接实现 {@code com.orion.api.event.IntegrationEvent}——default 兜底编译 + 运行。
 *
 * <p>P3-1a-2（ADR-0004 §2.1/§2.2）：{@code api.IntegrationEvent} 从 {@code Event} 的 sibling 收敛为
 * {@code DomainEvent} 的子接口（api 接口层级合并）。合并后继承新抽象父接口 {@code DomainEvent} 的
 * {@code getArId()} / {@code getVersion()}——外部直接实现 {@code api.IntegrationEvent} 且未实现这两个方法
 * 的代码会编译失败。本接口提供 {@code default ...{return null;}} 兜底，外部代码无需改动即可编译。
 *
 * <p><b>语义</b>：{@code null} = 非聚合派生的集成事件（{@code getArId()} / {@code getVersion()} 仅聚合事件有意义）。
 *
 * <p><b>验收链路</b>（[09-P3-1a-2 §GA-4 ②(c)]、[acceptance/p3-1a-2-type-hierarchy-merge.md]）：
 * <ul>
 *   <li>① 编译：{@link ExternalIntegrationEvent} 仅实现 {@code getId()} / {@code getRaisedAt()} / {@code getTopic()}，
 *       不实现 {@code getArId()} / {@code getVersion()}——依赖 default 兜底，编译通过</li>
 *   <li>② 运行：{@code defaultMethodsReturnNull()}——实例的 {@code getArId()} / {@code getVersion()} 返回 null，
 *       {@code getTopic()} 返回 "external.api.event"</li>
 *   <li>③ 发布：{@code externalIntegrationEvent_publishesToRedisStream()}——经 {@link IntegrationEventBus#publish}
 *       发布到 Redis Stream，stream key = {@code properties.buildStreamKey("external.api.event")} 至少一条 entry</li>
 * </ul>
 *
 * <p><b>覆盖的兼容路径</b>：外部 SDK / 业务方直接 {@code implements com.orion.api.event.IntegrationEvent}
 * （不继承 {@code core.event.integration.IntegrationEvent} 抽象基类）的代码，在 2.0-GA 下编译 + 运行不破坏。
 */
@SuppressWarnings("deprecation") // GA-4 ②(c)：com.orion.core.event.bus.IntegrationEventBus 已 @Deprecated（P1-4 迁移到 com.orion.event.bus），此处刻意验证旧类型注入仍可用
@DisplayName("GA-4 ②(c) 外部直接实现 api.IntegrationEvent——default 兜底编译+运行")
@SpringBootTest(classes = ExternalApiIntegrationEventIT.TestApp.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ExternalApiIntegrationEventIT {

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
        // new DefaultTopicResolver()（仅 api @Subscribe）→ ExternalIntegrationEvent 无 @Subscribe →
        // 回退 payload.getTopic() = "external.api.event"
    }

    @Autowired
    private IntegrationEventBus eventBus;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private RedisStreamProperties properties;

    @AfterEach
    void cleanupRedis() {
        // 避免跨测试方法 Redis stream 残留导致断言假绿
        redisTemplate.delete(redisTemplate.keys(properties.getStreamKeyPrefix() + "*"));
    }

    /**
     * ②：{@link ExternalIntegrationEvent} 的 default 兜底方法返回 null，{@code getTopic()} 返回显式值。
     *
     * <p>验证 ADR-0004 §2.1/§2.2 的 default 兜底语义：
     * 非聚合派生的集成事件 {@code getArId()} / {@code getVersion()} 返回 null。
     */
    @Test
    void defaultMethodsReturnNull() {
        ExternalIntegrationEvent event = new ExternalIntegrationEvent();

        assertThat(event.getArId())
                .as("default getArId() 应返回 null（非聚合集成事件语义）")
                .isNull();
        assertThat(event.getVersion())
                .as("default getVersion() 应返回 null（非聚合集成事件语义）")
                .isNull();
        assertThat(event.getTopic())
                .as("getTopic() 应返回显式值 external.api.event")
                .isEqualTo("external.api.event");
        assertThat(event.getId())
                .as("getId() 应返回非空 UUID 字符串")
                .isNotBlank();
        assertThat(event.getRaisedAt())
                .as("getRaisedAt() 应返回非空 Instant")
                .isNotNull();
    }

    /**
     * ③：外部直接实现 {@code api.IntegrationEvent} 的实例经 {@link IntegrationEventBus#publish} 发布到 Redis Stream。
     *
     * <p>验证 default 兜底不仅编译通过，运行期发布也正常——{@code RedisEventBus} 经
     * {@code TopicResolver}（无 @Subscribe / @Published）回退 {@code payload.getTopic()} = "external.api.event"，
     * stream key = {@code properties.buildStreamKey("external.api.event")}。
     */
    @Test
    void externalIntegrationEvent_publishesToRedisStream() {
        ExternalIntegrationEvent event = new ExternalIntegrationEvent();
        String eventId = "ga4-c-" + UUID.randomUUID();
        eventBus.publish(new TestEventData(eventId, event, Instant.now()));

        String streamKey = properties.buildStreamKey("external.api.event");
        assertThat(redisTemplate.opsForStream().size(streamKey))
                .as("Redis stream [%s] 应至少一条 entry（外部 api.IntegrationEvent 发布成功）", streamKey)
                .isGreaterThan(0);
    }

    /**
     * 外部直接实现 {@code com.orion.api.event.IntegrationEvent}——不继承 core 抽象基类。
     *
     * <p>仅实现 {@code getId()} / {@code getRaisedAt()} / {@code getTopic()}；
     * {@code getArId()} / {@code getVersion()} 依赖 api 接口的 default 兜底（返回 null）。
     * 这是 P3-1a-2 ADR-0004 §2.1/§2.2 的「外部直接实现」兼容模式。
     */
    static class ExternalIntegrationEvent implements IntegrationEvent {
        private final String id;
        private final Instant raisedAt;
        private final String topic;

        ExternalIntegrationEvent() {
            this.id = UUID.randomUUID().toString();
            this.raisedAt = Instant.now();
            this.topic = "external.api.event";
        }

        @Override
        public String getId() {
            return id;
        }

        @Override
        public Instant getRaisedAt() {
            return raisedAt;
        }

        @Override
        public String getTopic() {
            return topic;
        }
    }

    /**
     * IntegrationEventData 包装——type 参数为 {@link IntegrationEvent}（api 接口，非 core 抽象基类）。
     * 对齐 {@link PublishedTopicPublishIT} 的 TestEventData 模式，但 payload 类型是 api 接口。
     */
    private static class TestEventData implements IntegrationEventData<IntegrationEvent> {
        private final String eventId;
        private final IntegrationEvent payload;
        private final Instant timestamp;

        TestEventData(String eventId, IntegrationEvent payload, Instant timestamp) {
            this.eventId = eventId;
            this.payload = payload;
            this.timestamp = timestamp;
        }

        @Override
        public String getEventId() {
            return eventId;
        }

        @Override
        public IntegrationEvent getPayload() {
            return payload;
        }

        @Override
        public Instant getTimestamp() {
            return timestamp;
        }

        @Override
        public String getTopic() {
            return payload != null ? payload.getTopic() : null;
        }

        @Override
        public Class<IntegrationEvent> getType() {
            return payload != null ? (Class<IntegrationEvent>) payload.getClass() : IntegrationEvent.class;
        }
    }
}
