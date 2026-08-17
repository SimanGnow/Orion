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
import com.orion.query.mongo.MongoQueryBuilder;
import com.orion.query.mongo.MongoQueryExecutor;
import com.orion.spring.event.projection.AsyncProjectionRegistrar;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
import com.orion.spring.event.receive.TransactionalReceiptAwareEventExecutor;
import jakarta.persistence.EntityManager;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.data.annotation.Id;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.mongodb.MongoDBContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C3b 验收②：Mongo 异构读 — 最终一致 + 幂等 upsert（用户批准，非 C3a 三写同事务）。
 *
 * <p>生产路径：真 Kafka consumer + {@link AsyncProjectionRegistrar} + adapter BrokerPosition。</p>
 */
@SpringBootTest(classes = AsyncProjectionMongoIT.TestApp.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false",
        "spring.main.web-application-type=none"
})
@DisplayName("C3b：Mongo 生产路径（Kafka + registrar + upsert）")
class AsyncProjectionMongoIT {

    static final String COLLECTION = "c3b_projection_read_model";
    static final String TOPIC = "c3b.projection.mongo";
    static final String EVENT_TYPE = "c3b.projection.mongo-event";
    static final String GROUP = "c3b-projection-mongo";
    static final EventJsonCodec CODEC = new GsonEventJsonCodec();

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @Container
    static final MongoDBContainer MONGO = new MongoDBContainer(DockerImageName.parse("mongo:7.0"));

    @Container
    static final KafkaContainer KAFKA = KafkaContainerFixture.newContainer();

