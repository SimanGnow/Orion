package com.orion.it.event;

import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.DomainEventDataSnapshot;
import com.orion.event.core.delivery.DurableEventPublisher;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.it.u2capability.localfirst.U2LocalFirstEvent;
import com.orion.jpa.config.OrionJpaAutoConfig;
import com.orion.outbox.jpa.config.OutboxJpaAutoConfig;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.starter.autoconfigure.OrionAutoConfig;
import com.orion.starter.jpa.OrionJpaStarterAutoConfig;
import com.orion.starter.jpa.OrionJpaStarterDurablePublisherAutoConfig;
import com.orion.starter.jpa.OrionJpaStarterLocalFirstCapabilityAutoConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.aop.AopAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@SpringBootTest(classes = LocalFirstDisabledCapabilityJpaIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false",
        "spring.main.web-application-type=none",
        "orion.jpa.domain-repository=com.orion.it.u2capability.local.__no_domain_repositories__",
        "orion.event.scan-packages=com.orion.it.u2capability.local",
        "orion.outbox.scheduler.enabled=false"
})
class LocalFirstDisabledCapabilityJpaIT {

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @SpringBootConfiguration
    @ImportAutoConfiguration({
            AopAutoConfiguration.class,
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class,
            OrionAutoConfig.class,
            OrionJpaAutoConfig.class,
            OutboxJpaAutoConfig.class,
            OrionJpaStarterAutoConfig.class,
            OrionJpaStarterLocalFirstCapabilityAutoConfig.class,
            OrionJpaStarterDurablePublisherAutoConfig.class
    })
    static class TestApplication {
    }

    @Autowired
    private DurableEventPublisher publisher;

    @Autowired
    private OutboxEventRepository outboxEvents;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    void clearRows() {
        outboxEvents.deleteAll();
    }

    @Test
    void unscannedLocalFirstFailsBeforeRealJpaWriterWhenCapabilityIsDisabled() {
        U2LocalFirstEvent event = new U2LocalFirstEvent();

        Throwable failure = catchThrowable(() -> new TransactionTemplate(transactionManager)
                .executeWithoutResult(status ->
                        publisher.publish(event, DomainEventDataSnapshot.from(event))));

        assertThat(failure)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("LOCAL_FIRST delivery capability is disabled")
                .hasMessageContaining("exactly one EventTransport");
        assertThat(outboxEvents.findByEventIdAndChannel(event.getId(), Channel.LOCAL)).isNull();
        assertThat(outboxEvents.findByEventIdAndChannel(event.getId(), Channel.DISTRIBUTED)).isNull();
        assertThat(outboxEvents.count()).isZero();
    }
}
