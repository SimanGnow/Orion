package com.orion.it.projection;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.event.core.registry.RegisteredEvent;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.projection.Projection;
import com.orion.projection.ProjectionCheckpointStore;
import com.orion.projection.ProjectionReceivedEventHandler;
import com.orion.projection.jpa.JpaProjectionCheckpointStore;
import com.orion.projection.jpa.ProjectionCheckpointEntity;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C3a/U4 验收 ①：异步投影经中立 invoker 消费纯 DomainEvent 写读模型 + checkpoint；
 * 同一 (consumer_id, event_id) 重复投递仅生效一次（复用 invoker 幂等，非自造第四层）。
 *
 * <p>真 MySQL + 真实 {@link JpaProjectionCheckpointStore} + 真实 {@link ReceivedEventRepository}。</p>
 */
@SpringBootTest(classes = AsyncProjectionConsumeIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class AsyncProjectionConsumeIT {

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @Autowired
    ReceivedEventHandlerInvoker invoker;

    @Autowired
    ReceivedEventRepository receivedEventRepository;

    @Autowired
    CheckCountRepository checkCountRepository;

    @Autowired
    CheckpointEntityRepository checkpointRepository;

    @Autowired
    ProjectionCheckpointStore checkpointStore;

    private final AtomicInteger projectionCalls = new AtomicInteger();

    @BeforeEach
    void clean() {
        checkCountRepository.deleteAll();
        checkpointRepository.deleteAll();
        projectionCalls.set(0);
    }

    @Test
    @DisplayName("① consume 成功：投影 + checkpoint + received_event 均落库；位点按 (name, shard)")
    void consume_writesProjectionCheckpointAndReceivedEvent() {
        registerHandler();

        TestDomainEvent payload = new TestDomainEvent();
        invoker.consume(envelope(payload, "order-events", 0, 42L));

        assertThat(projectionCalls.get()).as("Projection.on 调用一次").isEqualTo(1);
        assertThat(checkCountRepository.count()).as("读模型落库").isEqualTo(1);
        assertThat(receivedEventRepository.exists(invoker.getConsumerId(), payload.getId()))
                .as("received_event 幂等行落库").isTrue();

        ProjectionCheckpointEntity row =
                checkpointRepository.findByProjectionNameAndShard("AsyncConsumeProjection", "kafka:order-events:0");
        assertThat(row).as("checkpoint 按 (projection_name, shard) 落库").isNotNull();
        assertThat(row.getLastProcessedPosition()).isEqualTo("42");
    }

    @Test
    @DisplayName("① 重复投递：同一 (consumer_id,event_id) 投影仅生效一次（复用 invoker 幂等）")
    void duplicateConsume_projectionOnlyOnce() {
        registerHandler();

        TestDomainEvent payload = new TestDomainEvent();
        ReceivedEventEnvelope<TestDomainEvent> first = envelope(payload, "order-events", 0, 10L);
        ReceivedEventEnvelope<TestDomainEvent> redelivery = envelope(payload, "order-events", 0, 10L);

        invoker.consume(first);
        invoker.consume(redelivery);

        assertThat(projectionCalls.get()).as("重复投递不二次投影").isEqualTo(1);
        assertThat(checkCountRepository.count()).isEqualTo(1);
        assertThat(checkpointRepository.count()).as("checkpoint 仅一条").isEqualTo(1);
    }

    private void registerHandler() {
        Projection<TestDomainEvent> projection = new Projection<>() {
            @Override
            public void on(TestDomainEvent event) {
                projectionCalls.incrementAndGet();
                checkCountRepository.save(new CheckCountEntity(event.getId(), 1));
            }
            @Override
            public String projectionName() { return "AsyncConsumeProjection"; }
        };
        invoker.registerHandler(
                TestDomainEvent.class,
                new ProjectionReceivedEventHandler<>(projection, checkpointStore));
    }

    // --- TestApplication ---

    @SpringBootConfiguration
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class
    })
    @EntityScan(basePackages = {"com.orion.it.projection", "com.orion.jpa.entity", "com.orion.projection.jpa"})
    @EnableJpaRepositories(basePackages = {"com.orion.it.projection", "com.orion.jpa.repository", "com.orion.projection.jpa"})
    static class TestApplication {
        @Bean
        ReceivedEventHandlerInvoker receivedEventHandlerInvoker(ReceivedEventRepository repo) {
            return new ReceivedEventHandlerInvoker(
                    repo, new EventHandlerRegistry(), "async-consume-consumer");
        }
        @Bean
        ReceivedEventRepository receivedEventRepository(com.orion.jpa.repository.ReceivedEventJpaRepository jpaRepo) {
            return new com.orion.jpa.repository.JpaReceivedEventRepository(jpaRepo);
        }
        @Bean
        ProjectionCheckpointStore jpaProjectionCheckpointStore(EntityManager em) {
            return new JpaProjectionCheckpointStore(em);
        }
    }

    // --- fixtures ---

    @Published(delivery = Delivery.DISTRIBUTED, topic = "order-events")
    @RegisteredEvent(type = "order-events", version = 1)
    static class TestDomainEvent implements DomainEvent {
        private final String id = java.util.UUID.randomUUID().toString();
        @Override public String getId() { return id; }
        @Override public Instant getRaisedAt() { return Instant.EPOCH; }
    }

    private static ReceivedEventEnvelope<TestDomainEvent> envelope(
            TestDomainEvent payload, String topic, int partition, long offset) {
        return ReceivedEventEnvelope.canonical(
                payload.getId(), Instant.now(), TestDomainEvent.class.getName(), 1,
                topic, payload.getId(), null, payload,
                BrokerPosition.kafka(topic, partition, offset));
    }
}
