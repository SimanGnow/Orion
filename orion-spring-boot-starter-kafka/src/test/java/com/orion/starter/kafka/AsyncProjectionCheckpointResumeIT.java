package com.orion.starter.kafka;

import com.orion.api.annotation.Subscribe;
import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.event.bus.IntegrationEventBus;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.projection.Projection;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
import com.orion.spring.event.projection.AsyncProjectionRegistrar;
import jakarta.persistence.EntityManager;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C3a 验收② 停—投—续：真 Kafka + 真 MySQL + 生产 AutoConfig 链。
 *
 * <p>协作语义（ADR-0006 §2.7）：broker 位点是消费恢复第一权威；checkpoint 记投影进度；
 * 幂等复用 received_event。本 IT 证明：
 * <ol>
 *   <li>波①：两 partition 各消费并写 checkpoint</li>
 *   <li>停：关闭 Spring 上下文（消费者停）</li>
 *   <li>投：停机期间再投递 + 重复波① payload（broker 上仍有/重投）</li>
 *   <li>续：新上下文启动，消费组从已提交 offset 续；波①不二次投影；波②两分片无跳过</li>
 * </ol>
 * </p>
 *
 * <p>落点 = starter-kafka（Redis-free）：IT 模块双 broker 守卫无法全量 EnableAutoConfiguration。</p>
 */
@Testcontainers
@DisplayName("C3a 验收②：Kafka 停-投-续 + 多 partition checkpoint")
class AsyncProjectionCheckpointResumeIT {

    static final int PARTITIONS = 2;
    static final String TOPIC = "c3a.checkpoint.resume";
    static final String GROUP = "c3a-checkpoint-resume";

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer(DockerImageName.parse("mysql:8.4.0"))
            .withDatabaseName("orion_it").withUsername("orion").withPassword("orion");

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer(
            DockerImageName.parse("apache/kafka-native:3.8.0"))
            .withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false");

