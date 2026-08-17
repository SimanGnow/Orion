package com.orion.it.projection;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.receive.EventTopicProvider;
import com.orion.event.core.receive.ReceiptAwareEventExecutor;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.event.core.registry.DefaultEventTypeRegistry;
import com.orion.event.core.registry.RegisteredEvent;
import com.orion.eventbus.kafka.codec.GsonEventJsonCodec;
import com.orion.eventbus.kafka.config.KafkaConsumerAutoConfig;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import com.orion.it.fixture.KafkaContainerFixture;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.projection.Projection;
import com.orion.projection.ProjectionCheckpointStore;
import com.orion.projection.jpa.JpaProjectionCheckpointStore;
import com.orion.spring.event.projection.AsyncProjectionRegistrar;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
import com.orion.spring.event.receive.TransactionalReceiptAwareEventExecutor;
import jakarta.persistence.EntityManager;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C3b 验收①：聚合内有序（ADR-0006 §2.10）。
 *
 * <p>落点 {@code orion-integration-test}（工作流：容器 IT 仅此模块）。
 * 不加载 {@code OrionEventBusKafkaAutoConfig}（双 broker 守卫会因 redis 类在 classpath 炸），
 * 用 {@link KafkaConsumerAutoConfig} + 独立 producer（key=arId）复现生产 partitionKey 保序。</p>
 *
 * <p>生产路径：真 Kafka consumer → invoker → {@link AsyncProjectionRegistrar} 注册的 Projection。</p>
 */
@SpringBootTest(classes = AsyncProjectionOrderingIT.TestApp.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false",
        "spring.main.web-application-type=none"
})
@DisplayName("C3b：异步投影聚合内有序（partitionKey）")
class AsyncProjectionOrderingIT {

    static final int PARTITIONS = 3;
    static final String TOPIC = "c3b.projection.order";
    static final String EVENT_TYPE = "c3b.projection.order-event";
    static final String GROUP = "c3b-projection-order";
    static final EventJsonCodec CODEC = new GsonEventJsonCodec();

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @Container
    static final KafkaContainer KAFKA = KafkaContainerFixture.newContainer();

    static {
        KAFKA.start();
        try (AdminClient admin = AdminClient.create(Map.of(
                AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            admin.createTopics(List.of(new NewTopic(TOPIC, PARTITIONS, (short) 1)))
                    .all().get(15, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @DynamicPropertySource
    static void kafkaProps(DynamicPropertyRegistry registry) {
        registry.add("orion.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("orion.kafka.consumer-group", () -> GROUP);
        registry.add("orion.kafka.dlt-enabled", () -> "false");
        registry.add("orion.kafka.auto-offset-reset", () -> "earliest");
    }

    @Autowired
    OrderingProjection projection;

    @Autowired
    AsyncProjectionRegistrar registrar;

    @Test
    @DisplayName("① 同 arId 三事件：Projection.on 精确发布序；同 key 三 record 单 partition")
    void sameArId_projectionOnPreservesPublishOrder() throws Exception {
        assertThat(registrar).isNotNull();
        projection.receivedOrder.clear();

        String arId = "ar-" + UUID.randomUUID();
        OrderEvent e1 = new OrderEvent(arId, 1);
        OrderEvent e2 = new OrderEvent(arId, 2);
        OrderEvent e3 = new OrderEvent(arId, 3);
        String id1 = e1.getId(), id2 = e2.getId(), id3 = e3.getId();

        produceWithKey(arId, e1);
        produceWithKey(arId, e2);
        produceWithKey(arId, e3);

        Awaitility.await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(200))
                .untilAsserted(() -> assertThat(projection.receivedOrder)
                        .as("精确序：同 arId 三事件必须恰好 [e1,e2,e3]（非仅 subsequence）")
                        .isEqualTo(List.of(id1, id2, id3)));

        PartitionProbe probe = partitionsOfKey(arId, 3);
        assertThat(probe.matchedCount()).as("探针须匹配到 3 条同 key record").isEqualTo(3);
        assertThat(probe.partitions())
                .as("同 arId 的 3 条 record 落同一分区（%d 分区主题）", PARTITIONS)
                .hasSize(1);
    }

    @Test
    @DisplayName("① 跨 arId：两聚合均可投影；聚合 A 内精确保序")
    void differentArIds_bothProjectedWithoutGlobalOrderRequirement() throws Exception {
        projection.receivedOrder.clear();

        OrderEvent a1 = new OrderEvent("ar-A-" + UUID.randomUUID(), 1);
        OrderEvent b1 = new OrderEvent("ar-B-" + UUID.randomUUID(), 1);
        OrderEvent a2 = new OrderEvent(a1.getArId(), 2);

        produceWithKey(a1.getArId(), a1);
        produceWithKey(b1.getArId(), b1);
        produceWithKey(a2.getArId(), a2);

        Awaitility.await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(200))
                .untilAsserted(() -> {
                    assertThat(projection.receivedOrder)
                            .contains(a1.getId(), b1.getId(), a2.getId());
                    int iA1 = projection.receivedOrder.indexOf(a1.getId());
                    int iA2 = projection.receivedOrder.indexOf(a2.getId());
                    assertThat(iA1).as("聚合 A 事件须都出现").isGreaterThanOrEqualTo(0);
                    assertThat(iA2).isGreaterThanOrEqualTo(0);
                    assertThat(iA1).as("聚合 A 内 a1 先于 a2").isLessThan(iA2);
                });
    }

    /** key=arId → 默认分区器同 key 同 partition（生产 partitionKey 口径）。 */
    private static void produceWithKey(String key, OrderEvent payload) throws Exception {
        Properties properties = new Properties();
        properties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        properties.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        properties.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        properties.put(ProducerConfig.ACKS_CONFIG, "all");
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(properties)) {
            String value = canonicalEnvelope(payload, key);
            producer.send(new ProducerRecord<>(TOPIC, key, value)).get(15, TimeUnit.SECONDS);
        }
    }

    private static String canonicalEnvelope(OrderEvent payload, String partitionKey) {
        return "{\"eventId\":\"" + payload.getId() + "\","
                + "\"timestamp\":\"" + payload.getRaisedAt() + "\","
                + "\"eventType\":\"" + EVENT_TYPE + "\",\"schemaVersion\":1,"
                + "\"topic\":\"" + TOPIC + "\",\"partitionKey\":\"" + partitionKey + "\","
                + "\"originConsumerId\":null,\"payload\":" + CODEC.encode(payload) + "}";
    }

    private static PartitionProbe partitionsOfKey(String partitionKey, int expectedMatches) {
        List<TopicPartition> parts = new ArrayList<>();
        for (int p = 0; p < PARTITIONS; p++) {
            parts.add(new TopicPartition(TOPIC, p));
        }
        Set<Integer> partitions = new HashSet<>();
        int matched = 0;
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "c3b-order-probe-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName(),
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName()))) {
            consumer.assign(parts);
            consumer.seekToBeginning(parts);
            long deadline = System.currentTimeMillis() + 10_000L;
            while (System.currentTimeMillis() < deadline && matched < expectedMatches) {
                for (var r : consumer.poll(Duration.ofMillis(500))) {
                    if (partitionKey.equals(r.key())) {
                        partitions.add(r.partition());
                        matched++;
                    }
                }
            }
        }
        return new PartitionProbe(matched, partitions);
    }

