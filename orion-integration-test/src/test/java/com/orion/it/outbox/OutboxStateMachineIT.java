package com.orion.it.outbox;

import com.orion.core.outbox.OutboxEventEntity.EventState;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.jpa.admin.OutboxAdmin;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.outbox.jpa.service.JpaOutboxEventService;
import com.orion.test.jpa.outbox.OutboxAssertions;
import com.orion.test.jpa.outbox.OutboxRowFixtures;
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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P0-3 集成测试：完整 outbox 状态机在真实 MySQL 上跑通。
 * <p>
 * 覆盖：
 * <ul>
 *   <li>保存 INIT 行 → claim → markSucceed 端到端链路</li>
 *   <li>claim 字段维护（worker_id / claim_at / updated_at 同步刷新）</li>
 *   <li>OutboxAdmin.recover(workerId) 卡住的 PROCESSING 恢复 + 字段清理</li>
 *   <li>OutboxAssertions DSL 在真实 MySQL 上的可用性</li>
 * </ul>
 * 与 {@code orion-outbox-jpa} 模块内的 H2 单测形成互补：
 * H2 验证状态机语义，本 IT 验证真实方言 + 索引 + 时间戳维护。
 */
@SpringBootTest(classes = OutboxStateMachineIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class OutboxStateMachineIT {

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

        @Bean
        OutboxAdmin outboxAdmin(OutboxEventService outboxEventService) {
            return new OutboxAdmin(outboxEventService);
        }
    }

    @Autowired
    private JpaOutboxEventService service;

    @Autowired
    private OutboxEventRepository repository;

    @Autowired
    private OutboxAdmin outboxAdmin;

    @AfterEach
    void cleanup() {
        repository.deleteAll();
    }

    @Test
    void initRowThroughClaimToSucceedOnRealMysql() {
        repository.saveAndFlush(OutboxRowFixtures.initRow("evt-mysql-happy"));

        boolean claimed = service.claim("evt-mysql-happy", "worker-A");
        OutboxEvent afterClaim = repository.findByEventId("evt-mysql-happy");

        boolean succeeded = service.markSucceed("evt-mysql-happy", "worker-A");
        OutboxEvent afterSucceed = repository.findByEventId("evt-mysql-happy");

        assertThat(claimed).as("claim 应返回 true").isTrue();
        assertThat(afterClaim.getState()).isEqualTo(EventState.PROCESSING);
        assertThat(afterClaim.getWorkerId()).isEqualTo("worker-A");
        assertThat(afterClaim.getClaimAt()).isNotNull();
        assertThat(afterClaim.getUpdatedAt()).isNotNull();

        assertThat(succeeded).as("markSucceed 应返回 true").isTrue();
        assertThat(afterSucceed.getState()).isEqualTo(EventState.SUCCEED);
        assertThat(afterSucceed.getProcessedAt()).isNotNull();
        assertThat(afterSucceed.getUpdatedAt()).isAfterOrEqualTo(afterClaim.getUpdatedAt());
    }

    @Test
    void outboxAssertionsDslPassesAgainstMysql() {
        repository.saveAndFlush(OutboxRowFixtures.initRow("evt-dsl"));

        service.claim("evt-dsl", "worker-A");
        service.markSucceed("evt-dsl", "worker-A");

        OutboxAssertions.against(repository)
                .assertEventually("evt-dsl")
                .reachesState(EventState.SUCCEED, OutboxAssertions.within(Duration.ofSeconds(2)));
    }

    @Test
    void outboxAdminRecoverRestoresStuckProcessingRowsAndClearsClaimFields() {
        // 模拟 worker A 抢占后崩溃，行卡在 PROCESSING
        repository.saveAndFlush(OutboxRowFixtures.initRow("evt-stuck"));
        repository.saveAndFlush(OutboxRowFixtures.initRow("evt-other"));
        service.claim("evt-stuck", "worker-crashed");
        service.claim("evt-other", "worker-alive");

        int recovered = outboxAdmin.recover("worker-crashed");

        assertThat(recovered).isEqualTo(1);
        OutboxEvent stuck = repository.findByEventId("evt-stuck");
        assertThat(stuck.getState()).isEqualTo(EventState.FAILED);
        assertThat(stuck.getWorkerId()).as("recover 后 worker_id 应清空").isNull();
        assertThat(stuck.getClaimAt()).as("recover 后 claim_at 应清空").isNull();
        assertThat(stuck.getErrorMessage()).contains("stale processing recovered");

        // 不应误伤其他 worker 的活跃行
        OutboxEvent other = repository.findByEventId("evt-other");
        assertThat(other.getState()).isEqualTo(EventState.PROCESSING);
        assertThat(other.getWorkerId()).isEqualTo("worker-alive");
    }

    @Test
    void claimByDifferentWorkerOnAlreadyClaimedRowReturnsFalse() {
        repository.saveAndFlush(OutboxRowFixtures.initRow("evt-contested"));
        assertThat(service.claim("evt-contested", "worker-A")).isTrue();

        boolean second = service.claim("evt-contested", "worker-B");

        assertThat(second).isFalse();
        OutboxEvent row = repository.findByEventId("evt-contested");
        assertThat(row.getWorkerId()).isEqualTo("worker-A");
    }
}
