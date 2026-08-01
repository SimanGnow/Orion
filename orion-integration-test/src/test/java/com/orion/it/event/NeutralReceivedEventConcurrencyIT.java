package com.orion.it.event;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.EventData;
import com.orion.event.core.domain.DomainEventHandler;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.jpa.repository.JpaReceivedEventRepository;
import com.orion.jpa.repository.ReceivedEventJpaRepository;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Verifies saveAndFlush uniqueness arbitration before neutral handler side effects. */
@SpringBootTest(classes = NeutralReceivedEventConcurrencyIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class NeutralReceivedEventConcurrencyIT {

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @SpringBootConfiguration
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class
    })
    @EntityScan(basePackages = "com.orion.jpa.entity")
    @EnableJpaRepositories(basePackages = "com.orion.jpa.repository")
    static class TestApplication {
        @Bean
        JpaReceivedEventRepository jpaReceivedEventRepository(ReceivedEventJpaRepository jpaRepository) {
            return new JpaReceivedEventRepository(jpaRepository);
        }

        @Bean
        BarrierRepository barrierRepository(JpaReceivedEventRepository delegate) {
            return new BarrierRepository(delegate);
        }

        @Bean
        CountingHandler countingHandler() {
            return new CountingHandler();
        }

        @Bean
        EventHandlerRegistry eventHandlerRegistry(CountingHandler handler) {
            EventHandlerRegistry registry = new EventHandlerRegistry();
            registry.registerHandler(handler);
            return registry;
        }

        @Bean
        ReceivedEventHandlerInvoker receivedEventHandlerInvoker(
                BarrierRepository repository,
                EventHandlerRegistry registry) {
            return new ReceivedEventHandlerInvoker(repository, registry, "neutral-concurrent");
        }
    }

    @Autowired
    private ReceivedEventHandlerInvoker invoker;

    @Autowired
    private BarrierRepository repository;

    @Autowired
    private CountingHandler handler;

    @Test
    void concurrentFirstArrivalDispatchesOnlyWinnerAndRetryHitsExists() throws Exception {
        NeutralReceivedEventFixture.Event event = NeutralReceivedEventFixture.event();
        var envelope = NeutralReceivedEventFixture.envelope(event);
        repository.arm(event.getId());
        handler.count.set(0);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CompletableFuture<Throwable> first = consumeAsync(pool, envelope);
            CompletableFuture<Throwable> second = consumeAsync(pool, envelope);
            Throwable firstFailure = first.get(30, TimeUnit.SECONDS);
            Throwable secondFailure = second.get(30, TimeUnit.SECONDS);

            assertThat((firstFailure == null ? 0 : 1) + (secondFailure == null ? 0 : 1))
                    .isEqualTo(1);
            Throwable loser = firstFailure != null ? firstFailure : secondFailure;
            assertThat(hasCause(loser, DataIntegrityViolationException.class)).isTrue();
            assertThat(handler.count).hasValue(1);
        } finally {
            pool.shutdownNow();
        }

        assertThat(repository.exists("neutral-concurrent", event.getId())).isTrue();
        invoker.consume(envelope);
        assertThat(handler.count).hasValue(1);
    }

    @Test
    void handlerFailureRollsBackReceiptAndRedeliveryCanSucceed() {
        NeutralReceivedEventFixture.Event event = NeutralReceivedEventFixture.event();
        var envelope = NeutralReceivedEventFixture.envelope(event);
        handler.count.set(0);
        handler.fail.set(true);

        assertThatThrownBy(() -> invoker.consume(envelope))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("handler failure");
        assertThat(repository.exists("neutral-concurrent", event.getId())).isFalse();

        handler.fail.set(false);
        invoker.consume(envelope);

        assertThat(handler.count).hasValue(2);
        assertThat(repository.exists("neutral-concurrent", event.getId())).isTrue();
    }

    private CompletableFuture<Throwable> consumeAsync(
            ExecutorService pool,
            com.orion.event.core.receive.ReceivedEventEnvelope<NeutralReceivedEventFixture.Event> envelope) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                invoker.consume(envelope);
                return null;
            } catch (Throwable failure) {
                return failure;
            }
        }, pool);
    }

    private static boolean hasCause(Throwable failure, Class<? extends Throwable> expected) {
        for (Throwable current = failure; current != null; current = current.getCause()) {
            if (expected.isInstance(current)) {
                return true;
            }
        }
        return false;
    }

    static final class BarrierRepository implements ReceivedEventRepository {
        private final JpaReceivedEventRepository delegate;
        private volatile String armedEventId;
        private volatile CountDownLatch entrants = new CountDownLatch(0);

        BarrierRepository(JpaReceivedEventRepository delegate) {
            this.delegate = delegate;
        }

        void arm(String eventId) {
            armedEventId = eventId;
            entrants = new CountDownLatch(2);
        }

        @Override
        public void save(EventData<? extends DomainEvent> eventData, String consumerId) {
            delegate.save(eventData, consumerId);
        }

        @Override
        public boolean exists(String consumerId, String eventId) {
            if (eventId.equals(armedEventId)) {
                CountDownLatch barrier = entrants;
                barrier.countDown();
                try {
                    if (!barrier.await(15, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("both consumers did not reach exists barrier");
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("interrupted at exists barrier", exception);
                }
                armedEventId = null;
            }
            return delegate.exists(consumerId, eventId);
        }
    }

    static final class CountingHandler implements DomainEventHandler<NeutralReceivedEventFixture.Event> {
        private final AtomicInteger count = new AtomicInteger();
        private final AtomicBoolean fail = new AtomicBoolean();

        @Override
        public void handle(NeutralReceivedEventFixture.Event domainEvent) {
            count.incrementAndGet();
            if (fail.get()) {
                throw new IllegalStateException("handler failure");
            }
        }
    }
}
