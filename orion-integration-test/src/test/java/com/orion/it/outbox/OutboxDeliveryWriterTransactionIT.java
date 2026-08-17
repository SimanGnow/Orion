package com.orion.it.outbox;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.core.outbox.OutboxEventEntity;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.DefaultDeliveryPlanner;
import com.orion.event.core.delivery.LocalFirstDeliveryCapability;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.event.core.registry.RegisteredEvent;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.kit.GsonKit;
import com.orion.outbox.jpa.reader.JpaOutboxDeliveryReader;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.outbox.jpa.service.JpaOutboxEventMapper;
import com.orion.outbox.jpa.writer.JpaOutboxDeliveryWriter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(classes = OutboxDeliveryWriterTransactionIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class OutboxDeliveryWriterTransactionIT {

    private static final Instant RAISED_AT = Instant.parse("2026-07-31T12:00:00Z");

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @SpringBootConfiguration
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class
    })
    @EntityScan(basePackages = "com.orion.outbox.jpa.entity")
    @EnableJpaRepositories(basePackages = "com.orion.outbox.jpa.repository")
    static class TestApplication {
    }

    @Autowired
    private OutboxEventRepository repository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private JpaOutboxDeliveryWriter writer;
    private JpaOutboxDeliveryReader reader;
    private TransactionTemplate transactions;

    @BeforeEach
    void setUp() {
        writer = new JpaOutboxDeliveryWriter(repository);
        reader = new JpaOutboxDeliveryReader(repository, new JpaOutboxEventMapper());
        transactions = new TransactionTemplate(transactionManager);
    }

    @AfterEach
    void cleanup() {
        repository.deleteAll();
    }

    @Test
    void callerTransactionCommitPersistsEverySnapshotColumn() {
        OutboxDelivery local = delivery("event-local", Channel.LOCAL);
        OutboxDelivery distributed = delivery("event-distributed", Channel.DISTRIBUTED);

        transactions.executeWithoutResult(status -> writer.appendAll(List.of(local, distributed)));

        assertThat(repository.findAll()).hasSize(2);
        OutboxEvent row = repository.findByEventIdAndChannel("event-distributed", Channel.DISTRIBUTED);
        assertThat(row.getEventId()).isEqualTo("event-distributed");
        assertThat(row.getEventClass()).isEqualTo(TestEvent.class.getName());
        assertThat(GsonKit.fromJson(row.getEventData(), Object.class))
                .isEqualTo(GsonKit.fromJson(
                        GsonKit.toJson(distributed.eventData().getPayload()), Object.class));
        assertThat(row.getRaisedAt()).isEqualTo(RAISED_AT);
        assertThat(row.getEventKind()).isEqualTo(OutboxEventEntity.EventType.DOMAIN);
        assertThat(row.getEventTypeName()).isEqualTo("orders.published");
        assertThat(row.getSchemaVersion()).isEqualTo(2);
        assertThat(row.getStreamId()).isEqualTo("aggregate-1");
        assertThat(row.getSequenceNo()).isZero();
        assertThat(row.getChannel()).isEqualTo(Channel.DISTRIBUTED);
        assertThat(row.getTransportTarget()).isEqualTo("kafka");
        assertThat(row.getTopic()).isEqualTo("orders.published");
        assertThat(row.getOriginConsumerId()).isNull();
        assertThat(row.getState()).isEqualTo(OutboxEventEntity.EventState.INIT);
        assertThat(row.getRetryCount()).isZero();
        assertThat(row.getMaxRetries()).isEqualTo(3);
        assertThat(row.getNextRetryAt()).isNull();
        assertThat(row.getErrorMessage()).isNull();
        assertThat(row.getWorkerId()).isNull();
        assertThat(row.getClaimAt()).isNull();
        assertThat(row.getProcessedAt()).isNull();
    }

    @Test
    void callerRollbackRemovesTheWholeBatch() {
        transactions.executeWithoutResult(status -> {
            writer.appendAll(List.of(
                    delivery("event-rollback-1", Channel.LOCAL),
                    delivery("event-rollback-2", Channel.DISTRIBUTED)));
            status.setRollbackOnly();
        });

        assertThat(repository.count()).isZero();
    }

    @Test
    void repositoryConstraintFailureRollsBackTheWholeCallerTransaction() {
        String overlongEventId = "x".repeat(256);

        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> {
            writer.appendAll(List.of(
                    delivery("event-valid", Channel.LOCAL),
                    delivery(overlongEventId, Channel.DISTRIBUTED)));
            repository.flush();
        })).isInstanceOf(RuntimeException.class);

        assertThat(repository.count()).isZero();
    }

    @Test
    void outsideTransactionFailsWithoutCreatingAnIndependentTransaction() {
        assertThatIllegalStateException()
                .isThrownBy(() -> writer.appendAll(List.of(delivery("event-outside", Channel.LOCAL))))
                .withMessageContaining("transaction");

        assertThat(repository.count()).isZero();
    }

    @Test
    void localFirstPlanPersistsOneRowPerActualChannel() {
        LocalFirstTestEvent event = new LocalFirstTestEvent(
                "event-local-first", "aggregate-1", RAISED_AT);
        List<OutboxDelivery> plan = new DefaultDeliveryPlanner(
                "kafka", LocalFirstDeliveryCapability.enabled("orders-consumer"))
                .plan(new TestEventEnvelope(event.getId(), event, event.getRaisedAt()));

        transactions.executeWithoutResult(status -> writer.appendAll(plan));

        assertThat(repository.findAll()).hasSize(2);
        assertThat(repository.findByEventIdAndChannel(event.getId(), Channel.LOCAL)
                .getOriginConsumerId()).isEqualTo("orders-consumer");
        assertThat(repository.findByEventIdAndChannel(event.getId(), Channel.DISTRIBUTED)
                .getOriginConsumerId()).isEqualTo("orders-consumer");
    }

    @Test
    void callerRollbackRemovesBothLocalFirstRowsForTheSameEvent() {
        LocalFirstTestEvent event = new LocalFirstTestEvent(
                "event-local-first-rollback", "aggregate-1", RAISED_AT);
        List<OutboxDelivery> plan = new DefaultDeliveryPlanner(
                "kafka", LocalFirstDeliveryCapability.enabled("orders-consumer"))
                .plan(new TestEventEnvelope(event.getId(), event, event.getRaisedAt()));

        transactions.executeWithoutResult(status -> {
            writer.appendAll(plan);
            status.setRollbackOnly();
        });

        assertThat(repository.findByEventIdAndChannel(event.getId(), Channel.LOCAL)).isNull();
        assertThat(repository.findByEventIdAndChannel(event.getId(), Channel.DISTRIBUTED)).isNull();
    }

    @Test
    void readerReloadsThePersistedRouteAfterTheCurrentBrokerFixtureChanges() {
        DistributedTestEvent event = new DistributedTestEvent(
                "event-reader-snapshot", "aggregate-reader", RAISED_AT);
        TestEventEnvelope eventData = new TestEventEnvelope(event.getId(), event, event.getRaisedAt());
        OutboxDelivery persisted = new DefaultDeliveryPlanner("kafka").plan(eventData).getFirst();

        transactions.executeWithoutResult(status -> writer.appendAll(List.of(persisted)));

        OutboxDelivery currentRuntimePlan = new DefaultDeliveryPlanner("redis").plan(eventData).getFirst();
        OutboxDelivery restored = reader.require(OutboxDeliveryKey.from(persisted));

        assertThat(currentRuntimePlan.transportTarget()).isEqualTo("redis");
        assertThat(restored.eventData().getEventId()).isEqualTo(persisted.eventData().getEventId());
        assertThat(restored.eventData().getTimestamp()).isEqualTo(persisted.eventData().getTimestamp());
        assertThat(restored.channel()).isEqualTo(persisted.channel());
        assertThat(restored.transportTarget()).isEqualTo("kafka");
        assertThat(restored.transportTarget()).isNotEqualTo(currentRuntimePlan.transportTarget());
        assertThat(restored.topic()).isEqualTo(persisted.topic());
        assertThat(restored.partitionKey()).isEqualTo(persisted.partitionKey());
        assertThat(restored.eventType()).isEqualTo(persisted.eventType());
        assertThat(restored.schemaVersion()).isEqualTo(persisted.schemaVersion());
        assertThat(restored.originConsumerId()).isEqualTo(persisted.originConsumerId());
    }

    private static OutboxDelivery delivery(String eventId, Channel channel) {
        TestEvent event = new TestEvent(eventId, "aggregate-1", RAISED_AT);
        return new OutboxDelivery(
                new TestEventEnvelope(eventId, event, RAISED_AT),
                channel,
                channel == Channel.DISTRIBUTED ? "kafka" : null,
                channel == Channel.DISTRIBUTED ? "orders.published" : null,
                event.getArId(),
                "orders.published",
                2,
                null);
    }

    private record TestEvent(String id, String arId, Instant raisedAt) implements DomainEvent {
        @Override
        public String getId() {
            return id;
        }

        @Override
        public String getArId() {
            return arId;
        }

        @Override
        public Instant getRaisedAt() {
            return raisedAt;
        }

        @Override
        public Long getVersion() {
            return 1L;
        }
    }

    @Published(delivery = Delivery.LOCAL_FIRST, topic = "orders.published")
    @RegisteredEvent(type = "orders.published", version = 2)
    private record LocalFirstTestEvent(String id, String arId, Instant raisedAt) implements DomainEvent {
        @Override
        public String getId() {
            return id;
        }

        @Override
        public String getArId() {
            return arId;
        }

        @Override
        public Instant getRaisedAt() {
            return raisedAt;
        }

        @Override
        public Long getVersion() {
            return 1L;
        }
    }

    @Published(delivery = Delivery.DISTRIBUTED, topic = "snapshot.orders.topic")
    @RegisteredEvent(type = "snapshot.orders.created", version = 5)
    private record DistributedTestEvent(String id, String arId, Instant raisedAt) implements DomainEvent {
        @Override
        public String getId() {
            return id;
        }

        @Override
        public String getArId() {
            return arId;
        }

        @Override
        public Instant getRaisedAt() {
            return raisedAt;
        }

        @Override
        public Long getVersion() {
            return 1L;
        }
    }

    private record TestEventEnvelope(String eventId, DomainEvent payload, Instant timestamp)
            implements DomainEventEnvelope<DomainEvent> {
        @Override
        public String getEventId() {
            return eventId;
        }

        @Override
        public DomainEvent getPayload() {
            return payload;
        }

        @Override
        public Instant getTimestamp() {
            return timestamp;
        }

        @Override
        public String getArId() {
            return payload.getArId();
        }
    }
}