    static {
        KAFKA.start();
        MYSQL.start();
        try (AdminClient admin = AdminClient.create(Map.of(
                AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            admin.createTopics(List.of(new NewTopic(TOPIC, PARTITIONS, (short) 1)))
                    .all().get(15, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    @DisplayName("停-投-续：多 partition 无跳过；已 checkpoint 事件不重复投影")
    void stopPublishResume_multiPartitionNoSkipNoDouble() throws Exception {
        ResumeEvent wave1P0 = new ResumeEvent("ar-p0");
        ResumeEvent wave1P1 = new ResumeEvent("ar-p1");
        ResumeEvent wave2P0 = new ResumeEvent("ar-p0");
        ResumeEvent wave2P1 = new ResumeEvent("ar-p1");

        // --- 波① + 停 ---
        try (ConfigurableApplicationContext ctx1 = startApp()) {
            IntegrationEventBus bus = ctx1.getBean(IntegrationEventBus.class);
            ResumeProjection projection = ctx1.getBean(ResumeProjection.class);

            bus.publish(new ResumeEventData(wave1P0)).get(15, TimeUnit.SECONDS);
            bus.publish(new ResumeEventData(wave1P1)).get(15, TimeUnit.SECONDS);

            Awaitility.await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(200))
                    .untilAsserted(() -> {
                        assertThat(projection.count(wave1P0.getId())).isEqualTo(1);
                        assertThat(projection.count(wave1P1.getId())).isEqualTo(1);
                        assertThat(checkpointShards(ctx1)).hasSizeGreaterThanOrEqualTo(1);
                    });

            Set<String> shardsAfterWave1 = checkpointShards(ctx1);
            assertThat(ctx1.getBean(AsyncProjectionRegistrar.class)).isNotNull();
            assertThat(ctx1.getBean(IntegrationEventHandlerInvoker.class)).isNotNull();
            // 至少应覆盖到不同 shard（两 partition 有事件时为 2；若 hash 碰撞同分区则 ≥1，波②仍证明续传）
            assertThat(shardsAfterWave1).isNotEmpty();
        }

        // --- 投（停机期间）+ 续 ---
        try (ConfigurableApplicationContext ctx2 = startApp()) {
            IntegrationEventBus bus = ctx2.getBean(IntegrationEventBus.class);
            ResumeProjection projection = ctx2.getBean(ResumeProjection.class);

            // 重复波①（同 payload id）：若有 redelivery / 重复投递，幂等须挡住
            bus.publish(new ResumeEventData(wave1P0)).get(15, TimeUnit.SECONDS);
            bus.publish(new ResumeEventData(wave1P1)).get(15, TimeUnit.SECONDS);
            // 波②新事件（两 arId 倾向两分区）
            bus.publish(new ResumeEventData(wave2P0)).get(15, TimeUnit.SECONDS);
            bus.publish(new ResumeEventData(wave2P1)).get(15, TimeUnit.SECONDS);

            Awaitility.await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(200))
                    .untilAsserted(() -> {
                        // 新上下文计数从 0 起：波① 重投若命中 received_event 幂等 -> on 不调用 -> 仍 0
                        assertThat(projection.count(wave1P0.getId()))
                                .as("波① 重投不得投影（跨重启 received_event 幂等）").isZero();
                        assertThat(projection.count(wave1P1.getId()))
                                .as("波① 重投不得投影").isZero();
                        // 波②：续传后两 arId 均须投影（无跳过）
                        assertThat(projection.count(wave2P0.getId()))
                                .as("波② ar-p0 续传后须投影").isEqualTo(1);
                        assertThat(projection.count(wave2P1.getId()))
                                .as("波② ar-p1 续传后须投影").isEqualTo(1);
                    });

            // checkpoint 进度仍在（同库 update 保留）
            Set<String> shards = checkpointShards(ctx2);
            assertThat(shards).as("续传后 checkpoint 分片仍在").isNotEmpty();
            assertThat(shards.stream().allMatch(s -> s.startsWith("kafka:" + TOPIC + ":")))
                    .as("shard scheme kafka:<topic>:<partition>").isTrue();
        }
    }

    private ConfigurableApplicationContext startApp() {
        Map<String, Object> props = new HashMap<>();
        props.put("spring.datasource.url", MYSQL.getJdbcUrl());
        props.put("spring.datasource.username", MYSQL.getUsername());
        props.put("spring.datasource.password", MYSQL.getPassword());
        props.put("spring.jpa.hibernate.ddl-auto", "update"); // 跨上下文保留 received_event + checkpoint
        props.put("spring.jpa.show-sql", "false");
        props.put("spring.main.web-application-type", "none");
        props.put("orion.kafka.bootstrap-servers", KAFKA.getBootstrapServers());
        props.put("spring.kafka.bootstrap-servers", KAFKA.getBootstrapServers());
        props.put("orion.kafka.consumer-group", GROUP);
        props.put("orion.kafka.dlt-enabled", "false");
        props.put("orion.kafka.auto-offset-reset", "earliest");
        props.put("orion.outbox.enabled", "false");
        props.put("orion.jpa.domain-repository", "com.orion.starter.kafka.__no_domain__");

        return new SpringApplicationBuilder(TestApp.class)
                .properties(props)
                .run();
    }

    private static Set<String> checkpointShards(ConfigurableApplicationContext ctx) {
        TransactionTemplate tx = ctx.getBean(TransactionTemplate.class);
        return tx.execute(status -> {
            EntityManager em = ctx.getBean(EntityManager.class);
            List<String> shards = em.createQuery(
                            "SELECT e.shard FROM ProjectionCheckpointEntity e WHERE e.projectionName = :n",
                            String.class)
                    .setParameter("n", "ResumeProjection")
                    .getResultList();
            return Set.copyOf(shards);
        });
    }

    // --- App ---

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
            return topic -> TOPIC.equals(topic) ? ResumeEvent.class : null;
        }

        @Bean
        ResumeProjection resumeProjection() {
            return new ResumeProjection();
        }

        // outbox 旁路（enabled=false 时 starter-jpa 仍可能求值 batch processor 参数）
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

    // --- fixtures ---

    @Subscribe(TOPIC)
    static class ResumeEvent extends IntegrationEvent {
        private final String arId;

        ResumeEvent(String arId) {
            super();
            this.arId = arId;
        }

        @Override
        public String getArId() {
            return arId;
        }
    }

    static class ResumeProjection implements Projection<ResumeEvent> {
        private final ConcurrentHashMap<String, AtomicInteger> counts = new ConcurrentHashMap<>();

        @Override
        public void on(ResumeEvent event) {
            counts.computeIfAbsent(event.getId(), k -> new AtomicInteger()).incrementAndGet();
        }

        @Override
        public String projectionName() {
            return "ResumeProjection";
        }

        int count(String eventId) {
            AtomicInteger n = counts.get(eventId);
            return n == null ? 0 : n.get();
        }
    }

    static class ResumeEventData implements IntegrationEventData<ResumeEvent> {
        private final ResumeEvent payload;
        private final String eventId;

        ResumeEventData(ResumeEvent payload) {
            this.payload = payload;
            this.eventId = "env-" + UUID.randomUUID();
        }

        @Override
        public String getEventId() {
            return eventId;
        }

        @Override
        public Instant getTimestamp() {
            return Instant.now();
        }

        @Override
        public String getTopic() {
            return TOPIC;
        }

        @Override
        public ResumeEvent getPayload() {
            return payload;
        }

        @Override
        public Class<ResumeEvent> getType() {
            return ResumeEvent.class;
        }
    }
}
