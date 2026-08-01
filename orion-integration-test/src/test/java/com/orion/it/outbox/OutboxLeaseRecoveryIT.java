package com.orion.it.outbox;

import com.orion.core.outbox.OutboxEventEntity.EventState;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.outbox.core.compensator.EventCompensator;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.entity.WorkerRegistryRecord;
import com.orion.outbox.jpa.recovery.CompensationStartupRecovery;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.outbox.jpa.repository.WorkerRegistryRepository;
import com.orion.outbox.jpa.scheduler.OutboxSchedulerProperties;
import com.orion.outbox.jpa.service.JpaOutboxEventService;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P0-4 集成测试：在真实 MySQL 上验证 PROCESSING 卡住的 4 条恢复路径。
 * <p>
 * 覆盖 09-execution-plan.md §P0-4 全部验收标准：
 * <ol>
 *   <li>kill -9 强杀场景：worker_registry 残留 unclean 行 + PROCESSING 行 → 重启后 5s 内回放为 FAILED</li>
 *   <li>双实例并发：worker A 持有 lease，30s 后 worker B 在第 31s 用 lease-aware claim 抢回</li>
 *   <li>lease 未过期：worker B 在第 25s 抢同一行返回 false</li>
 *   <li>OutboxAdmin.recover(workerId) — 已在 {@code OutboxStateMachineIT} 覆盖</li>
 * </ol>
 */