    record PartitionProbe(int matchedCount, Set<Integer> partitions) {
    }

    @SpringBootConfiguration
    @EnableConfigurationProperties(KafkaEventBusProperties.class)
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class,
            // 不导入 OrionEventBusKafkaAutoConfig（双 broker 守卫）；消费翼单独激活
            KafkaConsumerAutoConfig.class
    })
    @EntityScan(basePackages = {"com.orion.jpa.entity", "com.orion.projection.jpa"})
    @EnableJpaRepositories(basePackages = "com.orion.jpa.repository")
    static class TestApp {

        @Bean
        EventJsonCodec eventJsonCodec() {
            DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry();
            registry.register(EVENT_TYPE, 1, OrderEvent.class);
            return new GsonEventJsonCodec(null, registry);
        }

        @Bean
        EventTopicProvider topicProvider() {
            return () -> Set.of(TOPIC);
        }

        @Bean
        ReceivedEventHandlerInvoker receivedEventHandlerInvoker(
                ReceiptAwareEventExecutor receiptExecutor) {
            return new ReceivedEventHandlerInvoker(
                    receiptExecutor, new EventHandlerRegistry(), GROUP);
        }

        @Bean
        ReceivedEventRepository receivedEventRepository(
                com.orion.jpa.repository.ReceivedEventJpaRepository jpaRepo) {
            return new com.orion.jpa.repository.JpaReceivedEventRepository(jpaRepo);
        }

        @Bean
        ReceiptAwareEventExecutor receiptAwareEventExecutor(ReceivedEventRepository repository) {
            return new TransactionalReceiptAwareEventExecutor(repository);
        }

        @Bean
        ProjectionCheckpointStore jpaProjectionCheckpointStore(EntityManager em) {
            return new JpaProjectionCheckpointStore(em);
        }

        @Bean
        OrderingProjection orderingProjection() {
            return new OrderingProjection();
        }

        /** 生产 registrar 路径：扫描 Projection bean → 注册中立 envelope handler。 */
        @Bean
        AsyncProjectionRegistrar asyncProjectionRegistrar(
                ReceivedEventHandlerInvoker invoker,
                ProjectionCheckpointStore store,
                ApplicationContext ctx) {
            return new AsyncProjectionRegistrar(invoker, store, ctx);
        }
    }

    @Published(delivery = Delivery.DISTRIBUTED, topic = TOPIC)
    @RegisteredEvent(type = EVENT_TYPE, version = 1)
    static class OrderEvent implements DomainEvent {
        private final String id;
        private final Instant raisedAt;
        private final String arId;
        private final int seq;

        OrderEvent(String arId, int seq) {
            this.id = UUID.randomUUID().toString();
            this.raisedAt = Instant.now();
            this.arId = arId;
            this.seq = seq;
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

}
