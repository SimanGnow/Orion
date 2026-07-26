package com.orion.starter.redis;

import com.orion.api.annotation.Subscribe;
import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.core.event.integration.IntegrationHandler;
import com.orion.event.bus.IntegrationEventBus;
import com.orion.event.core.integration.IntegrationEventConsumer;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.eventbus.redis.RedisEventBus;
import com.orion.eventbus.redis.RedisStreamListener;
import com.orion.eventbus.redis.RedisStreamPendingRecoveryScheduler;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.stream.StreamMessageListenerContainer;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2.1-C6c #13：starter-redis 组合装配回归（全量自动发现 + 真 Redis/MySQL 容器）。
 *
 * <p><b>断言组 A（#13 业务 RED）</b>：{@code @EnableAutoConfiguration} 全量发现（真实
 * AutoConfiguration 排序器）+ starter-jpa 在场（提供 {@code IntegrationEventConsumer}）时，
 * Redis 消费组件（listenerContainer / RedisStreamListener / RedisStreamPendingRecoveryScheduler）
 * 必须在场。afterName 缺失时 Redis 侧条件早于 {@code OrionJpaStarterAutoConfig} 求值
 * （字母序 {@code com.orion.eventbus.redis} &lt; {@code com.orion.starter.jpa}，且发布配置
 * {@code @AutoConfigureBefore(OrionAutoConfig)} 链）→ 消费组件静默缺席，本断言确定性红。
 *
 * <p><b>禁止</b>：手工 {@code @ImportAutoConfiguration} 指定顺序（掩盖时序缺陷）；
 * 手注 {@code IntegrationEventConsumer} fixture（该 bean 必须只经 starter-jpa 自动配置提供，
 * 否则 RED 消失）。全量发现消费侧先例：starter-kafka {@code AsyncProjectionCheckpointResumeIT}。
 *
 * <p>设计依据：{@code docs/superpowers/specs/2026-07-26-c6c-redis-projection-fidelity-design.md} §3。
 */
@Testcontainers
@DisplayName("2.1-C6c #13：starter-redis 全量自动发现装配回归")
class StarterRedisBootIT {

    static final String TOPIC = "c6c.starter.redis.boot";

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(
            DockerImageName.parse("redis:7.2-alpine"))
            .withExposedPorts(6379);

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer(DockerImageName.parse("mysql:8.4.0"))
            .withDatabaseName("orion_it").withUsername("orion").withPassword("orion");

    @Test
    @DisplayName("#13：全量自动发现下消费组件必须在场（修复前确定性红）+ 冒烟消费落 received_event")
    void fullDiscoveryAssemblesRedisConsumerComponents() {
        try (ConfigurableApplicationContext ctx = startApp(TestApp.class)) {
            assertThat(ctx.getBeanNamesForType(StreamMessageListenerContainer.class))
                    .as("listenerContainer：afterName 缺失时条件早于 starter-jpa 求值 → 静默缺席")
                    .isNotEmpty();
            assertThat(ctx.getBeanNamesForType(RedisStreamListener.class))
                    .as("redisStreamListener 应经消费装配在场")
                    .isNotEmpty();
            assertThat(ctx.getBeanNamesForType(RedisStreamPendingRecoveryScheduler.class))
                    .as("PEL recovery scheduler 应经消费装配在场")
                    .isNotEmpty();

            // 冒烟：真实 publish → 真容器消费 → 生产 invoker（starter-jpa）→ received_event 落行。
            // 注意：received_event 持久化键 = payload.getId()（IntegrationEventHandlerInvoker L118，
            // ReceivedEvent L58），非 envelope eventId——按 payload id 断言。
            String eventId = "c6c-boot-smoke-" + UUID.randomUUID();
            C6cBootEvent payload = new C6cBootEvent();
            SmokeHandler handler = ctx.getBean(SmokeHandler.class);
            ctx.getBean(IntegrationEventBus.class)
                    .publish(new C6cBootEventData(eventId, payload, Instant.now()))
                    .join();
            JdbcTemplate jdbc = new JdbcTemplate(ctx.getBean(DataSource.class));
            Awaitility.await().atMost(Duration.ofSeconds(10)).pollInterval(Duration.ofMillis(200))
                    .untilAsserted(() -> {
                        assertThat(handler.invoked.get())
                                .as("typed handler 应被真实消费链路恰好调用一次（双注册会双派发）")
                                .isEqualTo(1);
                        assertThat(jdbc.queryForObject(
                                "SELECT COUNT(*) FROM received_event WHERE event_id = ?",
                                Integer.class, payload.getId()))
                                .as("received_event 应由生产 invoker 事务落行（键=payload.getId()）")
                                .isEqualTo(1);
                    });
        }
    }

