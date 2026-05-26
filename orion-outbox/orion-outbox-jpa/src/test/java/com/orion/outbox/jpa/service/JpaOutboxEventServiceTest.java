package com.orion.outbox.jpa.service;

import com.orion.core.outbox.OutboxEventEntity.EventState;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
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
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link JpaOutboxEventService} 状态机 + 并发抢占测试。
 * <p>
 * 使用 H2 内存数据库（READ_COMMITTED + 行锁），覆盖：
 * <ul>
 *   <li>claim：INIT/FAILED 抢占成功；PROCESSING/SUCCEED 拒绝</li>
 *   <li>markSucceed / markFailed：仅 worker 持有者推进成功</li>
 *   <li>recoverStaleProcessing：worker 名下 PROCESSING 批量转 FAILED</li>
 *   <li>并发：两线程同时 claim 同一行，仅 1 个返回 true</li>
 * </ul>
 */
@SpringBootTest(classes = JpaOutboxEventServiceTest.TestApplication.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:outbox-svc-test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect"
})
class JpaOutboxEventServiceTest {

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
    private OutboxEventRepository repository;

    @AfterEach
    void cleanup() {
        repository.deleteAll();
    }

    // ---------- claim ----------

    @Test
    void claimInitRowAdvancesToProcessing() {
        repository.saveAndFlush(rowInState("evt-init", EventState.INIT));

        boolean claimed = service.claim("evt-init", "worker-A");

        assertThat(claimed).isTrue();
        OutboxEvent updated = repository.findByEventId("evt-init");
        assertThat(updated.getState()).isEqualTo(EventState.PROCESSING);
        assertThat(updated.getWorkerId()).isEqualTo("worker-A");
        assertThat(updated.getClaimAt()).isNotNull();
    }

    @Test
    void claimFailedRowAdvancesToProcessing() {
        repository.saveAndFlush(rowInState("evt-failed", EventState.FAILED));

        boolean claimed = service.claim("evt-failed", "worker-A");

        assertThat(claimed).isTrue();
        assertThat(repository.findByEventId("evt-failed").getState()).isEqualTo(EventState.PROCESSING);
    }

    @Test
    void claimAlreadyProcessingRowReturnsFalse() {
        OutboxEvent row = rowInState("evt-proc", EventState.PROCESSING);
        row.setWorkerId("worker-X");
        row.setClaimAt(Instant.now());
        repository.saveAndFlush(row);

        boolean claimed = service.claim("evt-proc", "worker-Y");

        assertThat(claimed).isFalse();
        OutboxEvent updated = repository.findByEventId("evt-proc");
        assertThat(updated.getWorkerId()).isEqualTo("worker-X");
    }

    @Test
    void claimSucceedRowReturnsFalse() {
        repository.saveAndFlush(rowInState("evt-succ", EventState.SUCCEED));

        boolean claimed = service.claim("evt-succ", "worker-A");

        assertThat(claimed).isFalse();
        assertThat(repository.findByEventId("evt-succ").getState()).isEqualTo(EventState.SUCCEED);
    }

    @Test
    void claimMissingEventReturnsFalse() {
        assertThat(service.claim("evt-missing", "worker-A")).isFalse();
    }

    // ---------- markSucceed ----------

    @Test
    void markSucceedByClaimOwnerAdvancesToSucceed() {
        repository.saveAndFlush(rowInState("evt-1", EventState.INIT));
        service.claim("evt-1", "worker-A");

        boolean ok = service.markSucceed("evt-1", "worker-A");

        assertThat(ok).isTrue();
        OutboxEvent updated = repository.findByEventId("evt-1");
        assertThat(updated.getState()).isEqualTo(EventState.SUCCEED);
        assertThat(updated.getProcessedAt()).isNotNull();
    }

    @Test
    void markSucceedByDifferentWorkerReturnsFalse() {
        repository.saveAndFlush(rowInState("evt-2", EventState.INIT));
        service.claim("evt-2", "worker-A");

        boolean ok = service.markSucceed("evt-2", "worker-B");

        assertThat(ok).isFalse();
        assertThat(repository.findByEventId("evt-2").getState()).isEqualTo(EventState.PROCESSING);
    }

    @Test
    void markSucceedWithoutClaimReturnsFalse() {
        repository.saveAndFlush(rowInState("evt-3", EventState.INIT));

        boolean ok = service.markSucceed("evt-3", "worker-A");

        assertThat(ok).isFalse();
        assertThat(repository.findByEventId("evt-3").getState()).isEqualTo(EventState.INIT);
    }

    // ---------- markFailed ----------

