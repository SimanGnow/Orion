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
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C3b 验收①：聚合内有序（ADR-0006 §2.10）。
 *
 * <p>不新增投影侧重排 SPI——复用 Kafka {@code partitionKey=arId} 同分区保序。
 * 断言 {@link Projection#on} 接收顺序与发布顺序一致；多分区主题下同 key 落同一分区（排除单分区巧合）。</p>
 *
 * <p>落点 starter-kafka（Redis-free），与 K6 Fidelity / C3a ResumeIT 一致。</p>
 */
@Testcontainers
@DisplayName("C3b：异步投影聚合内有序（partitionKey）")
class AsyncProjectionOrderingIT {

    static final int PARTITIONS = 3;
    static final String TOPIC = "c3b.projection.order";
    static final String GROUP = "c3b-projection-order";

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
    @DisplayName("① 同 arId 三事件：Projection.on 按发布序；同 key 落同一 partition")
    void sameArId_projectionOnPreservesPublishOrder() throws Exception {
        try (ConfigurableApplicationContext ctx = startApp()) {
            assertThat(ctx.getBean(AsyncProjectionRegistrar.class)).isNotNull();
            assertThat(ctx.getBean(IntegrationEventHandlerInvoker.class)).isNotNull();

            IntegrationEventBus bus = ctx.getBean(IntegrationEventBus.class);
            OrderingProjection projection = ctx.getBean(OrderingProjection.class);

            String arId = "ar-" + UUID.randomUUID();
            OrderEvent e1 = new OrderEvent(arId, 1);
            OrderEvent e2 = new OrderEvent(arId, 2);
            OrderEvent e3 = new OrderEvent(arId, 3);
            String id1 = e1.getId(), id2 = e2.getId(), id3 = e3.getId();

            bus.publish(new OrderEventData(e1)).get(15, TimeUnit.SECONDS);
            bus.publish(new OrderEventData(e2)).get(15, TimeUnit.SECONDS);
            bus.publish(new OrderEventData(e3)).get(15, TimeUnit.SECONDS);

            Awaitility.await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(200))
                    .untilAsserted(() -> assertThat(projection.receivedOrder)
                            .as("同 partitionKey(arId) → 同分区 → Projection.on 保序")
                            .containsSubsequence(id1, id2, id3));

            assertThat(partitionsOfKey(arId))
                    .as("同 arId 的 3 条 record 落同一分区（%d 分区主题，非单分区巧合）", PARTITIONS)
                    .hasSize(1);
        }
    }

    @Test
    @DisplayName("① 跨 arId：两聚合均可投影完成（不要求跨聚合全序）")
    void differentArIds_bothProjectedWithoutGlobalOrderRequirement() throws Exception {
        try (ConfigurableApplicationContext ctx = startApp()) {
            IntegrationEventBus bus = ctx.getBean(IntegrationEventBus.class);
            OrderingProjection projection = ctx.getBean(OrderingProjection.class);

            OrderEvent a1 = new OrderEvent("ar-A-" + UUID.randomUUID(), 1);
            OrderEvent b1 = new OrderEvent("ar-B-" + UUID.randomUUID(), 1);
            OrderEvent a2 = new OrderEvent(a1.getArId(), 2);

            bus.publish(new OrderEventData(a1)).get(15, TimeUnit.SECONDS);
            bus.publish(new OrderEventData(b1)).get(15, TimeUnit.SECONDS);
            bus.publish(new OrderEventData(a2)).get(15, TimeUnit.SECONDS);

            Awaitility.await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(200))
                    .untilAsserted(() -> {
                        assertThat(projection.receivedOrder)
                                .as("两聚合事件均被投影")
                                .contains(a1.getId(), b1.getId(), a2.getId());
                        // 聚合 A 内部仍保序
                        assertThat(projection.receivedOrder)
                                .containsSubsequence(a1.getId(), a2.getId());
                    });
        }
    }

    private ConfigurableApplicationContext startApp() {
        Map<String, Object> props = new HashMap<>();
        props.put("spring.datasource.url", MYSQL.getJdbcUrl());
        props.put("spring.datasource.username", MYSQL.getUsername());
        props.put("spring.datasource.password", MYSQL.getPassword());
        props.put("spring.jpa.hibernate.ddl-auto", "create-drop");
        props.put("spring.jpa.show-sql", "false");
        props.put("spring.main.web-application-type", "none");
        props.put("orion.kafka.bootstrap-servers", KAFKA.getBootstrapServers());
        props.put("spring.kafka.bootstrap-servers", KAFKA.getBootstrapServers());
        props.put("orion.kafka.consumer-group", GROUP);
        props.put("orion.kafka.dlt-enabled", "false");
        props.put("orion.kafka.auto-offset-reset", "earliest");
        props.put("orion.outbox.enabled", "false");
        props.put("orion.jpa.domain-repository", "com.orion.starter.kafka.__no_domain__");

        return new SpringApplicationBuilder(TestApp.class).properties(props).run();
    }

    private Set<Integer> partitionsOfKey(String partitionKey) {
        List<TopicPartition> parts = new ArrayList<>();
        for (int p = 0; p < PARTITIONS; p++) {
            parts.add(new TopicPartition(TOPIC, p));
        }
        Set<Integer> partitions = new HashSet<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "c3b-order-probe-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName(),
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName()))) {
            consumer.assign(parts);
            consumer.seekToBeginning(parts);
            int matched = 0;
            long deadline = System.currentTimeMillis() + 10_000L;
            while (System.currentTimeMillis() < deadline && matched < 3) {
                for (var r : consumer.poll(Duration.ofMillis(500))) {
                    if (partitionKey.equals(r.key())) {
                        partitions.add(r.partition());
                        matched++;
                    }
                }
            }
        }
        return partitions;
    }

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
            return topic -> TOPIC.equals(topic) ? OrderEvent.class : null;
        }

        @Bean
        OrderingProjection orderingProjection() {
            return new OrderingProjection();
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

    @Subscribe(TOPIC)
    static class OrderEvent extends IntegrationEvent {
        private final String arId;
        private final int seq;

        OrderEvent(String arId, int seq) {
            super();
            this.arId = arId;
            this.seq = seq;
        }

        @Override
        public String getArId() {
            return arId;
        }

        public int getSeq() {
            return seq;
        }
    }

    static class OrderingProjection implements Projection<OrderEvent> {
        final List<String> receivedOrder = Collections.synchronizedList(new ArrayList<>());

        @Override
        public void on(OrderEvent event) {
            receivedOrder.add(event.getId());
        }

        @Override
        public String projectionName() {
            return "OrderingProjection";
        }
    }

    static class OrderEventData implements IntegrationEventData<OrderEvent> {
        private final OrderEvent payload;
        private final String eventId = "env-" + UUID.randomUUID();

        OrderEventData(OrderEvent payload) {
            this.payload = payload;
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
        public OrderEvent getPayload() {
            return payload;
        }

        @Override
        public Class<OrderEvent> getType() {
            return OrderEvent.class;
        }
    }
}
