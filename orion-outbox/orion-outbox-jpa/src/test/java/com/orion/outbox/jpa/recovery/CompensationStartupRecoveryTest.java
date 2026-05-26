package com.orion.outbox.jpa.recovery;

import com.orion.core.outbox.OutboxEventEntity.EventState;
import com.orion.core.outbox.WorkerIdGenerator;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.entity.WorkerRegistryRecord;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.outbox.jpa.repository.WorkerRegistryRepository;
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
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link CompensationStartupRecovery} 启动期回放 / 退出期标记测试。
 * <p>
 * 关键设计：CompensationStartupRecovery <b>不</b>作为 Bean 自动加载，
 * 避免 @PostConstruct 在 Spring 上下文初始化时被触发；每个测试方法
 * 手动 new + 调用 onStart()/onShutdown() 校验语义。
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

    private TransactionTemplate txTemplate;

    @BeforeEach
    @AfterEach
    void cleanup() {
        outboxEventRepository.deleteAll();
        workerRegistryRepository.deleteAll();
        txTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * 把直接 new 出来的 recovery 包进事务里调用：
     * recovery 的 @Transactional 仅在 Spring 代理路径生效，测试需自行托管事务上下文。
     */
    private void inTx(Runnable action) {
        txTemplate.executeWithoutResult(status -> action.run());
    }

    @Test
    void onStartRegistersSelfAndRecoversPredecessorsProcessing() {
        String hostname = "test-host";
        String prevWorkerId = hostname + "#prev";
        String myWorkerId = hostname + "#current";

        // 1. 模拟上一实例未优雅退出
        workerRegistryRepository.saveAndFlush(new WorkerRegistryRecord(
                prevWorkerId, hostname, Instant.now().minus(Duration.ofMinutes(10)), null));

        // 2. 上一实例名下 1 个 PROCESSING + 1 个 SUCCEED
        outboxEventRepository.saveAndFlush(rowWithWorker("evt-stuck", prevWorkerId, EventState.PROCESSING));
        outboxEventRepository.saveAndFlush(rowWithWorker("evt-done", prevWorkerId, EventState.SUCCEED));

        // 3. 当前实例启动
        WorkerIdGenerator fixedGen = fixedGenerator(myWorkerId, hostname);
        CompensationStartupRecovery recovery = new CompensationStartupRecovery(
                fixedGen, workerRegistryRepository, outboxEventService);
        inTx(recovery::onStart);

        // 4. 当前 worker 已注册
        assertThat(workerRegistryRepository.findById(myWorkerId)).isPresent();

        // 5. 上一实例 PROCESSING 行被回放为 FAILED + 字段清空
        OutboxEvent stuck = outboxEventRepository.findByEventId("evt-stuck");
        assertThat(stuck.getState()).isEqualTo(EventState.FAILED);
        assertThat(stuck.getWorkerId()).isNull();
        assertThat(stuck.getClaimAt()).isNull();

        // 6. 上一实例非 PROCESSING 行不受影响
        OutboxEvent done = outboxEventRepository.findByEventId("evt-done");
        assertThat(done.getState()).isEqualTo(EventState.SUCCEED);

        // 7. 上一实例 worker_registry 行 exited_at 已被标记
        WorkerRegistryRecord prev = workerRegistryRepository.findById(prevWorkerId).orElseThrow();
        assertThat(prev.getExitedAt()).isNotNull();
    }

    @Test
    void onStartWithNoPredecessorOnlyRegistersSelf() {
        String myWorkerId = "lone-host#current";

        WorkerIdGenerator fixedGen = fixedGenerator(myWorkerId, "lone-host");
        CompensationStartupRecovery recovery = new CompensationStartupRecovery(
                fixedGen, workerRegistryRepository, outboxEventService);
        inTx(recovery::onStart);

        assertThat(workerRegistryRepository.findAll()).hasSize(1);
        assertThat(workerRegistryRepository.findById(myWorkerId)).isPresent();
    }

    @Test
    void onStartIgnoresGracefullyExitedPredecessors() {
        String hostname = "exit-host";
        String gracefulWorkerId = hostname + "#graceful";
        String myWorkerId = hostname + "#current";

        // 上一实例已优雅退出（exited_at 非 null）
        workerRegistryRepository.saveAndFlush(new WorkerRegistryRecord(
                gracefulWorkerId, hostname, Instant.now().minus(Duration.ofMinutes(20)),
                Instant.now().minus(Duration.ofMinutes(15))));
        outboxEventRepository.saveAndFlush(rowWithWorker("evt-leftover", gracefulWorkerId, EventState.PROCESSING));

        WorkerIdGenerator fixedGen = fixedGenerator(myWorkerId, hostname);
        CompensationStartupRecovery recovery =
                new CompensationStartupRecovery(fixedGen, workerRegistryRepository, outboxEventService);
        inTx(recovery::onStart);

        // 不应回放优雅退出实例的 PROCESSING（理论上不存在这种情况，但本测试明确边界）
        OutboxEvent leftover = outboxEventRepository.findByEventId("evt-leftover");
        assertThat(leftover.getState()).isEqualTo(EventState.PROCESSING);
        assertThat(leftover.getWorkerId()).isEqualTo(gracefulWorkerId);
    }

    @Test
    void onShutdownMarksOwnExitedAt() {
        String myWorkerId = "shutdown-host#current";
        WorkerIdGenerator fixedGen = fixedGenerator(myWorkerId, "shutdown-host");

        CompensationStartupRecovery recovery = new CompensationStartupRecovery(
                fixedGen, workerRegistryRepository, outboxEventService);
        inTx(recovery::onStart);
        inTx(recovery::onShutdown);

        WorkerRegistryRecord self = workerRegistryRepository.findById(myWorkerId).orElseThrow();
        assertThat(self.getExitedAt()).isNotNull();
    }

    @Test
    void onStartDoesNotTouchOtherHostnamesProcessing() {
        String myHostname = "host-A";
        String foreignHostname = "host-B";
        String foreignWorkerId = foreignHostname + "#foreign";
        String myWorkerId = myHostname + "#current";

        // 不同 hostname 的未退出 worker
        workerRegistryRepository.saveAndFlush(new WorkerRegistryRecord(
                foreignWorkerId, foreignHostname, Instant.now().minus(Duration.ofMinutes(5)), null));
        outboxEventRepository.saveAndFlush(rowWithWorker("evt-foreign", foreignWorkerId, EventState.PROCESSING));

        new CompensationStartupRecovery(
                fixedGenerator(myWorkerId, myHostname), workerRegistryRepository, outboxEventService);
        CompensationStartupRecovery recovery2 = new CompensationStartupRecovery(
                fixedGenerator(myWorkerId, myHostname), workerRegistryRepository, outboxEventService);
        inTx(recovery2::onStart);

        // host-A 启动不应回放 host-B 名下的 PROCESSING
        OutboxEvent foreign = outboxEventRepository.findByEventId("evt-foreign");
        assertThat(foreign.getState()).isEqualTo(EventState.PROCESSING);
        assertThat(foreign.getWorkerId()).isEqualTo(foreignWorkerId);

        // host-B 的 worker_registry 行也未被触碰
        WorkerRegistryRecord foreignRow = workerRegistryRepository.findById(foreignWorkerId).orElseThrow();
        assertThat(foreignRow.getExitedAt()).isNull();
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
        row.setEventType(com.orion.core.outbox.OutboxEventEntity.EventType.INTEGRATION);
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
