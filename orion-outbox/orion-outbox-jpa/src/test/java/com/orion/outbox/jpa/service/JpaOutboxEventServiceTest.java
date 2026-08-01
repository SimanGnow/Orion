package com.orion.outbox.jpa.service;

import com.orion.core.outbox.OutboxEventEntity.EventState;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDeliveryKey;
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
        OutboxDeliveryKey key = localKey("evt-init");
        repository.saveAndFlush(rowInState(key, EventState.INIT));

        boolean claimed = service.claim(key, "worker-A");

        assertThat(claimed).isTrue();
        OutboxEvent updated = repository.findByEventIdAndChannel(key.eventId(), key.channel());
        assertThat(updated.getState()).isEqualTo(EventState.PROCESSING);
        assertThat(updated.getWorkerId()).isEqualTo("worker-A");
        assertThat(updated.getClaimAt()).isNotNull();
    }

    @Test
    void claimFailedRowAdvancesToProcessing() {
        OutboxDeliveryKey key = localKey("evt-failed");
        repository.saveAndFlush(rowInState(key, EventState.FAILED));

        boolean claimed = service.claim(key, "worker-A");

        assertThat(claimed).isTrue();
        assertThat(repository.findByEventIdAndChannel(key.eventId(), key.channel()).getState())
                .isEqualTo(EventState.PROCESSING);
    }

    @Test
    void claimAlreadyProcessingRowReturnsFalse() {
        OutboxDeliveryKey key = localKey("evt-proc");
        OutboxEvent row = rowInState(key, EventState.PROCESSING);
        row.setWorkerId("worker-X");
        row.setClaimAt(Instant.now());
        repository.saveAndFlush(row);

        boolean claimed = service.claim(key, "worker-Y");

        assertThat(claimed).isFalse();
        OutboxEvent updated = repository.findByEventIdAndChannel(key.eventId(), key.channel());
        assertThat(updated.getWorkerId()).isEqualTo("worker-X");
    }

    @Test
    void claimSucceedRowReturnsFalse() {
        OutboxDeliveryKey key = localKey("evt-succ");
        repository.saveAndFlush(rowInState(key, EventState.SUCCEED));

        boolean claimed = service.claim(key, "worker-A");

        assertThat(claimed).isFalse();
        assertThat(repository.findByEventIdAndChannel(key.eventId(), key.channel()).getState())
                .isEqualTo(EventState.SUCCEED);
    }

    @Test
    void claimMissingEventReturnsFalse() {
        assertThat(service.claim(localKey("evt-missing"), "worker-A")).isFalse();
    }

    // ---------- markSucceed ----------

    @Test
    void markSucceedByClaimOwnerAdvancesToSucceed() {
        OutboxDeliveryKey key = localKey("evt-1");
        repository.saveAndFlush(rowInState(key, EventState.INIT));
        service.claim(key, "worker-A");

        boolean ok = service.markSucceed(key, "worker-A");

        assertThat(ok).isTrue();
        OutboxEvent updated = repository.findByEventIdAndChannel(key.eventId(), key.channel());
        assertThat(updated.getState()).isEqualTo(EventState.SUCCEED);
        assertThat(updated.getProcessedAt()).isNotNull();
    }

    @Test
    void markSucceedByDifferentWorkerReturnsFalse() {
        OutboxDeliveryKey key = localKey("evt-2");
        repository.saveAndFlush(rowInState(key, EventState.INIT));
        service.claim(key, "worker-A");

        boolean ok = service.markSucceed(key, "worker-B");

        assertThat(ok).isFalse();
        assertThat(repository.findByEventIdAndChannel(key.eventId(), key.channel()).getState())
                .isEqualTo(EventState.PROCESSING);
    }

    @Test
    void markSucceedWithoutClaimReturnsFalse() {
        OutboxDeliveryKey key = localKey("evt-3");
        repository.saveAndFlush(rowInState(key, EventState.INIT));

        boolean ok = service.markSucceed(key, "worker-A");

        assertThat(ok).isFalse();
        assertThat(repository.findByEventIdAndChannel(key.eventId(), key.channel()).getState())
                .isEqualTo(EventState.INIT);
    }

    // ---------- markFailed ----------

    @Test
    void markFailedByClaimOwnerAdvancesToFailed() {
        OutboxDeliveryKey key = localKey("evt-f1");
        repository.saveAndFlush(rowInState(key, EventState.INIT));
        service.claim(key, "worker-A");

        boolean ok = service.markFailed(key, "worker-A", "boom");

        assertThat(ok).isTrue();
        OutboxEvent updated = repository.findByEventIdAndChannel(key.eventId(), key.channel());
        assertThat(updated.getState()).isEqualTo(EventState.FAILED);
        assertThat(updated.getErrorMessage()).isEqualTo("boom");
    }

    @Test
    void markFailedByDifferentWorkerReturnsFalse() {
        OutboxDeliveryKey key = localKey("evt-f2");
        repository.saveAndFlush(rowInState(key, EventState.INIT));
        service.claim(key, "worker-A");

        boolean ok = service.markFailed(key, "worker-B", "boom");

        assertThat(ok).isFalse();
        assertThat(repository.findByEventIdAndChannel(key.eventId(), key.channel()).getState())
                .isEqualTo(EventState.PROCESSING);
    }

    @Test
    void markFailedTruncatesLongErrorMessageTo500Chars() {
        OutboxDeliveryKey key = localKey("evt-f3");
        repository.saveAndFlush(rowInState(key, EventState.INIT));
        service.claim(key, "worker-A");
        String longMsg = "x".repeat(800);

        service.markFailed(key, "worker-A", longMsg);

        OutboxEvent updated = repository.findByEventIdAndChannel(key.eventId(), key.channel());
        assertThat(updated.getErrorMessage()).hasSize(500);
    }

    @Test
    void stateTransitionsAreScopedToOneDeliveryKeyAndParkedRowsCannotRetry() {
        OutboxDeliveryKey localKey = key("evt-per-channel", Channel.LOCAL);
        OutboxDeliveryKey distributedKey = key("evt-per-channel", Channel.DISTRIBUTED);
        repository.saveAndFlush(rowInState(localKey, EventState.INIT));
        repository.saveAndFlush(rowInState(distributedKey, EventState.INIT));

        assertThat(service.claim(localKey, "worker-A")).isTrue();
        assertThat(repository.findByEventIdAndChannel(localKey.eventId(), Channel.LOCAL).getState())
                .isEqualTo(EventState.PROCESSING);
        assertThat(repository.findByEventIdAndChannel(distributedKey.eventId(), Channel.DISTRIBUTED).getState())
                .isEqualTo(EventState.INIT);
        assertThat(service.markSucceed(distributedKey, "worker-A")).isFalse();
        assertThat(service.markSucceed(localKey, "worker-B")).isFalse();
        assertThat(service.markSucceed(localKey, "worker-A")).isTrue();

        assertThat(repository.findByEventIdAndChannel(localKey.eventId(), Channel.LOCAL).getState())
                .isEqualTo(EventState.SUCCEED);
        assertThat(repository.findByEventIdAndChannel(distributedKey.eventId(), Channel.DISTRIBUTED).getState())
                .isEqualTo(EventState.INIT);

        assertThat(service.claim(distributedKey, "worker-A")).isTrue();
        assertThat(service.markParked(distributedKey, "worker-A", "transport target mismatch")).isTrue();

        OutboxEvent parked = repository.findByEventIdAndChannel(distributedKey.eventId(), Channel.DISTRIBUTED);
        assertThat(parked.getState()).isEqualTo(EventState.PARKED);
        assertThat(parked.prepareForRetry()).isFalse();
    }

    // ---------- recoverStaleProcessing ----------

    @Test
    void recoverStaleProcessingTransitionsAllOwnedRowsToFailed() {
        OutboxDeliveryKey firstKey = localKey("evt-r1");
        OutboxDeliveryKey secondKey = localKey("evt-r2");
        OutboxDeliveryKey thirdKey = localKey("evt-r3");
        repository.saveAndFlush(rowInState(firstKey, EventState.INIT));
        repository.saveAndFlush(rowInState(secondKey, EventState.INIT));
        repository.saveAndFlush(rowInState(thirdKey, EventState.INIT));
        service.claim(firstKey, "worker-A");
        service.claim(secondKey, "worker-A");
        service.claim(thirdKey, "worker-B");

        int affected = service.recoverStaleProcessing("worker-A");

        assertThat(affected).isEqualTo(2);
        assertThat(repository.findByEventIdAndChannel(firstKey.eventId(), firstKey.channel()).getState())
                .isEqualTo(EventState.FAILED);
        assertThat(repository.findByEventIdAndChannel(secondKey.eventId(), secondKey.channel()).getState())
                .isEqualTo(EventState.FAILED);
        assertThat(repository.findByEventIdAndChannel(thirdKey.eventId(), thirdKey.channel()).getState())
                .isEqualTo(EventState.PROCESSING);
    }

    @Test
    void recoverStaleProcessingClearsWorkerIdAndClaimAtFields() {
        OutboxDeliveryKey key = localKey("evt-clear");
        repository.saveAndFlush(rowInState(key, EventState.INIT));
        service.claim(key, "worker-A");

        OutboxEvent afterClaim = repository.findByEventIdAndChannel(key.eventId(), key.channel());
        assertThat(afterClaim.getWorkerId()).isEqualTo("worker-A");
        assertThat(afterClaim.getClaimAt()).isNotNull();

        service.recoverStaleProcessing("worker-A");

        OutboxEvent afterRecover = repository.findByEventIdAndChannel(key.eventId(), key.channel());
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
        OutboxDeliveryKey key = localKey("evt-happy");
        repository.saveAndFlush(rowInState(key, EventState.INIT));

        assertThat(repository.findByEventIdAndChannel(key.eventId(), key.channel()).getState()).isEqualTo(EventState.INIT);
        assertThat(service.claim(key, "worker-A")).isTrue();
        assertThat(repository.findByEventIdAndChannel(key.eventId(), key.channel()).getState()).isEqualTo(EventState.PROCESSING);
        assertThat(service.markSucceed(key, "worker-A")).isTrue();
        assertThat(repository.findByEventIdAndChannel(key.eventId(), key.channel()).getState()).isEqualTo(EventState.SUCCEED);
    }

    @Test
    void claimAndMarkSucceedMaintainUpdatedAt() throws Exception {
        OutboxDeliveryKey key = localKey("evt-ts");
        repository.saveAndFlush(rowInState(key, EventState.INIT));
        OutboxEvent original = repository.findByEventIdAndChannel(key.eventId(), key.channel());
        Instant initialUpdatedAt = original.getUpdatedAt();
        assertThat(initialUpdatedAt).as("@CreationTimestamp 应已设置").isNotNull();

        Thread.sleep(10); // 确保后续 NOW 严格大于
        service.claim(key, "worker-A");
        Instant afterClaimUpdatedAt = repository.findByEventIdAndChannel(key.eventId(), key.channel()).getUpdatedAt();

        Thread.sleep(10);
        service.markSucceed(key, "worker-A");
        Instant afterSucceedUpdatedAt = repository.findByEventIdAndChannel(key.eventId(), key.channel()).getUpdatedAt();

        assertThat(afterClaimUpdatedAt).as("claim 应刷新 updated_at").isAfter(initialUpdatedAt);
        assertThat(afterSucceedUpdatedAt).as("markSucceed 应再次刷新 updated_at").isAfterOrEqualTo(afterClaimUpdatedAt);
    }

    // ---------- 并发抢占 ----------

    @Test
    void concurrentClaimOfSameRowExactlyOneWinner() throws Exception {
        OutboxDeliveryKey key = localKey("evt-race");
        repository.saveAndFlush(rowInState(key, EventState.INIT));

        CountDownLatch startGate = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger();
        ExecutorService executor = Executors.newFixedThreadPool(2);

        Callable<Boolean> claimTask = () -> {
            String me = "worker-" + Thread.currentThread().getName();
            startGate.await();
            boolean ok = service.claim(key, me);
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

        OutboxEvent finalRow = repository.findByEventIdAndChannel(key.eventId(), key.channel());
        assertThat(finalRow.getState()).isEqualTo(EventState.PROCESSING);
        assertThat(finalRow.getWorkerId()).startsWith("worker-");
    }

    // ---------- P0-4: lease-aware claim ----------

    @Test
    void leaseAwareClaimStealsProcessingWhenLeaseExpired() throws Exception {
        OutboxDeliveryKey key = localKey("evt-stolen");
        repository.saveAndFlush(rowInState(key, EventState.INIT));
        service.claim(key, "worker-A");
        Instant claimedAt = repository.findByEventIdAndChannel(key.eventId(), key.channel()).getClaimAt();

        // 等一小段时间，让 leaseExpiredBefore = claimedAt + 1ms 严格大于 claimedAt
        Thread.sleep(10);
        Instant leaseExpiredBefore = claimedAt.plusMillis(1);

        boolean stolen = service.claim(key, "worker-B", leaseExpiredBefore);

        assertThat(stolen).as("lease 过期允许其他 worker 抢回").isTrue();
        OutboxEvent row = repository.findByEventIdAndChannel(key.eventId(), key.channel());
        assertThat(row.getWorkerId()).isEqualTo("worker-B");
        assertThat(row.getClaimAt()).isAfter(claimedAt);
    }

    @Test
    void leaseAwareClaimDoesNotStealProcessingWithinLease() {
        OutboxDeliveryKey key = localKey("evt-active");
        repository.saveAndFlush(rowInState(key, EventState.INIT));
        service.claim(key, "worker-A");

        Instant leaseExpiredBefore = Instant.now().minus(Duration.ofHours(1));

        boolean stolen = service.claim(key, "worker-B", leaseExpiredBefore);

        assertThat(stolen).as("lease 未过期不被抢").isFalse();
        OutboxEvent row = repository.findByEventIdAndChannel(key.eventId(), key.channel());
        assertThat(row.getWorkerId()).isEqualTo("worker-A");
    }

    @Test
    void leaseAwareClaimStillClaimsInitRow() {
        OutboxDeliveryKey key = localKey("evt-fresh");
        repository.saveAndFlush(rowInState(key, EventState.INIT));
        Instant leaseExpiredBefore = Instant.now().minus(Duration.ofMinutes(1));

        boolean claimed = service.claim(key, "worker-A", leaseExpiredBefore);

        assertThat(claimed).isTrue();
        assertThat(repository.findByEventIdAndChannel(key.eventId(), key.channel()).getState())
                .isEqualTo(EventState.PROCESSING);
    }

    // ---------- helpers ----------

    private static OutboxEvent rowInState(OutboxDeliveryKey key, EventState state) {
        OutboxEvent row = new OutboxEvent();
        row.setEventId(key.eventId());
        row.setEventClass("com.orion.test.FakeEvent");
        row.setEventData("{}");
        row.setEventKind(key.channel() == Channel.DISTRIBUTED
                ? com.orion.core.outbox.OutboxEventEntity.EventType.INTEGRATION
                : com.orion.core.outbox.OutboxEventEntity.EventType.DOMAIN);
        row.setChannel(key.channel());
        row.setState(state);
        row.setRetryCount(0);
        row.setMaxRetries(3);
        return row;
    }

    private static OutboxDeliveryKey key(String eventId, Channel channel) {
        return new OutboxDeliveryKey(eventId, channel);
    }

    private static OutboxDeliveryKey localKey(String eventId) {
        return key(eventId, Channel.LOCAL);
    }
}