    @Test
    void markFailedByClaimOwnerAdvancesToFailed() {
        repository.saveAndFlush(rowInState("evt-f1", EventState.INIT));
        service.claim("evt-f1", "worker-A");

        boolean ok = service.markFailed("evt-f1", "worker-A", "boom");

        assertThat(ok).isTrue();
        OutboxEvent updated = repository.findByEventId("evt-f1");
        assertThat(updated.getState()).isEqualTo(EventState.FAILED);
        assertThat(updated.getErrorMessage()).isEqualTo("boom");
    }

    @Test
    void markFailedByDifferentWorkerReturnsFalse() {
        repository.saveAndFlush(rowInState("evt-f2", EventState.INIT));
        service.claim("evt-f2", "worker-A");

        boolean ok = service.markFailed("evt-f2", "worker-B", "boom");

        assertThat(ok).isFalse();
        assertThat(repository.findByEventId("evt-f2").getState()).isEqualTo(EventState.PROCESSING);
    }

    @Test
    void markFailedTruncatesLongErrorMessageTo500Chars() {
        repository.saveAndFlush(rowInState("evt-f3", EventState.INIT));
        service.claim("evt-f3", "worker-A");
        String longMsg = "x".repeat(800);

        service.markFailed("evt-f3", "worker-A", longMsg);

        OutboxEvent updated = repository.findByEventId("evt-f3");
        assertThat(updated.getErrorMessage()).hasSize(500);
    }

    // ---------- recoverStaleProcessing ----------

    @Test
    void recoverStaleProcessingTransitionsAllOwnedRowsToFailed() {
        repository.saveAndFlush(rowInState("evt-r1", EventState.INIT));
        repository.saveAndFlush(rowInState("evt-r2", EventState.INIT));
        repository.saveAndFlush(rowInState("evt-r3", EventState.INIT));
        service.claim("evt-r1", "worker-A");
        service.claim("evt-r2", "worker-A");
        service.claim("evt-r3", "worker-B");

        int affected = service.recoverStaleProcessing("worker-A");

        assertThat(affected).isEqualTo(2);
        assertThat(repository.findByEventId("evt-r1").getState()).isEqualTo(EventState.FAILED);
        assertThat(repository.findByEventId("evt-r2").getState()).isEqualTo(EventState.FAILED);
        assertThat(repository.findByEventId("evt-r3").getState()).isEqualTo(EventState.PROCESSING);
    }

    @Test
    void recoverStaleProcessingClearsWorkerIdAndClaimAtFields() {
        repository.saveAndFlush(rowInState("evt-clear", EventState.INIT));
        service.claim("evt-clear", "worker-A");

        OutboxEvent afterClaim = repository.findByEventId("evt-clear");
        assertThat(afterClaim.getWorkerId()).isEqualTo("worker-A");
        assertThat(afterClaim.getClaimAt()).isNotNull();

        service.recoverStaleProcessing("worker-A");

        OutboxEvent afterRecover = repository.findByEventId("evt-clear");
        assertThat(afterRecover.getWorkerId()).as("recover 后 worker_id 应清空").isNull();
        assertThat(afterRecover.getClaimAt()).as("recover 后 claim_at 应清空").isNull();
        assertThat(afterRecover.getErrorMessage()).contains("stale processing recovered");
    }

    @Test
    void recoverStaleProcessingWithNoMatchingRowsReturnsZero() {
        assertThat(service.recoverStaleProcessing("worker-none")).isZero();
    }

    // ---------- 端到端状态链 ----------

    @Test
    void initToProcessingToSucceedHappyPath() {
        repository.saveAndFlush(rowInState("evt-happy", EventState.INIT));

        assertThat(repository.findByEventId("evt-happy").getState()).isEqualTo(EventState.INIT);
        assertThat(service.claim("evt-happy", "worker-A")).isTrue();
        assertThat(repository.findByEventId("evt-happy").getState()).isEqualTo(EventState.PROCESSING);
        assertThat(service.markSucceed("evt-happy", "worker-A")).isTrue();
        assertThat(repository.findByEventId("evt-happy").getState()).isEqualTo(EventState.SUCCEED);
    }

