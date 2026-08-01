package com.orion.starter.kafka;

import com.orion.api.annotation.Published;
import com.orion.api.annotation.Subscribe;
import com.orion.api.event.Delivery;
import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.receive.EventTopicProvider;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.event.core.registry.RegisteredEvent;
import com.orion.eventbus.kafka.codec.GsonEventJsonCodec;
import com.orion.projection.Projection;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
import com.orion.spring.event.projection.AsyncProjectionRegistrar;
import jakarta.persistence.EntityManager;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringSerializer;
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
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C3a 验收② 停—投—续：真 Kafka + 真 MySQL + 生产 AutoConfig 链。
 *
 * <p>严格顺序（review followup #2 F7）：
 * <ol>
 *   <li>波①：独立 producer <b>显式 partition 0/1</b> 写入 → 投影 + checkpoint</li>
 *   <li>停：关闭 ctx1（消费者停）</li>
 *   <li>投：ctx2 创建前，独立 producer 向 p0/p1 写入停机期事件（backlog）</li>
 *   <li>续：启动 ctx2，从已提交 offset 续传；停机期事件各投影 1 次；波①不重复；
 *       checkpoint shard 精确为 {@code kafka:topic:0} 与 {@code kafka:topic:1}；
 *       AdminClient 断言 group offset 推进</li>
 * </ol>
 * </p>
 *
 * <p>落点 = starter-kafka（Redis-free），避 IT 模块双 broker 守卫。</p>
 */
@Testcontainers
@DisplayName("C3a 验收②：Kafka 停-投-续 + 多 partition checkpoint")
class AsyncProjectionCheckpointResumeIT {

    static final int PARTITIONS = 2;
    static final String TOPIC = "c3a.checkpoint.resume";
    static final String GROUP = "c3a-checkpoint-resume";
    static final String SHARD_0 = "kafka:" + TOPIC + ":0";
    static final String SHARD_1 = "kafka:" + TOPIC + ":1";
    static final EventJsonCodec CODEC = new GsonEventJsonCodec();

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
    @DisplayName("停-投-续：停机期 backlog 两 partition 续传；波①不重复；精确 shard + group offset")
    void stopPublishResume_multiPartitionNoSkipNoDouble() throws Exception {
        ResumeEvent wave1P0 = new ResumeEvent("wave1-p0");
        ResumeEvent wave1P1 = new ResumeEvent("wave1-p1");
        ResumeEvent downtimeP0 = new ResumeEvent("downtime-p0");
        ResumeEvent downtimeP1 = new ResumeEvent("downtime-p1");

        RecordMetadata md1p0;
        RecordMetadata md1p1;
        long offsetAfterWave1P0;
        long offsetAfterWave1P1;

        // --- 波①：运行中消费者 + 显式 partition 写入 ---
        try (ConfigurableApplicationContext ctx1 = startApp()) {
            assertThat(ctx1.getBean(AsyncProjectionRegistrar.class)).isNotNull();
            assertThat(ctx1.getBean(IntegrationEventHandlerInvoker.class)).isNotNull();
            ResumeProjection projection = ctx1.getBean(ResumeProjection.class);

            md1p0 = produceToPartition(0, wave1P0);
            md1p1 = produceToPartition(1, wave1P1);
            assertThat(md1p0.partition()).isEqualTo(0);
            assertThat(md1p1.partition()).isEqualTo(1);

            Awaitility.await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(200))
                    .untilAsserted(() -> {
                        assertThat(projection.count(wave1P0.getId())).as("波① p0 投影").isEqualTo(1);
                        assertThat(projection.count(wave1P1.getId())).as("波① p1 投影").isEqualTo(1);
                        assertThat(checkpointShards(ctx1))
                                .as("波① 后两 shard 精确落库")
                                .containsExactlyInAnyOrder(SHARD_0, SHARD_1);
                        assertThat(checkpointPosition(ctx1, SHARD_0))
                                .isEqualTo(Long.toString(md1p0.offset()));
                        assertThat(checkpointPosition(ctx1, SHARD_1))
                                .isEqualTo(Long.toString(md1p1.offset()));
                    });

            // group offset 已提交（下一可读位置 = 已消费 offset+1）
            Awaitility.await().atMost(Duration.ofSeconds(10)).pollInterval(Duration.ofMillis(200))
                    .untilAsserted(() -> {
                        assertThat(committedOffset(0)).isGreaterThan(md1p0.offset());
                        assertThat(committedOffset(1)).isGreaterThan(md1p1.offset());
                    });
            offsetAfterWave1P0 = committedOffset(0);
            offsetAfterWave1P1 = committedOffset(1);
        }
        // ctx1 已关闭：消费者停

