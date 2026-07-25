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
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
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
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mongodb.MongoDBContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * C3b：Mongo 最终一致失败语义切片。
 *
 * <p>证明：projection 写 Mongo 后 checkpoint 抛错 → JPA（received_event）回滚，Mongo 残留；
 * 重投 upsert 同 arId 仍 1 文档。非生产装配路径（单 invoker 注册），与
 * {@link AsyncProjectionMongoIT} 生产 Kafka 路径互补。</p>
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
@DisplayName("C3b：Mongo 最终一致 / checkpoint 失败残留 + 重投 upsert")
class AsyncProjectionMongoEventualConsistencyIT {

    static final String COLLECTION = "c3b_mongo_eventual";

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

    @BeforeEach
    void clean() {
        mongoTemplate.dropCollection(COLLECTION);
    }

    @Test
    @DisplayName("checkpoint 失败：JPA 回滚 + Mongo 残留；重投 upsert 单文档")
    void checkpointFail_jpaRollsBack_mongoRemains_retryUpserts() {
        AtomicBoolean boom = new AtomicBoolean(true);
        ProjectionCheckpointStore store = checkpoint -> {
            if (boom.get()) {
                throw new RuntimeException("checkpoint boom after mongo write");
            }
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
                return "EventualMongoProjection";
            }
        };
        invoker.registerEventDataHandler(
                FailEvent.class,
                new ProjectionIntegrationEventDataHandler<>(projection, store));

        FailEvent payload = new FailEvent("agg-1", "PENDING");
        assertThatThrownBy(() -> invoker.consume(new Pos(payload)))
                .hasStackTraceContaining("checkpoint boom");

        assertThat(receivedEventRepository.exists(invoker.getConsumerId(), payload.getId()))
                .as("received_event 随 JPA 回滚")
                .isFalse();
        assertThat(mongoTemplate.count(new Query(Criteria.where("_id").is("agg-1")), COLLECTION))
                .as("Mongo 非 JPA 事务：checkpoint 失败后仍可读残留")
                .isEqualTo(1);

        boom.set(false);
        FailEvent retry = new FailEvent("agg-1", "PAID");
        invoker.consume(new Pos(retry));

        assertThat(mongoTemplate.count(new Query(Criteria.where("_id").is("agg-1")), COLLECTION))
                .as("upsert 不重复文档")
                .isEqualTo(1);
        assertThat(mongoTemplate.findById("agg-1", Doc.class, COLLECTION).getStatus())
                .isEqualTo("PAID");
    }

    @SpringBootConfiguration
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class,
            MongoAutoConfiguration.class,
            MongoDataAutoConfiguration.class
    })
    @EntityScan(basePackages = "com.orion.jpa.entity")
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

        Pos(FailEvent payload) {
            this.payload = payload;
        }

        @Override
        public BrokerPosition getBrokerPosition() {
            return SimpleBrokerPosition.kafka("t", 0, 1L);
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
            return "t";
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