    @Test
    void claimAndMarkSucceedMaintainUpdatedAt() throws Exception {
        repository.saveAndFlush(rowInState("evt-ts", EventState.INIT));
        OutboxEvent original = repository.findByEventId("evt-ts");
        Instant initialUpdatedAt = original.getUpdatedAt();
        assertThat(initialUpdatedAt).as("@CreationTimestamp 应已设置").isNotNull();

        Thread.sleep(10); // 确保后续 NOW 严格大于
        service.claim("evt-ts", "worker-A");
        Instant afterClaimUpdatedAt = repository.findByEventId("evt-ts").getUpdatedAt();

        Thread.sleep(10);
        service.markSucceed("evt-ts", "worker-A");
        Instant afterSucceedUpdatedAt = repository.findByEventId("evt-ts").getUpdatedAt();

        assertThat(afterClaimUpdatedAt).as("claim 应刷新 updated_at").isAfter(initialUpdatedAt);
        assertThat(afterSucceedUpdatedAt).as("markSucceed 应再次刷新 updated_at").isAfterOrEqualTo(afterClaimUpdatedAt);
    }

    // ---------- 并发抢占 ----------

    @Test
    void concurrentClaimOfSameRowExactlyOneWinner() throws Exception {
        repository.saveAndFlush(rowInState("evt-race", EventState.INIT));

        CountDownLatch startGate = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger();
        ExecutorService executor = Executors.newFixedThreadPool(2);

        Callable<Boolean> claimTask = () -> {
            String me = "worker-" + Thread.currentThread().getName();
            startGate.await();
            boolean ok = service.claim("evt-race", me);
            if (ok) {
                successCount.incrementAndGet();
            }
            return ok;
        };

        Future<Boolean> f1 = executor.submit(claimTask);
        Future<Boolean> f2 = executor.submit(claimTask);

        startGate.countDown();

        boolean r1 = f1.get(5, TimeUnit.SECONDS);
        boolean r2 = f2.get(5, TimeUnit.SECONDS);
        executor.shutdown();

        assertThat(r1 ^ r2).as("恰好一个线程返回 true").isTrue();
        assertThat(successCount.get()).isEqualTo(1);

        OutboxEvent finalRow = repository.findByEventId("evt-race");
        assertThat(finalRow.getState()).isEqualTo(EventState.PROCESSING);
        assertThat(finalRow.getWorkerId()).startsWith("worker-");
    }

    // ---------- P0-4: lease-aware claim ----------

    @Test
    void leaseAwareClaimStealsProcessingWhenLeaseExpired() throws Exception {
        repository.saveAndFlush(rowInState("evt-stolen", EventState.INIT));
        service.claim("evt-stolen", "worker-A");
        Instant claimedAt = repository.findByEventId("evt-stolen").getClaimAt();

        // 等一小段时间，让 leaseExpiredBefore = claimedAt + 1ms 严格大于 claimedAt
        Thread.sleep(10);
        Instant leaseExpiredBefore = claimedAt.plusMillis(1);

        boolean stolen = service.claim("evt-stolen", "worker-B", leaseExpiredBefore);

        assertThat(stolen).as("lease 过期允许其他 worker 抢回").isTrue();
        OutboxEvent row = repository.findByEventId("evt-stolen");
        assertThat(row.getWorkerId()).isEqualTo("worker-B");
        assertThat(row.getClaimAt()).isAfter(claimedAt);
    }

    @Test
    void leaseAwareClaimDoesNotStealProcessingWithinLease() {
        repository.saveAndFlush(rowInState("evt-active", EventState.INIT));
        service.claim("evt-active", "worker-A");

        Instant leaseExpiredBefore = Instant.now().minus(Duration.ofHours(1));

        boolean stolen = service.claim("evt-active", "worker-B", leaseExpiredBefore);

        assertThat(stolen).as("lease 未过期不被抢").isFalse();
        OutboxEvent row = repository.findByEventId("evt-active");
        assertThat(row.getWorkerId()).isEqualTo("worker-A");
    }

    @Test
    void leaseAwareClaimStillClaimsInitRow() {
        repository.saveAndFlush(rowInState("evt-fresh", EventState.INIT));
        Instant leaseExpiredBefore = Instant.now().minus(Duration.ofMinutes(1));

        boolean claimed = service.claim("evt-fresh", "worker-A", leaseExpiredBefore);

        assertThat(claimed).isTrue();
        assertThat(repository.findByEventId("evt-fresh").getState()).isEqualTo(EventState.PROCESSING);
    }

    // ---------- helpers ----------

    private static OutboxEvent rowInState(String eventId, EventState state) {
        OutboxEvent row = new OutboxEvent();
        row.setEventId(eventId);
        row.setEventClass("com.orion.test.FakeEvent");
        row.setEventData("{}");
        row.setEventType(com.orion.core.outbox.OutboxEventEntity.EventType.INTEGRATION);
        row.setState(state);
        row.setRetryCount(0);
        row.setMaxRetries(3);
        return row;
    }
}