        // --- 投：停机窗口（ctx2 尚未创建）独立 producer 写入 backlog ---
        RecordMetadata mdDown0 = produceToPartition(0, downtimeP0);
        RecordMetadata mdDown1 = produceToPartition(1, downtimeP1);
        assertThat(mdDown0.partition()).isEqualTo(0);
        assertThat(mdDown1.partition()).isEqualTo(1);
        assertThat(mdDown0.offset()).as("停机期 p0 在波① 之后").isGreaterThanOrEqualTo(offsetAfterWave1P0);
        assertThat(mdDown1.offset()).as("停机期 p1 在波① 之后").isGreaterThanOrEqualTo(offsetAfterWave1P1);

        // --- 续：启动 ctx2，从已提交 offset 消费停机期 backlog ---
        try (ConfigurableApplicationContext ctx2 = startApp()) {
            ResumeProjection projection = ctx2.getBean(ResumeProjection.class);

            Awaitility.await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(200))
                    .untilAsserted(() -> {
                        // 波① 不重投影（offset 续传不重放；即使重放也会被 received_event 挡，计数仍 0）
                        assertThat(projection.count(wave1P0.getId()))
                                .as("波① p0 续后不得再投影").isZero();
                        assertThat(projection.count(wave1P1.getId()))
                                .as("波① p1 续后不得再投影").isZero();
                        // 停机期 backlog 两 partition 各一次（证明续传无跳过）
                        assertThat(projection.count(downtimeP0.getId()))
                                .as("停机期 p0 须投影一次").isEqualTo(1);
                        assertThat(projection.count(downtimeP1.getId()))
                                .as("停机期 p1 须投影一次").isEqualTo(1);
                        assertThat(checkpointShards(ctx2))
                                .containsExactlyInAnyOrder(SHARD_0, SHARD_1);
                        assertThat(checkpointPosition(ctx2, SHARD_0))
                                .isEqualTo(Long.toString(mdDown0.offset()));
                        assertThat(checkpointPosition(ctx2, SHARD_1))
                                .isEqualTo(Long.toString(mdDown1.offset()));
                    });

            Awaitility.await().atMost(Duration.ofSeconds(10)).pollInterval(Duration.ofMillis(200))
                    .untilAsserted(() -> {
                        assertThat(committedOffset(0))
                                .as("group offset p0 越过停机期消息")
                                .isGreaterThan(mdDown0.offset());
                        assertThat(committedOffset(1))
                                .as("group offset p1 越过停机期消息")
                                .isGreaterThan(mdDown1.offset());
                    });
        }
    }

    /** 独立 producer，显式 partition（不经 bus key-hash）。 */
    private static RecordMetadata produceToPartition(int partition, ResumeEvent payload) throws Exception {
        Properties properties = new Properties();
        properties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        properties.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        properties.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        properties.put(ProducerConfig.ACKS_CONFIG, "all");
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(properties)) {
            String value = CODEC.encode(new ResumeEventData(payload));
            ProducerRecord<String, String> record =
                    new ProducerRecord<>(TOPIC, partition, payload.getArId(), value);
            return producer.send(record).get(15, TimeUnit.SECONDS);
        }
    }

    private static long committedOffset(int partition) throws Exception {
        try (AdminClient admin = AdminClient.create(Map.of(
                AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            Map<TopicPartition, OffsetAndMetadata> offsets =
                    admin.listConsumerGroupOffsets(GROUP).partitionsToOffsetAndMetadata().get(15, TimeUnit.SECONDS);
            OffsetAndMetadata meta = offsets.get(new TopicPartition(TOPIC, partition));
            return meta == null ? -1L : meta.offset();
        }
    }

    private ConfigurableApplicationContext startApp() {
        Map<String, Object> props = new HashMap<>();
        props.put("spring.datasource.url", MYSQL.getJdbcUrl());
        props.put("spring.datasource.username", MYSQL.getUsername());
        props.put("spring.datasource.password", MYSQL.getPassword());
        props.put("spring.jpa.hibernate.ddl-auto", "update");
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

    private static String checkpointPosition(ConfigurableApplicationContext ctx, String shard) {
        TransactionTemplate tx = ctx.getBean(TransactionTemplate.class);
        return tx.execute(status -> {
            EntityManager em = ctx.getBean(EntityManager.class);
            return em.createQuery(
                            "SELECT e.lastProcessedPosition FROM ProjectionCheckpointEntity e "
                                    + "WHERE e.projectionName = :n AND e.shard = :s",
                            String.class)
                    .setParameter("n", "ResumeProjection")
                    .setParameter("s", shard)
                    .getSingleResult();
        });
    }

    // --- App ---

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class TestApp {

        @Bean
        @Primary
        EventTopicProvider topicProvider() {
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
    @Published(delivery = Delivery.DISTRIBUTED, topic = TOPIC)
    @RegisteredEvent(type = TOPIC, version = 1)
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
        private final Instant timestamp;

        ResumeEventData(ResumeEvent payload) {
            this.payload = payload;
            this.eventId = "env-" + UUID.randomUUID();
            this.timestamp = Instant.now();
        }

        @Override
        public String getEventId() {
            return eventId;
        }

        @Override
        public Instant getTimestamp() {
            return timestamp;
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
