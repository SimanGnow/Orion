package com.orion.it.event;

import com.orion.event.core.domain.EventHandlerRegistry;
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
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** Pure DomainEvent receipt idempotency against real MySQL. */
@SpringBootTest(classes = ReceivedEventIdempotencyIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class ReceivedEventIdempotencyIT {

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
    }

    @Autowired
    private JpaReceivedEventRepository repository;

    @Test
    void sameConsumerSecondConsumeIsIdempotentlySkipped() {
        NeutralReceivedEventFixture.Event event = NeutralReceivedEventFixture.event();
        AtomicInteger count = new AtomicInteger();
        EventHandlerRegistry registry = NeutralReceivedEventFixture.registryWithCountingHandler(count);
        ReceivedEventHandlerInvoker invoker = new ReceivedEventHandlerInvoker(repository, registry, "consumer-A");

        invoker.consume(NeutralReceivedEventFixture.envelope(event));
        invoker.consume(NeutralReceivedEventFixture.envelope(event));

        assertThat(count).hasValue(1);
    }

    @Test
    void differentConsumersEachConsumeSameEventOnce() {
        NeutralReceivedEventFixture.Event event = NeutralReceivedEventFixture.event();
        AtomicInteger countA = new AtomicInteger();
        AtomicInteger countB = new AtomicInteger();
        ReceivedEventHandlerInvoker invokerA = new ReceivedEventHandlerInvoker(
                repository,
                NeutralReceivedEventFixture.registryWithCountingHandler(countA),
                "consumer-A");
        ReceivedEventHandlerInvoker invokerB = new ReceivedEventHandlerInvoker(
                repository,
                NeutralReceivedEventFixture.registryWithCountingHandler(countB),
                "consumer-B");

        invokerA.consume(NeutralReceivedEventFixture.envelope(event));
        invokerB.consume(NeutralReceivedEventFixture.envelope(event));

        assertThat(countA).hasValue(1);
        assertThat(countB).hasValue(1);
    }
}