@SpringBootTest(classes = OutboxLeaseRecoveryIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class OutboxLeaseRecoveryIT {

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
        JpaOutboxEventService jpaOutboxEventService(OutboxEventRepository repository) {
            return new JpaOutboxEventService(repository);
        }
    }

    @Autowired
    private JpaOutboxEventService service;

    @Autowired
    private OutboxEventRepository outboxRepository;

    @Autowired
    private WorkerRegistryRepository workerRegistryRepository;

    @Autowired
    private OutboxEventService outboxEventService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @AfterEach
    void cleanup() {
        outboxRepository.deleteAll();
        workerRegistryRepository.deleteAll();
    }

    /**
     * 验收 #1：进程被强杀后重启
     * <p>
     * 模拟：上一次启动的 worker_registry 行未被 @PreDestroy 标记 exited_at（kill -9 不触发回调）；
     * outbox 表里残留 PROCESSING 行属于该 worker。新启动的同 hostname 实例执行
     * CompensationStartupRecovery.onApplicationReady() 后，PROCESSING 应回放为 FAILED。
     * <p>
     * 注：本测试仅校验「回放」语义；「回放后 5s 内重新发布」由
     * {@code OutboxStartupAutoConfigIT} 验证完整 ApplicationReadyEvent → compensate 链路。
     */
    @Test
    void killDashNineRestartRecoversProcessingViaWorkerRegistry() {
        String hostname = "kill9-host";
        String crashedWorkerId = hostname + "#crashed-uuid";
        String currentWorkerId = hostname + "#current-uuid";

        // 1. 上一实例残留：worker_registry 行 exited_at=null + 一行 PROCESSING
        workerRegistryRepository.saveAndFlush(new WorkerRegistryRecord(
                crashedWorkerId, hostname, Instant.now().minus(Duration.ofMinutes(3)), null));
        outboxRepository.saveAndFlush(buildRow("evt-kill9", crashedWorkerId, EventState.PROCESSING, Instant.now()));

        // 2. 新实例启动 —— P1 重构后 recovery 内部用 TransactionTemplate，外部直接调即可
        AtomicInteger compensateCalls = new AtomicInteger();
        EventCompensator stubCompensator = (b, l) -> {
            compensateCalls.incrementAndGet();
            return 0;
        };
        CompensationStartupRecovery recovery = new CompensationStartupRecovery(
                fixedGenerator(currentWorkerId, hostname),
                workerRegistryRepository,
                outboxEventService,
                stubCompensator,
                new OutboxSchedulerProperties(),
                transactionManager);
        recovery.onApplicationReady();

        // 3. 上一实例 PROCESSING 已回放
        OutboxEvent recovered = outboxRepository.findByEventIdAndChannel("evt-kill9", Channel.DISTRIBUTED);
        assertThat(recovered.getState()).isEqualTo(EventState.FAILED);
        assertThat(recovered.getWorkerId()).isNull();
        assertThat(recovered.getClaimAt()).isNull();
        assertThat(recovered.getErrorMessage()).contains("stale processing recovered");

        // 4. 上一实例的 worker_registry 行 exited_at 已标记
        WorkerRegistryRecord crashed = workerRegistryRepository.findById(crashedWorkerId).orElseThrow();
        assertThat(crashed.getExitedAt()).isNotNull();

        // 5. 当前实例已注册
        assertThat(workerRegistryRepository.findById(currentWorkerId)).isPresent();

        // 6. 启动期立即触发了 compensate
        assertThat(compensateCalls.get()).isEqualTo(1);
    }

    /**
     * 验收 #2：lease 过期 30s 后被另一 worker 抢回
     * <p>
     * 通过手动构造 claim_at = NOW - 31s 模拟「lease 过期」场景，避免真实长等待。
     */
    @Test
    void workerBClaimsAfterLeaseExpired() {
        OutboxDeliveryKey key = distributedKey("evt-expired");
        outboxRepository.saveAndFlush(buildRow(key.eventId(), "worker-A",
                EventState.PROCESSING, Instant.now().minus(Duration.ofSeconds(31))));

        Instant leaseExpiredBefore = Instant.now().minus(Duration.ofSeconds(30));
        boolean stolen = service.claim(key, "worker-B", leaseExpiredBefore);

        assertThat(stolen).as("lease 已过期 31s，worker-B 应抢占成功").isTrue();
        OutboxEvent row = outboxRepository.findByEventIdAndChannel(key.eventId(), key.channel());
        assertThat(row.getWorkerId()).isEqualTo("worker-B");
        assertThat(row.getState()).isEqualTo(EventState.PROCESSING);
    }

    /**
     * 验收 #3：lease 未过期（25s）时其他 worker 抢回失败
     */
    @Test
    void workerBClaimWithinLeaseFails() {
        OutboxDeliveryKey key = distributedKey("evt-active");
        outboxRepository.saveAndFlush(buildRow(key.eventId(), "worker-A",
                EventState.PROCESSING, Instant.now().minus(Duration.ofSeconds(25))));

        Instant leaseExpiredBefore = Instant.now().minus(Duration.ofSeconds(30));
        boolean stolen = service.claim(key, "worker-B", leaseExpiredBefore);

        assertThat(stolen).as("lease 未过期，worker-B 不应抢占").isFalse();
        OutboxEvent row = outboxRepository.findByEventIdAndChannel(key.eventId(), key.channel());
        assertThat(row.getWorkerId()).isEqualTo("worker-A");
    }

    /**
     * 启动恢复仅影响本 hostname 下的实例，不同 hostname 不互扰
     */
    @Test
    void startupRecoveryIsScopedByHostname() {
        String myHostname = "scope-host-A";
        String foreignHostname = "scope-host-B";
        String foreignCrashedWorker = foreignHostname + "#crashed";

        workerRegistryRepository.saveAndFlush(new WorkerRegistryRecord(
                foreignCrashedWorker, foreignHostname, Instant.now().minus(Duration.ofMinutes(5)), null));
        outboxRepository.saveAndFlush(buildRow("evt-foreign", foreignCrashedWorker,
                EventState.PROCESSING, Instant.now()));

        CompensationStartupRecovery recovery = new CompensationStartupRecovery(
                fixedGenerator(myHostname + "#me", myHostname),
                workerRegistryRepository,
                outboxEventService,
                (b, l) -> 0,
                new OutboxSchedulerProperties(),
                transactionManager);
        recovery.onApplicationReady();

        OutboxEvent foreign = outboxRepository.findByEventIdAndChannel("evt-foreign", Channel.DISTRIBUTED);
        assertThat(foreign.getState()).as("跨 hostname 的 PROCESSING 不应被触碰").isEqualTo(EventState.PROCESSING);
        assertThat(foreign.getWorkerId()).isEqualTo(foreignCrashedWorker);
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

    private static OutboxEvent buildRow(String eventId, String workerId, EventState state, Instant claimAt) {
        OutboxEvent row = new OutboxEvent();
        row.setEventId(eventId);
        row.setEventClass("com.orion.test.FakeEvent");
        row.setEventData("{}");
        row.setEventKind(com.orion.core.outbox.OutboxEventEntity.EventType.INTEGRATION);
        row.setChannel(Channel.DISTRIBUTED);
        row.setState(state);
        row.setWorkerId(workerId);
        row.setClaimAt(claimAt);
        row.setRetryCount(0);
        row.setMaxRetries(3);
        return row;
    }

    private static OutboxDeliveryKey distributedKey(String eventId) {
        return new OutboxDeliveryKey(eventId, Channel.DISTRIBUTED);
    }
}
