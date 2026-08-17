package com.orion.it.event;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.EventProcessingMode;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.core.outbox.OutboxEventEntity.EventState;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.event.core.domain.EventDispatcher;
import com.orion.event.core.receive.ReceiptAwareEventExecutor;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.jpa.entity.ReceivedEvent;
import com.orion.jpa.repository.JpaReceivedEventRepository;
import com.orion.jpa.repository.ReceivedEventJpaRepository;
import com.orion.outbox.core.port.OutboxChannelPublisher;
import com.orion.outbox.core.port.OutboxDeliveryReader;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.service.DefaultOutboxChannelPublisher;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.reader.JpaOutboxDeliveryReader;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.outbox.jpa.service.JpaOutboxEventMapper;
import com.orion.outbox.jpa.service.JpaOutboxEventService;
import com.orion.outbox.jpa.writer.JpaOutboxDeliveryWriter;
import com.orion.spring.event.EventPublisherListener;
import com.orion.spring.event.OutboxDeliveryTransactionCommittedEvent;
import com.orion.spring.event.receive.TransactionalReceiptAwareEventExecutor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.sql.SQLIntegrityConstraintViolationException;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

@SpringBootTest(classes = LocalFirstSharedReceiptIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class LocalFirstSharedReceiptIT {

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @Autowired
    private ReceiptBoundaryService service;

    @Autowired
    private ReceivedEventJpaRepository receivedEvents;

    @Autowired
    private BarrierReceivedEventRepository receiptRepository;

    @Autowired
    private ReceiptAwareEventExecutor receiptExecutor;

    @Autowired
    private OutboxEventRepository outboxEvents;

    @Autowired
    private EventPublisherListener listener;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS u6_receipt_effect (
                    id VARCHAR(255) PRIMARY KEY,
                    effect_kind VARCHAR(32) NOT NULL
                )
                """);
        jdbc.update("DELETE FROM u6_receipt_effect");
        outboxEvents.deleteAll();
        receivedEvents.deleteAll();
        receiptRepository.clearBarrier();
    }

    @Test
    void handlerFailureRollsBackReceiptAndSideEffectButOuterMarkerCommits() {
        service.catchHandlerFailureAndCommitOuterMarker("evt-rollback");

        assertSoftly(softly -> {
            softly.assertThat(receivedEvents.existsByConsumerIdAndEventId(
                            "consumer-A", "evt-rollback"))
                    .as("the failed receipt transaction must roll back")
                    .isFalse();
            softly.assertThat(countEffect("evt-rollback", "HANDLER"))
                    .as("the handler side effect must share the receipt rollback")
                    .isZero();
            softly.assertThat(countEffect("evt-rollback", "OUTER_MARKER"))
                    .as("the caller must resume and commit after catching the handler failure")
                    .isOne();
        });
    }

    @Test
    void failedLocalOutboxDispatchRollsBackReceiptAndSideEffectAndMarksRowFailed() {
        OutboxDelivery delivery = localDelivery("evt-local-failure", "consumer-A");
        OutboxDeliveryKey key = OutboxDeliveryKey.from(delivery);
        JpaOutboxDeliveryWriter writer = new JpaOutboxDeliveryWriter(outboxEvents);

        new TransactionTemplate(transactionManager).executeWithoutResult(
                status -> writer.appendAll(List.of(delivery)));

        listener.handle(new OutboxDeliveryTransactionCommittedEvent(this, List.of(key)));

        OutboxEvent row = outboxEvents.findByEventIdAndChannel(key.eventId(), key.channel());
        assertSoftly(softly -> {
            softly.assertThat(row.getState()).isEqualTo(EventState.FAILED);
            softly.assertThat(row.getErrorMessage()).contains("handler failed");
            softly.assertThat(receivedEvents.existsByConsumerIdAndEventId(
                            "consumer-A", key.eventId()))
                    .as("failed LOCAL receipt must roll back")
                    .isFalse();
            softly.assertThat(countEffect(key.eventId(), "HANDLER"))
                    .as("failed LOCAL handler side effect must roll back")
                    .isZero();
        });
    }

    @Test
    void concurrentFirstArrivalExecutesOneHandlerAndRetrySkipsCleanly()
            throws InterruptedException, ExecutionException, TimeoutException {
        String eventId = "evt-concurrent";
        AtomicInteger handlerCalls = new AtomicInteger();
        receiptRepository.armBarrier(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService workers = Executors.newFixedThreadPool(2);

        try {
            Future<AttemptOutcome> first = workers.submit(
                    () -> executeConcurrentAttempt(start, eventId, handlerCalls));
            Future<AttemptOutcome> second = workers.submit(
                    () -> executeConcurrentAttempt(start, eventId, handlerCalls));
            start.countDown();

            assertThat(List.of(
                    first.get(20, TimeUnit.SECONDS),
                    second.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(AttemptOutcome.SUCCEEDED, AttemptOutcome.LOST_UNIQUE_RACE);
        } finally {
            receiptRepository.clearBarrier();
            workers.shutdownNow();
            workers.awaitTermination(5, TimeUnit.SECONDS);
        }

        assertThat(handlerCalls).hasValue(1);
        assertThat(receivedEvents.existsByConsumerIdAndEventId("consumer-A", eventId)).isTrue();

        AtomicInteger retryCalls = new AtomicInteger();
        receiptExecutor.execute(envelope(eventId), "consumer-A", retryCalls::incrementAndGet);

        assertThat(retryCalls).hasValue(0);
        assertThat(handlerCalls).hasValue(1);
    }

    private AttemptOutcome executeConcurrentAttempt(
            CountDownLatch start,
            String eventId,
            AtomicInteger handlerCalls) throws InterruptedException {
        start.await();
        try {
            receiptExecutor.execute(
                    envelope(eventId), "consumer-A", handlerCalls::incrementAndGet);
            return AttemptOutcome.SUCCEEDED;
        } catch (DataIntegrityViolationException uniqueRaceLoss) {
            SQLIntegrityConstraintViolationException mysqlError =
                    requireSqlIntegrityConstraintViolation(uniqueRaceLoss);
            assertSoftly(softly -> {
                softly.assertThat(mysqlError.getErrorCode())
                        .as("the losing insert must be MySQL duplicate-key error 1062")
                        .isEqualTo(1062);
                softly.assertThat(mysqlError.getSQLState())
                        .as("the losing insert must report integrity-constraint SQLState")
                        .isEqualTo("23000");
                softly.assertThat(mysqlError.getMessage())
                        .as("the duplicate must target the receipt identity constraint")
                        .contains("uk_received_consumer_event");
            });
            return AttemptOutcome.LOST_UNIQUE_RACE;
        }
    }

    private SQLIntegrityConstraintViolationException requireSqlIntegrityConstraintViolation(Throwable failure) {
        Throwable cause = failure;
        while (cause != null) {
            if (cause instanceof SQLIntegrityConstraintViolationException sqlIntegrityFailure) {
                return sqlIntegrityFailure;
            }
            cause = cause.getCause();
        }
        throw new AssertionError(
                "Expected SQLIntegrityConstraintViolationException in the unique-race cause chain",
                failure);
    }

    private int countEffect(String eventId, String kind) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM u6_receipt_effect WHERE id = ? AND effect_kind = ?",
                Integer.class,
                eventId + ":" + kind,
                kind);
        return count == null ? 0 : count;
    }

    @SpringBootConfiguration(proxyBeanMethods = false)
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            JdbcTemplateAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class
    })
    @EntityScan(basePackageClasses = {ReceivedEvent.class, OutboxEvent.class})
    @EnableJpaRepositories(basePackageClasses = {
            ReceivedEventJpaRepository.class,
            OutboxEventRepository.class
    })
    static class TestApplication {

        @Bean
        BarrierReceivedEventRepository receivedEventRepository(
                ReceivedEventJpaRepository repository) {
            return new BarrierReceivedEventRepository(
                    new JpaReceivedEventRepository(repository));
        }

        @Bean
        ReceiptAwareEventExecutor receiptAwareEventExecutor(
                ReceivedEventRepository repository) {
            return new TransactionalReceiptAwareEventExecutor(repository);
        }

        @Bean
        ReceiptBoundaryService receiptBoundaryService(
                ReceiptAwareEventExecutor executor,
                JdbcTemplate jdbc) {
            return new ReceiptBoundaryService(executor, jdbc);
        }

        @Bean
        FailingLocalDispatcher failingLocalDispatcher(JdbcTemplate jdbc) {
            return new FailingLocalDispatcher(jdbc);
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
        OutboxChannelPublisher outboxChannelPublisher(
                FailingLocalDispatcher dispatcher,
                ReceiptAwareEventExecutor executor) {
            return new DefaultOutboxChannelPublisher(dispatcher, null, executor);
        }

        @Bean
        WorkerIdGenerator workerIdGenerator() {
            return new WorkerIdGenerator() {
                @Override
                public String currentWorkerId() {
                    return "u6-local-worker";
                }

                @Override
                public String currentHostname() {
                    return "u6-local-host";
                }
            };
        }

        @Bean
        EventPublisherListener eventPublisherListener(
                OutboxEventService eventService,
                WorkerIdGenerator workerIdGenerator,
                OutboxDeliveryReader deliveryReader,
                OutboxChannelPublisher channelPublisher) {
            return new EventPublisherListener(
                    eventService, workerIdGenerator, deliveryReader, channelPublisher);
        }
    }

    static class BarrierReceivedEventRepository implements ReceivedEventRepository {

        private final ReceivedEventRepository delegate;
        private volatile CyclicBarrier barrier;

        BarrierReceivedEventRepository(ReceivedEventRepository delegate) {
            this.delegate = delegate;
        }

        void armBarrier(int parties) {
            barrier = new CyclicBarrier(parties);
        }

        void clearBarrier() {
            barrier = null;
        }

        @Override
        public void save(
                DomainEventEnvelope<? extends DomainEvent> eventData,
                String consumerId) {
            delegate.save(eventData, consumerId);
        }

        @Override
        public boolean exists(String consumerId, String eventId) {
            boolean exists = delegate.exists(consumerId, eventId);
            CyclicBarrier current = barrier;
            if (!exists && current != null) {
                await(current);
            }
            return exists;
        }

        private static void await(CyclicBarrier barrier) {
            try {
                barrier.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("receipt race barrier interrupted", interrupted);
            } catch (BrokenBarrierException | TimeoutException failure) {
                throw new IllegalStateException("receipt race barrier failed", failure);
            }
        }
    }

    static class ReceiptBoundaryService {

        private final ReceiptAwareEventExecutor executor;
        private final JdbcTemplate jdbc;

        ReceiptBoundaryService(ReceiptAwareEventExecutor executor, JdbcTemplate jdbc) {
            this.executor = executor;
            this.jdbc = jdbc;
        }

        @Transactional
        public void catchHandlerFailureAndCommitOuterMarker(String eventId) {
            try {
                executor.execute(envelope(eventId), "consumer-A", () -> {
                    insertEffect(eventId, "HANDLER");
                    throw new IllegalStateException("handler failed");
                });
            } catch (IllegalStateException failure) {
                if (!"handler failed".equals(failure.getMessage())) {
                    throw failure;
                }
                insertEffect(eventId, "OUTER_MARKER");
            }
        }

        private void insertEffect(String eventId, String kind) {
            jdbc.update(
                    "INSERT INTO u6_receipt_effect (id, effect_kind) VALUES (?, ?)",
                    eventId + ":" + kind,
                    kind);
        }
    }

    static class FailingLocalDispatcher implements EventDispatcher {

        private final JdbcTemplate jdbc;

        FailingLocalDispatcher(JdbcTemplate jdbc) {
            this.jdbc = jdbc;
        }

        @Override
        public void dispatch(EventProcessingMode mode, DomainEventEnvelope<?> event) {
            if (mode != EventProcessingMode.SYNC) {
                throw new IllegalArgumentException("LOCAL dispatch must be synchronous");
            }
            String eventId = event.getEventId();
            jdbc.update(
                    "INSERT INTO u6_receipt_effect (id, effect_kind) VALUES (?, ?)",
                    eventId + ":HANDLER",
                    "HANDLER");
            throw new IllegalStateException("handler failed for " + eventId);
        }
    }

    private static DomainEventEnvelope<TestEvent> envelope(String eventId) {
        TestEvent event = new TestEvent(eventId);
        return new TestEnvelope(eventId, event, event.getRaisedAt());
    }

    private static OutboxDelivery localDelivery(String eventId, String originConsumerId) {
        return new OutboxDelivery(
                envelope(eventId),
                Channel.LOCAL,
                null,
                null,
                "aggregate-1",
                "u6.local.test",
                1,
                originConsumerId);
    }

    private enum AttemptOutcome {
        SUCCEEDED,
        LOST_UNIQUE_RACE
    }

    private record TestEnvelope(
            String eventId,
            TestEvent payload,
            Instant timestamp) implements DomainEventEnvelope<TestEvent> {

        @Override
        public String getEventId() {
            return eventId;
        }

        @Override
        public TestEvent getPayload() {
            return payload;
        }

        @Override
        public Instant getTimestamp() {
            return timestamp;
        }

        @Override
        public String getArId() {
            return "aggregate-1";
        }
    }

    private record TestEvent(String id) implements DomainEvent {

        @Override
        public String getId() {
            return id;
        }

        @Override
        public Instant getRaisedAt() {
            return Instant.parse("2026-08-01T00:00:00Z");
        }
    }
}
