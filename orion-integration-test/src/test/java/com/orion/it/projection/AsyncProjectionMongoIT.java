package com.orion.it.projection;

import com.orion.core.event.integration.IntegrationEvent;
import com.orion.core.event.integration.ReceivedEventRepository;
import com.orion.event.core.integration.BrokerPosition;
import com.orion.event.core.integration.PositionedIntegrationEventData;
import com.orion.event.core.integration.SimpleBrokerPosition;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.projection.Projection;
import com.orion.projection.ProjectionCheckpointStore;
import com.orion.projection.ProjectionIntegrationEventDataHandler;
import com.orion.projection.jpa.JpaProjectionCheckpointStore;
import com.orion.query.mongo.MongoQueryBuilder;
import com.orion.query.mongo.MongoQueryExecutor;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
import jakarta.persistence.EntityManager;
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
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mongodb.MongoDBContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C3b 验收②：异步投影写 Mongo 异构读模型，经既有 {@link MongoQueryExecutor} 读回。
 *
 * <p>不新建 orion-projection-mongo；投影自持 {@link MongoTemplate#save}，读侧零新查询抽象
 *（ADR-0006 §2.11）。消费链复用 invoker + JPA checkpoint（C3a 缝）。</p>
 */
@SpringBootTest(
        classes = AsyncProjectionMongoIT.TestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false",
        "spring.main.web-application-type=none"
})
@DisplayName("C3b：异步投影 → Mongo 读模型 → MongoQueryExecutor")
class AsyncProjectionMongoIT {

    static final String COLLECTION = "c3b_projection_read_model";

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @Container
    static final MongoDBContainer MONGO = new MongoDBContainer(DockerImageName.parse("mongo:7.0"));

    @DynamicPropertySource
    static void mongoProps(DynamicPropertyRegistry registry) {
        // Spring Boot 3.3 + testcontainers 2.x：Mongo 用 DynamicPropertySource（@ServiceConnection 无 ConnectionDetails）
        registry.add("spring.data.mongodb.uri", MONGO::getReplicaSetUrl);
    }

    @Autowired
    IntegrationEventHandlerInvoker invoker;

    @Autowired
    ProjectionCheckpointStore checkpointStore;

    @Autowired
    MongoQueryExecutor mongoQueryExecutor;

    @Autowired
    MongoTemplate mongoTemplate;

    @BeforeEach
    void cleanMongo() {
        mongoTemplate.dropCollection(COLLECTION);
    }

    @Test
    @DisplayName("② consume 后 Mongo 读模型可经 MongoQueryExecutor 按 arId 读回")
    void consume_writesMongoReadModel_readableViaMongoQueryExecutor() {
        MongoReadModelProjection projection = new MongoReadModelProjection(mongoTemplate);
        invoker.registerEventDataHandler(
                MongoPayloadEvent.class,
                new ProjectionIntegrationEventDataHandler<>(projection, checkpointStore));

        MongoPayloadEvent payload = new MongoPayloadEvent("order-42", "PAID");
        invoker.consume(new MongoPositionedEventData(payload));

        Optional<MongoReadModelDoc> found = mongoQueryExecutor.single(
                COLLECTION,
                MongoQueryBuilder.create().eq("arId", "order-42"),
                MongoReadModelDoc.class);

        assertThat(found).as("MongoQueryExecutor 须读回投影写入的读模型").isPresent();
        assertThat(found.get().status()).isEqualTo("PAID");
        assertThat(found.get().eventId()).isEqualTo(payload.getId());
    }

    // --- TestApplication ---

    @SpringBootConfiguration
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class,
            MongoAutoConfiguration.class,
            MongoDataAutoConfiguration.class
    })
    @EntityScan(basePackages = {"com.orion.jpa.entity", "com.orion.projection.jpa"})
    @EnableJpaRepositories(basePackages = "com.orion.jpa.repository")
    static class TestApplication {

        @Bean
        IntegrationEventHandlerInvoker integrationEventHandlerInvoker(ReceivedEventRepository repo) {
            return new IntegrationEventHandlerInvoker(repo, "c3b-mongo-consumer");
        }

        @Bean
        ReceivedEventRepository receivedEventRepository(
                com.orion.jpa.repository.ReceivedEventJpaRepository jpaRepo) {
            return new com.orion.jpa.repository.JpaReceivedEventRepository(jpaRepo);
        }

        @Bean
        ProjectionCheckpointStore jpaProjectionCheckpointStore(EntityManager em) {
            return new JpaProjectionCheckpointStore(em);
        }

        @Bean
        MongoQueryExecutor mongoQueryExecutor(MongoTemplate mongoTemplate) {
            return new MongoQueryExecutor(mongoTemplate);
        }
    }

    // --- fixtures ---

    static class MongoPayloadEvent extends IntegrationEvent {
        private final String arId;
        private final String status;

        MongoPayloadEvent(String arId, String status) {
            super();
            this.arId = arId;
            this.status = status;
        }

        @Override
        public String getArId() {
            return arId;
        }

        public String getStatus() {
            return status;
        }
    }

    /** 投影写 Mongo 读模型（自持 store，ADR §2.11）。 */
    static class MongoReadModelProjection implements Projection<MongoPayloadEvent> {
        private final MongoTemplate mongoTemplate;

        MongoReadModelProjection(MongoTemplate mongoTemplate) {
            this.mongoTemplate = mongoTemplate;
        }

        @Override
        public void on(MongoPayloadEvent event) {
            mongoTemplate.save(
                    new MongoReadModelDoc(event.getArId(), event.getStatus(), event.getId()),
                    COLLECTION);
        }

        @Override
        public String projectionName() {
            return "MongoReadModelProjection";
        }
    }

    /** 简单读模型文档（非 SPI）。 */
    record MongoReadModelDoc(String arId, String status, String eventId) {
    }

    static class MongoPositionedEventData implements PositionedIntegrationEventData<MongoPayloadEvent> {
        private final MongoPayloadEvent payload;

        MongoPositionedEventData(MongoPayloadEvent payload) {
            this.payload = payload;
        }

        @Override
        public BrokerPosition getBrokerPosition() {
            return SimpleBrokerPosition.kafka("c3b-mongo-topic", 0, 1L);
        }

        @Override
        public String getEventId() {
            return payload.getId();
        }

        @Override
        public Instant getTimestamp() {
            return Instant.now();
        }

        @Override
        public String getTopic() {
            return "c3b-mongo-topic";
        }

        @Override
        public MongoPayloadEvent getPayload() {
            return payload;
        }

        @Override
        public Class<MongoPayloadEvent> getType() {
            return MongoPayloadEvent.class;
        }
    }
}
