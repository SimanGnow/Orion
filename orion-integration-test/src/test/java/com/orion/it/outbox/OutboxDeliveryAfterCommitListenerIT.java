package com.orion.it.outbox;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.core.event.domain.TransactionCommittedEventPublisher;
import com.orion.core.outbox.OutboxEventEntity.EventState;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.outbox.core.port.OutboxChannelPublisher;
import com.orion.outbox.core.port.OutboxDeliveryReader;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.service.OutboxEventService;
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
        RecordingChannelPublisher recordingChannelPublisher() {
            return new RecordingChannelPublisher();
        }

        @Bean
        EventPublisherListener eventPublisherListener(
                OutboxEventService outboxEventService,
                WorkerIdGenerator workerIdGenerator,
                OutboxDeliveryReader outboxDeliveryReader,
                RecordingChannelPublisher recordingChannelPublisher) {
            return new EventPublisherListener(
                    outboxEventService, workerIdGenerator, outboxDeliveryReader, recordingChannelPublisher);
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
    private RecordingChannelPublisher channelPublisher;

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
        channelPublisher.clear();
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

        assertThat(channelPublisher.deliveries).hasSize(1);
        OutboxDelivery dispatched = channelPublisher.deliveries.getFirst();
        assertThat(dispatched).isNotSameAs(original);
        assertThat(dispatched.eventData().getEventId()).isEqualTo(key.eventId());
        assertThat(dispatched.channel()).isEqualTo(Channel.DISTRIBUTED);
        assertThat(dispatched.transportTarget()).isEqualTo("kafka");
        assertThat(dispatched.topic()).isEqualTo("stored.topic.after-write");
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

        assertThat(channelPublisher.deliveries).isEmpty();
        assertThat(repository.findByEventIdAndChannel(key.eventId(), key.channel())).isNull();
    }

    private static OutboxDelivery delivery(String eventId) {
        StoredEvent payload = new StoredEvent(eventId, "aggregate-" + eventId, RAISED_AT);
        return new OutboxDelivery(
                new StoredEventEnvelope(eventId, payload, RAISED_AT),
                Channel.DISTRIBUTED,
                "kafka",
                "original.topic",
                payload.getArId(),
                "stored.event",
                1,
                null);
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

    static final class RecordingChannelPublisher implements OutboxChannelPublisher {
        private final List<OutboxDelivery> deliveries = new ArrayList<>();

        @Override
        public void publish(OutboxDelivery delivery) {
            deliveries.add(delivery);
        }

        void clear() {
            deliveries.clear();
        }
    }
}