    static {
        KAFKA.start();
        try (AdminClient admin = AdminClient.create(Map.of(
                AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            admin.createTopics(List.of(new NewTopic(TOPIC, 1, (short) 1)))
                    .all().get(15, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.data.mongodb.uri", MONGO::getReplicaSetUrl);
        registry.add("orion.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("orion.kafka.consumer-group", () -> GROUP);
        registry.add("orion.kafka.dlt-enabled", () -> "false");
        registry.add("orion.kafka.auto-offset-reset", () -> "earliest");
    }

    @Autowired
    MongoQueryExecutor mongoQueryExecutor;

    @Autowired
    MongoTemplate mongoTemplate;

    @Autowired
    AsyncProjectionRegistrar registrar;

    @BeforeEach
    void cleanMongo() {
        mongoTemplate.dropCollection(COLLECTION);
    }

    @Test
    @DisplayName("② 生产路径：Kafka + registrar → Mongo 经 MongoQueryExecutor 读回")
    void kafkaConsumerRegistrar_writesMongo_readableViaExecutor() throws Exception {
        assertThat(registrar).isNotNull();
        MongoPayloadEvent payload = new MongoPayloadEvent("order-kafka-1", "PAID");
        produce(payload);

        Awaitility.await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(200))
                .untilAsserted(() -> {
                    Optional<MongoReadModelDoc> found = mongoQueryExecutor.single(
                            COLLECTION,
                            MongoQueryBuilder.create().eq("_id", "order-kafka-1"),
                            MongoReadModelDoc.class);
                    assertThat(found).isPresent();
                    assertThat(found.get().getStatus()).isEqualTo("PAID");
                    assertThat(found.get().getEventId()).isEqualTo(payload.getId());
                });
        assertThat(mongoTemplate.count(new Query(), COLLECTION)).isEqualTo(1);
    }

    @Test
    @DisplayName("② 重投同 arId：upsert 不产生重复文档")
    void redeliverySameArId_upsertsSingleDocument() throws Exception {
        MongoPayloadEvent first = new MongoPayloadEvent("order-dup-1", "PENDING");
        produce(first);
        Awaitility.await().atMost(Duration.ofSeconds(20))
                .untilAsserted(() -> assertThat(mongoTemplate.count(new Query(), COLLECTION)).isEqualTo(1));

        MongoPayloadEvent second = new MongoPayloadEvent("order-dup-1", "PAID");
        produce(second);
        Awaitility.await().atMost(Duration.ofSeconds(20))
                .untilAsserted(() -> {
                    assertThat(mongoTemplate.count(new Query(), COLLECTION)).isEqualTo(1);
                    Optional<MongoReadModelDoc> found = mongoQueryExecutor.single(
                            COLLECTION,
                            MongoQueryBuilder.create().eq("_id", "order-dup-1"),
                            MongoReadModelDoc.class);
                    assertThat(found).isPresent();
                    assertThat(found.get().getStatus()).isEqualTo("PAID");
                });
    }

    private static void produce(MongoPayloadEvent payload) throws Exception {
        Properties properties = new Properties();
        properties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        properties.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        properties.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        properties.put(ProducerConfig.ACKS_CONFIG, "all");
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(properties)) {
            String value = canonicalEnvelope(payload);
            producer.send(new ProducerRecord<>(TOPIC, payload.getArId(), value)).get(15, TimeUnit.SECONDS);
        }
    }

    private static String canonicalEnvelope(MongoPayloadEvent payload) {
        return "{\"eventId\":\"" + payload.getId() + "\","
                + "\"timestamp\":\"" + payload.getRaisedAt() + "\","
                + "\"eventType\":\"" + EVENT_TYPE + "\",\"schemaVersion\":1,"
                + "\"topic\":\"" + TOPIC + "\",\"partitionKey\":\"" + payload.getArId() + "\","
                + "\"originConsumerId\":null,\"payload\":" + CODEC.encode(payload) + "}";
    }

    @SpringBootConfiguration
    @EnableConfigurationProperties(KafkaEventBusProperties.class)
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class,
            MongoAutoConfiguration.class,
            MongoDataAutoConfiguration.class,
            KafkaConsumerAutoConfig.class
    })
    @EntityScan(basePackages = {"com.orion.jpa.entity", "com.orion.projection.jpa"})
    @EnableJpaRepositories(basePackages = "com.orion.jpa.repository")
    static class TestApp {

        @Bean
        EventJsonCodec eventJsonCodec() {
            DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry();
            registry.register(EVENT_TYPE, 1, MongoPayloadEvent.class);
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
        MongoQueryExecutor mongoQueryExecutor(MongoTemplate mongoTemplate) {
            return new MongoQueryExecutor(mongoTemplate);
        }

        @Bean
        MongoReadModelProjection mongoReadModelProjection(MongoTemplate mongoTemplate) {
            return new MongoReadModelProjection(mongoTemplate);
        }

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
    static class MongoPayloadEvent implements DomainEvent {
        private final String id;
        private final Instant raisedAt;
        private final String arId;
        private final String status;

        MongoPayloadEvent(String arId, String status) {
            this.id = UUID.randomUUID().toString();
            this.raisedAt = Instant.now();
            this.arId = arId;
            this.status = status;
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

        public String getStatus() {
            return status;
        }
    }

    /** 最终一致：Mongo upsert by arId=_id；非 JPA 事务参与者。 */
    static class MongoReadModelProjection implements Projection<MongoPayloadEvent> {
        private final MongoTemplate mongoTemplate;

        MongoReadModelProjection(MongoTemplate mongoTemplate) {
            this.mongoTemplate = mongoTemplate;
        }

        @Override
        public void on(MongoPayloadEvent event) {
            Query q = Query.query(Criteria.where("_id").is(event.getArId()));
            Update u = new Update()
                    .set("status", event.getStatus())
                    .set("eventId", event.getId())
                    .setOnInsert("_id", event.getArId());
            mongoTemplate.upsert(q, u, COLLECTION);
        }

        @Override
        public String projectionName() {
            return "MongoReadModelProjection";
        }
    }

    static class MongoReadModelDoc {
        @Id
        private String id;
        private String status;
        private String eventId;

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
        }

        public String getEventId() {
            return eventId;
        }

        public void setEventId(String eventId) {
            this.eventId = eventId;
        }
    }

}
