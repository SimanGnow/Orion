package com.orion.it.outbox;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.EventProcessingMode;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.core.event.domain.TransactionCommittedEventPublisher;
import com.orion.core.outbox.OutboxEventEntity.EventState;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.event.core.domain.EventDispatcher;
import com.orion.event.core.receive.ReceiptAwareEventExecutor;
import com.orion.event.transport.EventTransport;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.outbox.core.port.OutboxChannelPublisher;
import com.orion.outbox.core.port.OutboxDeliveryReader;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.core.service.DefaultOutboxChannelPublisher;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.reader.JpaOutboxDeliveryReader;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.outbox.jpa.service.JpaOutboxEventMapper;
import com.orion.outbox.jpa.service.JpaOutboxEventService;
import com.orion.outbox.jpa.writer.JpaOutboxDeliveryWriter;
import com.orion.spring.event.DefaultTransactionCommittedEventPublisher;
import com.orion.spring.event.EventPublisherListener;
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
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 使用真实 MySQL/Spring 验证仅含键的 listener 在提交后运行并重新加载持久化快照。 */
@SpringBootTest(classes = OutboxDeliveryAfterCommitListenerIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class OutboxDeliveryAfterCommitListenerIT {

    private static final Instant RAISED_AT = Instant.parse("2026-08-02T13:00:00Z");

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

        @Bean
        WorkerIdGenerator workerIdGenerator() {
            return new WorkerIdGenerator() {
                @Override
                public String currentWorkerId() {
                    return "listener-worker";
                }

                @Override
                public String currentHostname() {
                    return "listener-host";
                }
            };
        }

        @Bean
        OutboxEventService outboxEventService(OutboxEventRepository repository) {
            return new JpaOutboxEventService(repository);
        }

        @Bean
        OutboxDeliveryReader outboxDeliveryReader(OutboxEventRepository repository) {
            return new JpaOutboxDeliveryReader(repository, new JpaOutboxEventMapper());
        }

        @Bean
        RecordingDispatchTopology recordingDispatchTopology() {
            return new RecordingDispatchTopology();
        }

        @Bean
        OutboxChannelPublisher outboxChannelPublisher(
                RecordingDispatchTopology topology) {
            return new DefaultOutboxChannelPublisher(topology, topology, topology);
        }

        @Bean
        EventPublisherListener eventPublisherListener(
                OutboxEventService outboxEventService,
                WorkerIdGenerator workerIdGenerator,
                OutboxDeliveryReader outboxDeliveryReader,
                OutboxChannelPublisher outboxChannelPublisher) {
            return new EventPublisherListener(
                    outboxEventService, workerIdGenerator, outboxDeliveryReader, outboxChannelPublisher);
        }

        @Bean
        TransactionCommittedEventPublisher transactionCommittedEventPublisher(
                ApplicationEventPublisher applicationEventPublisher) {
            return new DefaultTransactionCommittedEventPublisher(applicationEventPublisher);
        }
    }

    @Autowired
    private OutboxEventRepository repository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private TransactionCommittedEventPublisher committedEventPublisher;

    @Autowired
    private RecordingDispatchTopology dispatchTopology;

    private JpaOutboxDeliveryWriter writer;
    private TransactionTemplate transactions;

    @BeforeEach
    void setUp() {
        writer = new JpaOutboxDeliveryWriter(repository);
        transactions = new TransactionTemplate(transactionManager);
    }

    @AfterEach
    void cleanUp() {
        repository.deleteAll();
        dispatchTopology.clear();
    }

    @Test
    void commitDispatchesTheSnapshotReloadedFromThePersistedRow() {
        OutboxDelivery original = delivery("event-after-commit");
        OutboxDeliveryKey key = OutboxDeliveryKey.from(original);

        transactions.executeWithoutResult(status -> {
            writer.appendAll(List.of(original));
            repository.flush();
            OutboxEvent stored = repository.findByEventIdAndChannel(key.eventId(), key.channel());
            stored.setTopic("stored.topic.after-write");
            committedEventPublisher.publishDeliveries(this, List.of(key));
        });

        assertThat(dispatchTopology.distributedDeliveries).hasSize(1);
        OutboxDelivery dispatched = dispatchTopology.distributedDeliveries.getFirst();
        assertThat(dispatched).isNotSameAs(original);
        assertThat(dispatched.eventData().getEventId()).isEqualTo(key.eventId());
        assertThat(dispatched.channel()).isEqualTo(Channel.DISTRIBUTED);
        assertThat(dispatched.transportTarget()).isEqualTo("kafka");
        assertThat(dispatched.topic()).isEqualTo("stored.topic.after-write");
        assertThat(repository.findByEventIdAndChannel(key.eventId(), key.channel()).getState())
                .isEqualTo(EventState.SUCCEED);
    }

    @Test
    void commitRoutesPersistedLocalFirstSnapshotThroughSharedReceiptExecution() {
        OutboxDelivery original = delivery(
                "event-after-commit-local", Channel.LOCAL, "consumer-A");
        OutboxDeliveryKey key = OutboxDeliveryKey.from(original);

        transactions.executeWithoutResult(status -> {
            writer.appendAll(List.of(original));
            committedEventPublisher.publishDeliveries(this, List.of(key));
        });

        assertThat(dispatchTopology.receiptConsumerIds).containsExactly("consumer-A");
        assertThat(dispatchTopology.receiptEnvelopes).singleElement()
                .satisfies(envelope -> assertThat(envelope.getEventId())
                        .isEqualTo("event-after-commit-local"));
        assertThat(dispatchTopology.localEnvelopes).singleElement()
                .isSameAs(dispatchTopology.receiptEnvelopes.getFirst());
        assertThat(repository.findByEventIdAndChannel(key.eventId(), key.channel()).getState())
                .isEqualTo(EventState.SUCCEED);
    }

    @Test
    void rollbackRunsNoListenerAndLeavesNoSnapshotRow() {
        OutboxDelivery delivery = delivery("event-after-rollback");
        OutboxDeliveryKey key = OutboxDeliveryKey.from(delivery);

        transactions.executeWithoutResult(status -> {
            writer.appendAll(List.of(delivery));
            committedEventPublisher.publishDeliveries(this, List.of(key));
            status.setRollbackOnly();
        });

        assertThat(dispatchTopology.distributedDeliveries).isEmpty();
        assertThat(dispatchTopology.localEnvelopes).isEmpty();
        assertThat(repository.findByEventIdAndChannel(key.eventId(), key.channel())).isNull();
    }

    private static OutboxDelivery delivery(String eventId) {
        return delivery(eventId, Channel.DISTRIBUTED, null);
    }

    private static OutboxDelivery delivery(
            String eventId,
            Channel channel,
            String originConsumerId) {
        StoredEvent payload = new StoredEvent(eventId, "aggregate-" + eventId, RAISED_AT);
        return new OutboxDelivery(
                new StoredEventEnvelope(eventId, payload, RAISED_AT),
                channel,
                channel == Channel.DISTRIBUTED ? "kafka" : null,
                channel == Channel.DISTRIBUTED ? "original.topic" : null,
                payload.getArId(),
                "stored.event",
                1,
                originConsumerId);
    }

    private record StoredEvent(String id, String arId, Instant raisedAt) implements DomainEvent {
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
    }

    private record StoredEventEnvelope(String eventId, DomainEvent payload, Instant timestamp)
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

    static final class RecordingDispatchTopology
            implements EventDispatcher, EventTransport, ReceiptAwareEventExecutor {
        private final List<OutboxDelivery> distributedDeliveries = new ArrayList<>();
        private final List<DomainEventEnvelope<?>> localEnvelopes = new ArrayList<>();
        private final List<DomainEventEnvelope<? extends DomainEvent>> receiptEnvelopes =
                new ArrayList<>();
        private final List<String> receiptConsumerIds = new ArrayList<>();

        @Override
        public void dispatch(EventProcessingMode mode, DomainEventEnvelope<?> event) {
            assertThat(mode).isEqualTo(EventProcessingMode.SYNC);
            localEnvelopes.add(event);
        }

        @Override
        public String transportTarget() {
            return "kafka";
        }

        @Override
        public void send(OutboxDelivery delivery) {
            distributedDeliveries.add(delivery);
        }

        @Override
        public void execute(
                DomainEventEnvelope<? extends DomainEvent> envelope,
                String consumerId,
                Runnable dispatch) {
            receiptEnvelopes.add(envelope);
            receiptConsumerIds.add(consumerId);
            dispatch.run();
        }

        void clear() {
            distributedDeliveries.clear();
            localEnvelopes.clear();
            receiptEnvelopes.clear();
            receiptConsumerIds.clear();
        }
    }
}
