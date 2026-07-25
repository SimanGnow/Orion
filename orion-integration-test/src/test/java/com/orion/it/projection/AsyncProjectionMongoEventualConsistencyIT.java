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
import com.orion.projection.jpa.ProjectionCheckpointEntity;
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
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mongodb.MongoDBContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * C3b：Mongo 最终一致 — 同一 broker 事件重投收敛。
 *
 * <p>失败路径：projection 写 Mongo 后 checkpoint 抛错 → received_event 回滚，Mongo 残留。
 * 成功重投：<b>同一 payload + 同一 position</b>（非新 event id），真实
 * {@link JpaProjectionCheckpointStore} 落库 + Mongo upsert 仍 1 文档。</p>
 */
@SpringBootTest(
        classes = AsyncProjectionMongoEventualConsistencyIT.TestApp.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.main.web-application-type=none"
})
@DisplayName("C3b：Mongo 最终一致 / 同事件重投 + 真 checkpoint")
class AsyncProjectionMongoEventualConsistencyIT {

    static final String COLLECTION = "c3b_mongo_eventual";
    static final String PROJECTION_NAME = "EventualMongoProjection";
    static final String SHARD = "kafka:c3b-eventual:0";
    static final String POSITION = "42";

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @Container
    static final MongoDBContainer MONGO = new MongoDBContainer(DockerImageName.parse("mongo:7.0"));

    @DynamicPropertySource
    static void mongoProps(DynamicPropertyRegistry registry) {
        registry.add("spring.data.mongodb.uri", MONGO::getReplicaSetUrl);
    }

    @Autowired
    IntegrationEventHandlerInvoker invoker;

    @Autowired
    MongoTemplate mongoTemplate;

    @Autowired
    ReceivedEventRepository receivedEventRepository;

    @Autowired
    JpaProjectionCheckpointStore realCheckpointStore;

    @Autowired
    EntityManager entityManager;

    @Autowired
    TransactionTemplate transactionTemplate;

    @BeforeEach
    void clean() {
        mongoTemplate.dropCollection(COLLECTION);
        transactionTemplate.executeWithoutResult(status ->
                entityManager.createQuery("DELETE FROM ProjectionCheckpointEntity").executeUpdate());
    }

    @Test
    @DisplayName("同 payload+position 重投：received_event + checkpoint + Mongo 单文档收敛")
    void sameBrokerEvent_redelivery_convergesReceivedCheckpointMongo() {
        AtomicBoolean boom = new AtomicBoolean(true);
        AtomicInteger checkpointCalls = new AtomicInteger();
        ProjectionCheckpointStore store = checkpoint -> {
            checkpointCalls.incrementAndGet();
            if (boom.get()) {
                throw new RuntimeException("checkpoint boom after mongo write");
            }
            realCheckpointStore.checkpoint(checkpoint);
        };

        Projection<FailEvent> projection = new Projection<>() {
            @Override
            public void on(FailEvent event) {
                Query q = Query.query(Criteria.where("_id").is(event.getArId()));
                Update u = new Update()
                        .set("status", event.getStatus())
                        .set("eventId", event.getId())
                        .setOnInsert("_id", event.getArId());
                mongoTemplate.upsert(q, u, COLLECTION);
            }

            @Override
            public String projectionName() {
                return PROJECTION_NAME;
            }
        };
        invoker.registerEventDataHandler(
                FailEvent.class,
                new ProjectionIntegrationEventDataHandler<>(projection, store));

        // 同一 payload 实例 + 同一 position（broker 重投语义）
        FailEvent payload = new FailEvent("agg-1", "PENDING");
        Pos envelope = new Pos(payload, POSITION);

        assertThatThrownBy(() -> invoker.consume(envelope))
                .hasStackTraceContaining("checkpoint boom");

        assertThat(receivedEventRepository.exists(invoker.getConsumerId(), payload.getId()))
                .as("失败后 received_event 回滚").isFalse();
        assertThat(checkpointCount()).as("失败后 checkpoint 无行").isZero();
        assertThat(mongoTemplate.count(new Query(Criteria.where("_id").is("agg-1")), COLLECTION))
                .as("Mongo 残留（非 JPA 事务）").isEqualTo(1);
        assertThat(checkpointCalls.get()).isEqualTo(1);

        // 同一 broker 事件重投
        boom.set(false);
        invoker.consume(envelope);

        assertThat(receivedEventRepository.exists(invoker.getConsumerId(), payload.getId()))
                .as("成功后 received_event 落库").isTrue();
        assertThat(checkpointCount()).as("成功后 checkpoint 1 行").isEqualTo(1);
        assertThat(checkpointPosition())
                .as("checkpoint position = 同一 broker offset")
                .isEqualTo(POSITION);
        assertThat(mongoTemplate.count(new Query(Criteria.where("_id").is("agg-1")), COLLECTION))
                .as("upsert 仍 1 文档").isEqualTo(1);
        assertThat(mongoTemplate.findById("agg-1", Doc.class, COLLECTION).getStatus())
                .isEqualTo("PENDING");
        assertThat(checkpointCalls.get()).isEqualTo(2);
    }

    private long checkpointCount() {
        return transactionTemplate.execute(status ->
                entityManager.createQuery(
                                "SELECT COUNT(e) FROM ProjectionCheckpointEntity e WHERE e.projectionName = :n",
                                Long.class)
                        .setParameter("n", PROJECTION_NAME)
                        .getSingleResult());
    }

    private String checkpointPosition() {
        return transactionTemplate.execute(status -> {
            List<ProjectionCheckpointEntity> rows = entityManager.createQuery(
                            "SELECT e FROM ProjectionCheckpointEntity e WHERE e.projectionName = :n AND e.shard = :s",
                            ProjectionCheckpointEntity.class)
                    .setParameter("n", PROJECTION_NAME)
                    .setParameter("s", SHARD)
                    .getResultList();
            assertThat(rows).hasSize(1);
            return rows.get(0).getLastProcessedPosition();
        });
    }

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
    static class TestApp {
        @Bean
        IntegrationEventHandlerInvoker invoker(ReceivedEventRepository repo) {
            return new IntegrationEventHandlerInvoker(repo, "c3b-mongo-eventual");
        }

        @Bean
        ReceivedEventRepository receivedEventRepository(
                com.orion.jpa.repository.ReceivedEventJpaRepository jpaRepo) {
            return new com.orion.jpa.repository.JpaReceivedEventRepository(jpaRepo);
        }

        @Bean
        JpaProjectionCheckpointStore jpaProjectionCheckpointStore(EntityManager em) {
            return new JpaProjectionCheckpointStore(em);
        }
    }

    static class FailEvent extends IntegrationEvent {
        private final String arId;
        private final String status;

        FailEvent(String arId, String status) {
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

    static class Doc {
        private String status;

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
        }
    }

    static class Pos implements PositionedIntegrationEventData<FailEvent> {
        private final FailEvent payload;
        private final String position;

        Pos(FailEvent payload, String position) {
            this.payload = payload;
            this.position = position;
        }

        @Override
        public BrokerPosition getBrokerPosition() {
            // SHARD = kafka:c3b-eventual:0；position 固定，与重投一致
            return SimpleBrokerPosition.kafka("c3b-eventual", 0, Long.parseLong(position));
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
            return "c3b-eventual";
        }

        @Override
        public FailEvent getPayload() {
            return payload;
        }

        @Override
        public Class<FailEvent> getType() {
            return FailEvent.class;
        }
    }
}
