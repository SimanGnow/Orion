package com.orion.it.outbox;

import com.orion.event.bus.DomainEventBus;
import com.orion.event.bus.EventBus;
import com.orion.event.bus.IntegrationEventBus;
import com.orion.event.core.delivery.Channel;
import com.orion.core.outbox.OutboxEventEntity.EventState;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.jpa.compensator.JpaEventCompensator;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.outbox.jpa.service.JpaOutboxEventMapper;
import com.orion.outbox.jpa.service.JpaOutboxEventService;
import com.orion.outbox.jpa.service.JpaOutboxFindNextRetry;
import com.orion.test.eventbus.FakeDomainEventBus;
import com.orion.test.eventbus.FakeIntegrationEventBus;
import org.junit.jupiter.api.AfterEach;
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

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P1-1 IT: 验证 scheduler/compensator <b>自身</b>能发现过期 PROCESSING 并完成「发现 → claim → publish → markSucceed」闭环。
 * <p>
 * 与 {@link OutboxLeaseRecoveryIT} 互补：
 * 后者只验证 lease-aware claim SQL 分支（直接调 {@code service.claim}），
 * 本测试通过 {@link JpaEventCompensator#compensate} 走真实补偿调度路径。
 * <p>
 * 修复对应 review 反馈：原 IT 仅验证 SQL 分支，不验证 scheduler/compensator 能发现这条记录。
 */
@SpringBootTest(classes = OutboxSchedulerDiscoveryIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class OutboxSchedulerDiscoveryIT {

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
        FakeIntegrationEventBus integrationEventBus() {
            return new FakeIntegrationEventBus();
        }

        @Bean
        FakeDomainEventBus domainEventBus() {
            return new FakeDomainEventBus();
        }

        @Bean
        EventBus eventBus(FakeDomainEventBus domain, FakeIntegrationEventBus integration) {
            return new EventBus() {
                @Override
                public DomainEventBus domain() {
                    return domain;
                }

                @Override
                public IntegrationEventBus integration() {
                    return integration;
                }
            };
        }

        @Bean
        WorkerIdGenerator workerIdGenerator() {
            return new WorkerIdGenerator() {
                @Override public String currentWorkerId() { return "alive-host#current"; }
                @Override public String currentHostname() { return "alive-host"; }
            };
        }

        @Bean
        JpaOutboxEventService outboxEventService(OutboxEventRepository repo) {
            return new JpaOutboxEventService(repo);
        }

        @Bean
        JpaOutboxFindNextRetry findNextRetry() {
            return new JpaOutboxFindNextRetry();
        }

        @Bean
        JpaOutboxEventMapper mapper() {
            return new JpaOutboxEventMapper();
        }

        @Bean
        JpaEventCompensator compensator(EventBus eventBus,
                                        JpaOutboxFindNextRetry findNextRetry,
                                        OutboxEventService service,
                                        JpaOutboxEventMapper mapper,
                                        WorkerIdGenerator gen) {
            long leaseMs = 30_000L;
            return new JpaEventCompensator(eventBus, findNextRetry, service, mapper, gen, leaseMs);
        }
    }

    @Autowired
    private OutboxEventRepository outboxRepository;

    @Autowired
    private JpaEventCompensator compensator;

    @Autowired
    private FakeIntegrationEventBus integrationBus;

    @AfterEach
    void cleanup() {
        outboxRepository.deleteAll();
        integrationBus.reset();
    }

    /**
     * 验证：compensator.compensate() 通过 findNextRetry 主动发现 PROCESSING + claim_at 过期的行，
     * 抢回 → publish → markSucceed 完整闭环。
     */
    @Test
    void compensateDiscoversAndProcessesLeaseExpiredProcessing() {
        String deadWorkerId = "dead-host#crashed";
        outboxRepository.saveAndFlush(buildIntegrationRow(
                "evt-stale-discovery", deadWorkerId,
                EventState.PROCESSING,
                Instant.now().minus(Duration.ofSeconds(60)),
                Instant.now().minus(Duration.ofMinutes(2))
        ));

        int processed = compensator.compensate(10, 5);

        assertThat(processed).as("compensator 应自主发现并处理过期 PROCESSING").isEqualTo(1);
        assertThat(integrationBus.size()).as("事件应通过 publish 真正发出").isEqualTo(1);

        OutboxEvent row = outboxRepository.findByEventIdAndChannel("evt-stale-discovery", Channel.DISTRIBUTED);
        assertThat(row.getState()).isEqualTo(EventState.SUCCEED);
        assertThat(row.getWorkerId()).isEqualTo("alive-host#current");
        assertThat(row.getProcessedAt()).isNotNull();
    }

    /**
     * 验证：lease 未过期的 PROCESSING 不被 compensator 接管（不会被列入 findNextRetry 候选）
     */
    @Test
    void compensateSkipsActiveLeasePotProcessing() {
        outboxRepository.saveAndFlush(buildIntegrationRow(
                "evt-active", "active-host#alive",
                EventState.PROCESSING,
                Instant.now().minus(Duration.ofSeconds(10)),
                Instant.now().minus(Duration.ofMinutes(2))
        ));

        int processed = compensator.compensate(10, 5);

        assertThat(processed).as("lease 未过期的 PROCESSING 不应被接管").isZero();
        assertThat(integrationBus.size()).isZero();

        OutboxEvent row = outboxRepository.findByEventIdAndChannel("evt-active", Channel.DISTRIBUTED);
        assertThat(row.getWorkerId()).as("原 worker 不应被覆盖").isEqualTo("active-host#alive");
        assertThat(row.getState()).isEqualTo(EventState.PROCESSING);
    }

    @Test
    void compensateNeverDiscoversParkedRows() {
        outboxRepository.saveAndFlush(buildIntegrationRow(
                "evt-parked", "operator",
                EventState.PARKED,
                Instant.now().minus(Duration.ofMinutes(2)),
                Instant.now().minus(Duration.ofMinutes(2))
        ));

        int processed = compensator.compensate(10, 5);

        assertThat(processed).as("PARKED 是运维终态，不能被自动补偿重新投递").isZero();
        assertThat(integrationBus.size()).isZero();
        assertThat(outboxRepository.findByEventIdAndChannel("evt-parked", Channel.DISTRIBUTED).getState())
                .isEqualTo(EventState.PARKED);
    }

    private static OutboxEvent buildIntegrationRow(String eventId, String workerId,
                                                   EventState state, Instant claimAt, Instant timestamp) {
        OutboxEvent row = new OutboxEvent();
        row.setEventId(eventId);
        row.setEventClass(TestRecoveredIntegrationEvent.class.getName());
        row.setEventData("{\"id\":\"" + eventId + "\",\"topic\":\"recovery-topic\"}");
        row.setEventKind(com.orion.core.outbox.OutboxEventEntity.EventType.INTEGRATION);
        row.setChannel(Channel.DISTRIBUTED);
        row.setState(state);
        row.setWorkerId(workerId);
        row.setClaimAt(claimAt);
        row.setRaisedAt(timestamp);
        row.setRetryCount(0);
        row.setMaxRetries(3);
        return row;
    }
}
