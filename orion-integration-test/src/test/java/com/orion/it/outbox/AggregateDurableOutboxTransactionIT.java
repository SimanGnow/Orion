package com.orion.it.outbox;

import com.orion.api.annotation.Published;
import com.orion.api.domain.EntityId;
import com.orion.api.event.Delivery;
import com.orion.core.domain.AggregateRoot;
import com.orion.core.event.DomainEvent;
import com.orion.core.event.data.GenericDomainEventData;
import com.orion.core.event.data.GenericIntegrationEventData;
import com.orion.core.event.domain.TransactionCommittedEventPublisher;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.DefaultDeliveryPlanner;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.event.core.registry.RegisteredEvent;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.event.process.DomainEventBatchProcessor;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.outbox.jpa.writer.JpaOutboxDeliveryWriter;
import com.orion.spring.event.DefaultDomainEventCollector;
import com.orion.spring.event.DefaultDurableEventPublisher;
import com.orion.spring.event.projection.InTransactionProjectionDispatcher;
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

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** True-MySQL proof that aggregate collection shares the caller transaction with durable Outbox planning. */
@SpringBootTest(classes = AggregateDurableOutboxTransactionIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class AggregateDurableOutboxTransactionIT {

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

    private RecordingCommittedPublisher committedPublisher;
    private DefaultDomainEventCollector collector;
    private TransactionTemplate transactions;

    @BeforeEach
    void setUp() {
        committedPublisher = new RecordingCommittedPublisher();
        var durablePublisher = new DefaultDurableEventPublisher(
                new DefaultDeliveryPlanner("kafka"),
                new JpaOutboxDeliveryWriter(repository),
                committedPublisher,
                true);
        collector = new DefaultDomainEventCollector(
                new DomainEventBatchProcessor(durablePublisher),
                new InTransactionProjectionDispatcher());
        transactions = new TransactionTemplate(transactionManager);
    }

    @AfterEach
    void cleanUp() {
        repository.deleteAll();
    }

    @Test
    void callerCommitCreatesLocalAndDistributedSnapshotsThenEmitsOnlyTheirKeys() {
        TestAggregate aggregate = new TestAggregate("aggregate-commit");
        LocalAggregateEvent local = aggregate.raiseLocal();
        DistributedAggregateEvent distributed = aggregate.raiseDistributed();

        transactions.executeWithoutResult(status -> collector.collectFrom(aggregate));

        OutboxEvent localRow = repository.findByEventIdAndChannel(local.getId(), Channel.LOCAL);
        OutboxEvent distributedRow = repository.findByEventIdAndChannel(distributed.getId(), Channel.DISTRIBUTED);
        assertThat(localRow).isNotNull();
        assertThat(localRow.getTransportTarget()).isNull();
        assertThat(localRow.getTopic()).isNull();
        assertThat(localRow.getState()).isEqualTo(OutboxEvent.EventState.INIT);
        assertThat(distributedRow).isNotNull();
        assertThat(distributedRow.getTransportTarget()).isEqualTo("kafka");
        assertThat(distributedRow.getTopic()).isEqualTo("aggregate.distributed");
        assertThat(distributedRow.getState()).isEqualTo(OutboxEvent.EventState.INIT);
        assertThat(committedPublisher.signalCount).isEqualTo(1);
        assertThat(committedPublisher.keys).containsExactly(
                new OutboxDeliveryKey(local.getId(), Channel.LOCAL),
                new OutboxDeliveryKey(distributed.getId(), Channel.DISTRIBUTED));
    }

    @Test
    void callerRollbackCreatesNeitherSnapshotsNorCommittedKeys() {
        TestAggregate aggregate = new TestAggregate("aggregate-rollback");
        aggregate.raiseLocal();
        aggregate.raiseDistributed();

        transactions.executeWithoutResult(status -> {
            collector.collectFrom(aggregate);
            status.setRollbackOnly();
        });

        assertThat(repository.count()).isZero();
        assertThat(committedPublisher.signalCount).isZero();
        assertThat(committedPublisher.keys).isEmpty();
    }

    private static final class TestAggregate extends AggregateRoot<TestId> {
        private TestAggregate(String id) {
            super(new TestId(id));
        }

        private LocalAggregateEvent raiseLocal() {
            LocalAggregateEvent event = new LocalAggregateEvent();
            raiseEvent(event);
            return event;
        }

        private DistributedAggregateEvent raiseDistributed() {
            DistributedAggregateEvent event = new DistributedAggregateEvent();
            raiseEvent(event);
            return event;
        }
    }

    private static final class LocalAggregateEvent extends DomainEvent {
    }

    @Published(delivery = Delivery.DISTRIBUTED, topic = "aggregate.distributed")
    @RegisteredEvent(type = "aggregate.distributed", version = 1)
    private static final class DistributedAggregateEvent extends DomainEvent {
    }

    private record TestId(String value) implements EntityId {
        @Override
        public String getValue() {
            return value;
        }
    }

    private static final class RecordingCommittedPublisher implements TransactionCommittedEventPublisher {
        private int signalCount;
        private List<OutboxDeliveryKey> keys = List.of();

        @Override
        public void publishDomainEvents(Object source, List<GenericDomainEventData<?>> events) {
        }

        @Override
        public void publishIntegrationEvents(Object source, List<GenericIntegrationEventData<?>> events) {
        }

        @Override
        public void publishDeliveries(Object source, List<OutboxDeliveryKey> keys) {
            signalCount++;
            this.keys = List.copyOf(keys);
        }
    }
}
