package com.orion.outbox.jpa.recovery;

import com.orion.core.outbox.OutboxEventEntity.EventState;
import com.orion.event.core.delivery.Channel;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.compensator.EventCompensator;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.entity.WorkerRegistryRecord;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.outbox.jpa.repository.WorkerRegistryRepository;
import com.orion.outbox.jpa.scheduler.OutboxSchedulerProperties;
import com.orion.outbox.jpa.service.JpaOutboxEventService;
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
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link CompensationStartupRecovery} 启动期回放 / 退出期标记测试。
 * <p>
 * P1 重构后：recovery 内部用 TransactionTemplate 包事务，测试直接调用
 * {@link CompensationStartupRecovery#onApplicationReady()} / {@link CompensationStartupRecovery#onShutdown()}
 * 即可，不再需要手工套事务。
 * <p>
 * EventCompensator 替换为计数 stub，让本测试聚焦于「回放」语义；
 * 「回放+立即 compensate」全链路由 {@code OutboxStartupAutoConfigIT} 覆盖。
 */
@SpringBootTest(classes = CompensationStartupRecoveryTest.TestApplication.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:startup-recovery-test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class CompensationStartupRecoveryTest {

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
        JpaOutboxEventService jpaOutboxEventService(OutboxEventRepository repo) {
            return new JpaOutboxEventService(repo);
        }
    }

    @Autowired
    private WorkerRegistryRepository workerRegistryRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private OutboxEventService outboxEventService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private AtomicInteger compensateInvocations;
    private EventCompensator countingCompensator;
    private OutboxSchedulerProperties properties;

    @BeforeEach
    @AfterEach
    void cleanup() {
        outboxEventRepository.deleteAll();
        workerRegistryRepository.deleteAll();
        compensateInvocations = new AtomicInteger();
        countingCompensator = (batchSize, lookBackSeconds) -> {
            compensateInvocations.incrementAndGet();
            return 0;
        };
        properties = new OutboxSchedulerProperties();
    }

    private CompensationStartupRecovery newRecovery(WorkerIdGenerator generator) {
        return new CompensationStartupRecovery(
                generator,
                workerRegistryRepository,
                outboxEventService,
                countingCompensator,
                properties,
                transactionManager);
    }

    @Test
    void onApplicationReadyRegistersSelfAndRecoversPredecessorsProcessing() {
        String hostname = "test-host";
        String prevWorkerId = hostname + "#prev";
        String myWorkerId = hostname + "#current";

        workerRegistryRepository.saveAndFlush(new WorkerRegistryRecord(
                prevWorkerId, hostname, Instant.now().minus(Duration.ofMinutes(10)), null));
        outboxEventRepository.saveAndFlush(rowWithWorker("evt-stuck", prevWorkerId, EventState.PROCESSING));
        outboxEventRepository.saveAndFlush(rowWithWorker("evt-done", prevWorkerId, EventState.SUCCEED));

        newRecovery(fixedGenerator(myWorkerId, hostname)).onApplicationReady();

        assertThat(workerRegistryRepository.findById(myWorkerId)).isPresent();
        OutboxEvent stuck = outboxEventRepository.findByEventIdAndChannel("evt-stuck", Channel.DISTRIBUTED);
        assertThat(stuck.getState()).isEqualTo(EventState.FAILED);
        assertThat(stuck.getWorkerId()).isNull();
        assertThat(stuck.getClaimAt()).isNull();

        OutboxEvent done = outboxEventRepository.findByEventIdAndChannel("evt-done", Channel.DISTRIBUTED);
        assertThat(done.getState()).isEqualTo(EventState.SUCCEED);

        WorkerRegistryRecord prev = workerRegistryRepository.findById(prevWorkerId).orElseThrow();
        assertThat(prev.getExitedAt()).isNotNull();

        assertThat(compensateInvocations.get())
                .as("回放完成后必须立即触发 compensate（P1-2 验收）").isEqualTo(1);
    }

    @Test
    void onApplicationReadyWithNoPredecessorOnlyRegistersSelfAndStillTriggersCompensate() {
        String myWorkerId = "lone-host#current";

        newRecovery(fixedGenerator(myWorkerId, "lone-host")).onApplicationReady();

        assertThat(workerRegistryRepository.findAll()).hasSize(1);
        assertThat(workerRegistryRepository.findById(myWorkerId)).isPresent();
        assertThat(compensateInvocations.get())
                .as("即使无 predecessor 也应触发一次启动期 compensate（拾起其他来源 FAILED）").isEqualTo(1);
    }

    @Test
    void onApplicationReadyIgnoresGracefullyExitedPredecessors() {
        String hostname = "exit-host";
        String gracefulWorkerId = hostname + "#graceful";
        String myWorkerId = hostname + "#current";

        workerRegistryRepository.saveAndFlush(new WorkerRegistryRecord(
                gracefulWorkerId, hostname, Instant.now().minus(Duration.ofMinutes(20)),
                Instant.now().minus(Duration.ofMinutes(15))));
        outboxEventRepository.saveAndFlush(rowWithWorker("evt-leftover", gracefulWorkerId, EventState.PROCESSING));

        newRecovery(fixedGenerator(myWorkerId, hostname)).onApplicationReady();

        OutboxEvent leftover = outboxEventRepository.findByEventIdAndChannel("evt-leftover", Channel.DISTRIBUTED);
        assertThat(leftover.getState()).isEqualTo(EventState.PROCESSING);
        assertThat(leftover.getWorkerId()).isEqualTo(gracefulWorkerId);
    }

    @Test
    void onShutdownMarksOwnExitedAt() {
        String myWorkerId = "shutdown-host#current";
        CompensationStartupRecovery recovery = newRecovery(fixedGenerator(myWorkerId, "shutdown-host"));
        recovery.onApplicationReady();
        recovery.onShutdown();

        WorkerRegistryRecord self = workerRegistryRepository.findById(myWorkerId).orElseThrow();
        assertThat(self.getExitedAt()).isNotNull();
    }

    @Test
    void onApplicationReadyDoesNotTouchOtherHostnamesProcessing() {
        String myHostname = "host-A";
        String foreignHostname = "host-B";
        String foreignWorkerId = foreignHostname + "#foreign";
        String myWorkerId = myHostname + "#current";

        workerRegistryRepository.saveAndFlush(new WorkerRegistryRecord(
                foreignWorkerId, foreignHostname, Instant.now().minus(Duration.ofMinutes(5)), null));
        outboxEventRepository.saveAndFlush(rowWithWorker("evt-foreign", foreignWorkerId, EventState.PROCESSING));

        newRecovery(fixedGenerator(myWorkerId, myHostname)).onApplicationReady();

        OutboxEvent foreign = outboxEventRepository.findByEventIdAndChannel("evt-foreign", Channel.DISTRIBUTED);
        assertThat(foreign.getState()).isEqualTo(EventState.PROCESSING);
        assertThat(foreign.getWorkerId()).isEqualTo(foreignWorkerId);

        WorkerRegistryRecord foreignRow = workerRegistryRepository.findById(foreignWorkerId).orElseThrow();
        assertThat(foreignRow.getExitedAt()).isNull();
    }

    @Test
    void recoveryFailureDoesNotBlockCompensateTrigger() {
        // 用一个会让回放 fail 的 generator（hostname 为 null）
        WorkerIdGenerator brokenGen = new WorkerIdGenerator() {
            @Override public String currentWorkerId() { return "broken#worker"; }
            @Override public String currentHostname() { return null; }
        };

        // hostname=null 会导致 worker_registry.save 抛 not-null 约束
        newRecovery(brokenGen).onApplicationReady();

        // compensate 仍应被调用一次（回放异常被 catch 不阻塞后续 trigger）
        assertThat(compensateInvocations.get())
                .as("回放抛异常仍应触发 compensate，不让 lease 兜底链路因启动期问题断掉").isEqualTo(1);
    }

    // ---------- helpers ----------

    private static WorkerIdGenerator fixedGenerator(String workerId, String hostname) {
        return new WorkerIdGenerator() {
            @Override
            public String currentWorkerId() {
                return workerId;
            }

            @Override
            public String currentHostname() {
                return hostname;
            }
        };
    }

    private static OutboxEvent rowWithWorker(String eventId, String workerId, EventState state) {
        OutboxEvent row = new OutboxEvent();
        row.setEventId(eventId);
        row.setEventClass("com.orion.test.FakeEvent");
        row.setEventData("{}");
        row.setEventKind(com.orion.core.outbox.OutboxEventEntity.EventType.INTEGRATION);
        row.setChannel(Channel.DISTRIBUTED);
        row.setState(state);
        row.setWorkerId(workerId);
        if (state == EventState.PROCESSING) {
            row.setClaimAt(Instant.now());
        }
        row.setRetryCount(0);
        row.setMaxRetries(3);
        return row;
    }
}