    @Test
    @DisplayName("正向边界：无 starter-jpa（无 IntegrationEventConsumer）时消费组件优雅缺席、发布组件仍在")
    void publishOnlyCompositionKeepsConsumerComponentsAbsent() {
        try (ConfigurableApplicationContext ctx = startApp(TestApp.class,
                Map.of("spring.autoconfigure.exclude", "com.orion.starter.jpa.OrionJpaStarterAutoConfig"))) {
            assertThat(ctx.getBeanNamesForType(IntegrationEventConsumer.class))
                    .as("排除 starter-jpa 后无消费者 bean（前提）").isEmpty();
            assertThat(ctx.getBeanNamesForType(StreamMessageListenerContainer.class))
                    .as("消费组件应优雅缺席（按需激活语义不破）").isEmpty();
            assertThat(ctx.getBeanNamesForType(RedisStreamListener.class)).isEmpty();
            assertThat(ctx.getBeanNamesForType(RedisStreamPendingRecoveryScheduler.class)).isEmpty();
            assertThat(ctx.getBean(IntegrationEventBus.class))
                    .as("发布组件仍在：RedisEventBus 抢先 NoOp")
                    .isInstanceOf(RedisEventBus.class);
        }
    }

    /** 全量自动发现启动（镜像 AsyncProjectionCheckpointResumeIT.startApp 属性集，Kafka 段换 Redis 段）。 */
    private static ConfigurableApplicationContext startApp(Class<?> app) {
        return startApp(app, Map.of());
    }

    private static ConfigurableApplicationContext startApp(Class<?> app, Map<String, Object> extraProps) {
        Map<String, Object> props = new HashMap<>(extraProps);
        props.put("spring.data.redis.host", REDIS.getHost());
        props.put("spring.data.redis.port", REDIS.getMappedPort(6379));
        props.put("spring.datasource.url", MYSQL.getJdbcUrl());
        props.put("spring.datasource.username", MYSQL.getUsername());
        props.put("spring.datasource.password", MYSQL.getPassword());
        props.put("spring.jpa.hibernate.ddl-auto", "update");
        props.put("spring.jpa.show-sql", "false");
        props.put("spring.main.web-application-type", "none");
        props.put("orion.redis.stream.consumer-group", "c6c-starter-boot");
        props.put("orion.outbox.enabled", "false");
        props.put("orion.jpa.domain-repository", "com.orion.starter.redis.__no_domain__");
        return new SpringApplicationBuilder(app).properties(props).run();
    }

    /**
     * 全量自动发现 TestApp：OutboxJpa 旁路 mock 五件套镜像 AsyncProjectionCheckpointResumeIT
     * （starter-jpa 拉入 outbox-jpa 装配，BootIT 不测 outbox，mock 断开容器外依赖）。
     */
    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class TestApp {

        @Bean
        @Primary
        IntegrationEventTopicProvider topicProvider() {
            return () -> Set.of(TOPIC);
        }

        @Bean
        @Primary
        IntegrationEventTypeResolver typeResolver() {
            return topic -> TOPIC.equals(topic) ? C6cBootEvent.class : null;
        }

        /**
         * 冒烟 handler——只声明为 bean。全量发现下由 starter-core {@code CoreEventConfig}（L151-153）
         * 自动把所有 {@code IntegrationHandler} bean 注册进生产 invoker；再手动
         * {@code registerHandler} 会<b>双注册 → 单次投递双派发</b>（本 IT 初版踩坑实录）。
         * RedisStreamFidelityIT 的手动注册仅适用于无 starter-core 装配的选择性加载上下文。
         */
        @Bean
        SmokeHandler smokeHandler() {
            return new SmokeHandler();
        }

        @Bean
        com.orion.outbox.jpa.repository.OutboxEventRepository outboxEventRepository() {
            return org.mockito.Mockito.mock(com.orion.outbox.jpa.repository.OutboxEventRepository.class);
        }

        @Bean
        com.orion.core.outbox.OutboxEventFactory outboxEventFactory() {
            return org.mockito.Mockito.mock(com.orion.core.outbox.OutboxEventFactory.class);
        }

        @Bean
        com.orion.outbox.core.service.OutboxEventService outboxEventService() {
            return org.mockito.Mockito.mock(com.orion.outbox.core.service.OutboxEventService.class);
        }

        @Bean
        com.orion.outbox.core.port.WorkerIdGenerator workerIdGenerator() {
            return org.mockito.Mockito.mock(com.orion.outbox.core.port.WorkerIdGenerator.class);
        }

        @Bean
        com.orion.event.bus.EventBus eventBusMock() {
            return org.mockito.Mockito.mock(com.orion.event.bus.EventBus.class);
        }
    }

    // ---------- 冒烟 fixture（事件三件套 + 计数 handler，镜像 RedisStreamFidelityIT） ----------

    @Subscribe(TOPIC)
    public static class C6cBootEvent extends IntegrationEvent {
        public C6cBootEvent() {
            super();
        }
    }

    public static class C6cBootEventData implements IntegrationEventData<C6cBootEvent> {
        private final String eventId;
        private final C6cBootEvent payload;
        private final Instant timestamp;

        public C6cBootEventData(String eventId, C6cBootEvent payload, Instant timestamp) {
            this.eventId = eventId;
            this.payload = payload;
            this.timestamp = timestamp;
        }

        @Override public String getEventId() { return eventId; }
        @Override public C6cBootEvent getPayload() { return payload; }
        @Override public Instant getTimestamp() { return timestamp; }
        @Override public String getTopic() { return TOPIC; }
        @Override public Class<C6cBootEvent> getType() { return C6cBootEvent.class; }
    }

    public static class SmokeHandler implements IntegrationHandler<C6cBootEvent> {
        final AtomicInteger invoked = new AtomicInteger();

        @Override
        public void handle(C6cBootEvent integrationEvent) {
            invoked.incrementAndGet();
        }
    }
}
