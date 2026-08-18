package com.orion.it.event;

import com.orion.api.event.DomainEvent;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.jpa.entity.ReceivedEvent;
import com.orion.jpa.repository.JpaReceivedEventRepository;
import com.orion.jpa.repository.ReceivedEventJpaRepository;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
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
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

@SpringBootTest(classes = RepositoryConstructorReceiptTransactionIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class RepositoryConstructorReceiptTransactionIT {

    private static final String CONSUMER_ID = "repository-constructor-consumer";
    private static final String EVENT_ID = "repository-constructor-event";

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @Autowired
    private ReceivedEventHandlerInvoker invoker;

    @Autowired
    private ReceivedEventJpaRepository receivedEvents;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS u6_repository_constructor_effect (
                    event_id VARCHAR(255) PRIMARY KEY
                )
                """);
        jdbc.update("DELETE FROM u6_repository_constructor_effect");
        receivedEvents.deleteAll();
    }

    @Test
    void repositoryConstructorRollsBackReceiptAndHandlerEffectBeforeRetry() {
        AtomicInteger handlerCalls = new AtomicInteger();
        IllegalArgumentException handlerCause = new IllegalArgumentException("handler root cause");
        HandlerFailure expectedFailure = new HandlerFailure("repository handler failed", handlerCause);
        ReceivedEventEnvelope<TestEvent> envelope = envelope();

        invoker.registerHandler(TestEvent.class, ignored -> {
            int invocation = handlerCalls.incrementAndGet();
            jdbc.update(
                    "INSERT INTO u6_repository_constructor_effect (event_id) VALUES (?)",
                    EVENT_ID);
            if (invocation == 1) {
                throw expectedFailure;
            }
        });

        Throwable thrown = catchThrowable(() -> invoker.consume(envelope));

        assertThat(thrown).isSameAs(expectedFailure);
        assertThat(thrown).hasMessage("repository handler failed");
        assertThat(thrown.getCause()).isSameAs(handlerCause);

        boolean receiptAfterFailure = receivedEvents.existsByConsumerIdAndEventId(CONSUMER_ID, EVENT_ID);
        int effectsAfterFailure = countEffects();

        invoker.consume(envelope);

        assertSoftly(softly -> {
            softly.assertThat(receiptAfterFailure)
                    .as("failed handler receipt must roll back")
                    .isFalse();
            softly.assertThat(effectsAfterFailure)
                    .as("failed handler side effect must roll back")
                    .isZero();
            softly.assertThat(handlerCalls)
                    .as("retry must execute instead of being skipped by a stale receipt")
                    .hasValue(2);
            softly.assertThat(receivedEvents.existsByConsumerIdAndEventId(CONSUMER_ID, EVENT_ID))
                    .as("successful retry must commit one receipt")
                    .isTrue();
            softly.assertThat(countEffects())
                    .as("successful retry must commit one handler effect")
                    .isOne();
        });
    }

    private int countEffects() {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM u6_repository_constructor_effect WHERE event_id = ?",
                Integer.class,
                EVENT_ID);
        return count == null ? 0 : count;
    }

    private static ReceivedEventEnvelope<TestEvent> envelope() {
        TestEvent event = new TestEvent(EVENT_ID);
        return ReceivedEventEnvelope.canonical(
                EVENT_ID,
                event.getRaisedAt(),
                TestEvent.class.getName(),
                1,
                "u6.repository-constructor",
                "aggregate-1",
                null,
                event,
                BrokerPosition.kafka("u6.repository-constructor", 0, 1L));
    }

    @SpringBootConfiguration(proxyBeanMethods = false)
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            JdbcTemplateAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class
    })
    @EntityScan(basePackageClasses = ReceivedEvent.class)
    @EnableJpaRepositories(basePackageClasses = ReceivedEventJpaRepository.class)
    static class TestApplication {

        @Bean
        ReceivedEventRepository receivedEventRepository(ReceivedEventJpaRepository repository) {
            return new JpaReceivedEventRepository(repository);
        }

        @Bean
        EventHandlerRegistry eventHandlerRegistry() {
            return new EventHandlerRegistry();
        }

        @Bean
        ReceivedEventHandlerInvoker receivedEventHandlerInvoker(
                ReceivedEventRepository repository,
                EventHandlerRegistry registry) {
            return new ReceivedEventHandlerInvoker(repository, registry, CONSUMER_ID);
        }
    }

    private record TestEvent(String id) implements DomainEvent {

        @Override
        public String getId() {
            return id;
        }

        @Override
        public Instant getRaisedAt() {
            return Instant.parse("2026-08-18T00:00:00Z");
        }
    }

    private static final class HandlerFailure extends RuntimeException {

        private HandlerFailure(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
