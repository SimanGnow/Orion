package com.orion.it.outbox;

import com.orion.core.outbox.OutboxEventEntity.EventState;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.outbox.jpa.service.JpaOutboxEventService;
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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P0-9 并发集成测试：在真实 MySQL 上验证多实例/多线程同时 claim 的排他性。
 * <p>
 * 覆盖 09-execution-plan.md §P0-9 的「多实例 claim」场景，
 * 补全 {@link OutboxStateMachineIT} 与 {@link OutboxLeaseRecoveryIT}
 * 中缺少的<b>真正并发竞争</b>验证（MySQL 行锁级别的排他性）。
 * <p>
 * 验证项：
 * <ol>
 *   <li>N 个线程同时 claim 同一 INIT 行 → 仅 1 个成功</li>
 *   <li>N 个线程同时 claim 不同 INIT 行 → 全部成功</li>
 *   <li>非持有线程无法 markSucceed / markFailed</li>
 *   <li>并发 claim + markSucceed 循环：每个事件仅被处理一次</li>
 * </ol>
 */
@SpringBootTest(classes = OutboxConcurrencyIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class OutboxConcurrencyIT {

    private static final int CONCURRENCY = 8;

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
    private OutboxEventRepository repository;

    @AfterEach
    void cleanup() {
        repository.deleteAll();
    }

    /**
     * 验收 #1：N 个线程同时 claim 同一 INIT 行 → 仅 1 个成功。
     * <p>
     * 使用 {@link CountDownLatch} 栅栏确保所有线程同时发起 claim，
     * 依赖 MySQL 行锁（{@code UPDATE ... WHERE eventId = ? AND channel = ? AND state IN (INIT, FAILED)}）
     * 保证仅一个线程得到 affectedRows=1。
     */
    @Test
    void concurrentClaimOnSameEventExactlyOneWinner() throws Exception {
        String eventId = "evt-race-" + UUID.randomUUID();
        OutboxDeliveryKey key = localKey(eventId);
        repository.saveAndFlush(OutboxRowFixtures.initRow(key));

        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(CONCURRENCY);
        List<Boolean> results = Collections.synchronizedList(new ArrayList<>());
        List<Future<?>> futures = new ArrayList<>();

        ExecutorService executor = Executors.newFixedThreadPool(CONCURRENCY);
        try {
            for (int i = 0; i < CONCURRENCY; i++) {
                final String workerId = "worker-" + i;
                futures.add(executor.submit(() -> {
                    try {
                        startLatch.await();
                        boolean claimed = service.claim(key, workerId);
                        results.add(claimed);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } finally {
                        doneLatch.countDown();
                    }
                }));
            }

            // 同时起跑
            startLatch.countDown();
            assertThat(doneLatch.await(10, TimeUnit.SECONDS))
                    .as("所有线程应在超时前完成").isTrue();

            // 逐个 get() 传播线程异常（避免 claim() 抛 RuntimeException 被 Future 吞掉）
            for (Future<?> f : futures) {
                f.get();
            }
            assertThat(results).as("每个线程必须写入一个 claim 结果").hasSize(CONCURRENCY);

            long winners = results.stream().filter(Boolean::booleanValue).count();
            assertThat(winners).as("仅 1 个线程应 claim 成功").isEqualTo(1);

            // 验证最终状态
            OutboxEvent row = repository.findByEventIdAndChannel(key.eventId(), key.channel());
            assertThat(row.getState()).isEqualTo(EventState.PROCESSING);
            assertThat(row.getWorkerId()).as("worker_id 应对应获胜线程").isNotNull();
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentClaimOnSiblingChannelsSucceedsForBothDeliveries() throws Exception {
        String eventId = "evt-sibling-" + UUID.randomUUID();
        OutboxDeliveryKey localKey = new OutboxDeliveryKey(eventId, Channel.LOCAL);
        OutboxDeliveryKey distributedKey = new OutboxDeliveryKey(eventId, Channel.DISTRIBUTED);
        repository.saveAndFlush(OutboxRowFixtures.initRow(localKey));
        repository.saveAndFlush(OutboxRowFixtures.initRow(distributedKey));

        CountDownLatch startLatch = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> localClaim = executor.submit(() -> {
                startLatch.await();
                return service.claim(localKey, "worker-local");
            });
            Future<Boolean> distributedClaim = executor.submit(() -> {
                startLatch.await();
                return service.claim(distributedKey, "worker-distributed");
            });

            startLatch.countDown();

            assertThat(localClaim.get(10, TimeUnit.SECONDS)).isTrue();
            assertThat(distributedClaim.get(10, TimeUnit.SECONDS)).isTrue();
            assertThat(repository.findByEventIdAndChannel(eventId, Channel.LOCAL).getWorkerId())
                    .isEqualTo("worker-local");
            assertThat(repository.findByEventIdAndChannel(eventId, Channel.DISTRIBUTED).getWorkerId())
                    .isEqualTo("worker-distributed");
        } finally {
            executor.shutdownNow();
        }
    }

    /**
     * 验收 #2：N 个线程同时 claim 不同 INIT 行 → 全部成功。
     * <p>
     * 确保并发 claim 不会因为行锁竞争导致误判（不同行之间无锁冲突）。
     */
    @Test
    void concurrentClaimOnDifferentEventsAllSucceed() throws Exception {
        int count = CONCURRENCY;
        List<String> eventIds = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String eventId = "evt-distinct-" + i + "-" + UUID.randomUUID();
            eventIds.add(eventId);
            repository.saveAndFlush(OutboxRowFixtures.initRow(localKey(eventId)));
        }

        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(count);
        AtomicInteger successCount = new AtomicInteger(0);
        List<Future<?>> futures = new ArrayList<>();

        ExecutorService executor = Executors.newFixedThreadPool(count);
        try {
            for (int i = 0; i < count; i++) {
                final String eventId = eventIds.get(i);
                final String workerId = "worker-" + i;
                futures.add(executor.submit(() -> {
                    try {
                        startLatch.await();
                        boolean claimed = service.claim(localKey(eventId), workerId);
                        if (claimed) {
                            successCount.incrementAndGet();
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } finally {
                        doneLatch.countDown();
                    }
                }));
            }

            startLatch.countDown();
            assertThat(doneLatch.await(10, TimeUnit.SECONDS))
                    .as("所有线程应在超时前完成").isTrue();

            for (Future<?> f : futures) {
                f.get();
            }

            assertThat(successCount.get()).as("所有不同行的 claim 应全部成功").isEqualTo(count);

            // 验证每行状态
            for (int i = 0; i < count; i++) {
                OutboxEvent row = repository.findByEventIdAndChannel(eventIds.get(i), Channel.LOCAL);
                assertThat(row.getState()).isEqualTo(EventState.PROCESSING);
                assertThat(row.getWorkerId()).isEqualTo("worker-" + i);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    /**
     * 验收 #3：非持有线程无法 markSucceed / markFailed。
     * <p>
     * Worker A claim 后，Worker B 尝试 markSucceed 或 markFailed
     * 应返回 false（SQL WHERE 条件包含 worker_id 匹配检查）。
     */
    @Test
    void nonOwningWorkerCannotMutateClaimedRow() {
        String eventId = "evt-ownership-" + UUID.randomUUID();
        OutboxDeliveryKey key = localKey(eventId);
        repository.saveAndFlush(OutboxRowFixtures.initRow(key));

        assertThat(service.claim(key, "worker-A")).isTrue();

        assertThat(service.markSucceed(key, "worker-B"))
                .as("非持有线程不应能 markSucceed").isFalse();
        assertThat(service.markFailed(key, "worker-B", "not my row"))
                .as("非持有线程不应能 markFailed").isFalse();

        // 状态应仍为 PROCESSING，worker_id 不变
        OutboxEvent row = repository.findByEventIdAndChannel(key.eventId(), key.channel());
        assertThat(row.getState()).isEqualTo(EventState.PROCESSING);
        assertThat(row.getWorkerId()).isEqualTo("worker-A");
    }

    /**
     * 验收 #4：并发 claim + markSucceed 循环——每个事件仅被处理一次。
     * <p>
     * 模拟补偿调度场景：多个 worker 同时对一批 INIT/FAILED 事件执行
     * claim → markSucceed 循环。每个 worker 以随机顺序扫描事件列表，
     * 避免所有 worker 在同一时刻争用同一行导致的活锁。
     * <p>
     * 不使用 CountDownLatch 栅栏——真实补偿调度中各 worker 的启动时间
     * 自然错开。验证最终无重复成功。
     */
    @Test
    void concurrentClaimAndSucceedPerEventProcessedExactlyOnce() throws Exception {
        int totalEvents = 20;
        int workers = 4;
        List<String> eventIds = new ArrayList<>();
        for (int i = 0; i < totalEvents; i++) {
            String eventId = "evt-batch-" + i + "-" + UUID.randomUUID();
            eventIds.add(eventId);
            repository.saveAndFlush(OutboxRowFixtures.initRow(localKey(eventId)));
        }

        CountDownLatch doneLatch = new CountDownLatch(workers);
        AtomicInteger totalSucceeded = new AtomicInteger(0);
        List<Future<?>> futures = new ArrayList<>();

        ExecutorService executor = Executors.newFixedThreadPool(workers);
        try {
            for (int w = 0; w < workers; w++) {
                final String workerId = "batch-worker-" + w;
                // 每个 worker 以随机顺序扫描，避免全部同时对同一行发起 claim
                final List<String> shuffledIds = new ArrayList<>(eventIds);
                Collections.shuffle(shuffledIds);

                futures.add(executor.submit(() -> {
                    try {
                        int succeeded = 0;
                        for (String eventId : shuffledIds) {
                            OutboxDeliveryKey key = localKey(eventId);
                            if (service.claim(key, workerId)) {
                                if (service.markSucceed(key, workerId)) {
                                    succeeded++;
                                }
                            }
                        }
                        totalSucceeded.addAndGet(succeeded);
                    } finally {
                        doneLatch.countDown();
                    }
                }));
            }

            assertThat(doneLatch.await(30, TimeUnit.SECONDS))
                    .as("所有 worker 应在超时前完成").isTrue();

            for (Future<?> f : futures) {
                f.get();
            }

            // 每个事件仅被处理一次
            assertThat(totalSucceeded.get()).as("成功处理数应等于总事件数").isEqualTo(totalEvents);

            long succeedCount = eventIds.stream()
                    .map(eventId -> repository.findByEventIdAndChannel(eventId, Channel.LOCAL))
                    .filter(r -> r.getState() == EventState.SUCCEED)
                    .count();
            assertThat(succeedCount).as("SUCCEED 状态数应与总事件数一致").isEqualTo(totalEvents);
        } finally {
            executor.shutdownNow();
        }
    }

    /**
     * P2-9 ③：携带 P2-4/P2-6 新元数据列（event_type / schema_version / stream_id / sequence_no）的行
     * 并发 claim 仍仅一个获胜，且新列在 claim / markSucceed 状态推进中<b>原样保留</b>——claim/markSucceed 的
     * 条件 UPDATE 只动 state / worker_id / lease，不触碰元数据列（验证 P2-4/P2-6 元数据不影响 worker_id 排他抢占）。
     */
    @Test
    void concurrentClaimPreservesNewMetadataColumns() throws Exception {
        String eventId = "evt-meta-race-" + UUID.randomUUID();
        String streamId = "agg-" + eventId;
        OutboxDeliveryKey key = localKey(eventId);
        OutboxEvent seed = OutboxRowFixtures.initRow(key);
        seed.setEventTypeName("order.created");
        seed.setSchemaVersion(2);
        seed.setStreamId(streamId);
        seed.setSequenceNo(0L);
        repository.saveAndFlush(seed);

        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(CONCURRENCY);
        AtomicInteger winners = new AtomicInteger(0);
        AtomicReference<String> winnerWorker = new AtomicReference<>();
        List<Future<?>> futures = new ArrayList<>();

        ExecutorService executor = Executors.newFixedThreadPool(CONCURRENCY);
        try {
            for (int i = 0; i < CONCURRENCY; i++) {
                final String workerId = "meta-worker-" + i;
                futures.add(executor.submit(() -> {
                    try {
                        startLatch.await();
                        if (service.claim(key, workerId)) {
                            winners.incrementAndGet();
                            winnerWorker.set(workerId);
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } finally {
                        doneLatch.countDown();
                    }
                }));
            }

            startLatch.countDown();
            assertThat(doneLatch.await(10, TimeUnit.SECONDS)).as("所有线程应在超时前完成").isTrue();
            for (Future<?> f : futures) {
                f.get();
            }

            assertThat(winners.get()).as("新元数据列存在时仍仅 1 线程 claim 成功").isEqualTo(1);

            // claim 后新元数据列原样保留（claim 的条件 UPDATE 不触碰这些列）
            OutboxEvent claimed = repository.findByEventIdAndChannel(key.eventId(), key.channel());
            assertThat(claimed.getState()).isEqualTo(EventState.PROCESSING);
            assertThat(claimed.getWorkerId()).isEqualTo(winnerWorker.get());
            assertThat(claimed.getEventTypeName()).as("event_type 不被 claim 破坏").isEqualTo("order.created");
            assertThat(claimed.getSchemaVersion()).as("schema_version 不被 claim 破坏").isEqualTo(2);
            assertThat(claimed.getStreamId()).as("stream_id 不被 claim 破坏").isEqualTo(streamId);
            assertThat(claimed.getSequenceNo()).as("sequence_no 不被 claim 破坏").isEqualTo(0L);

            // markSucceed 推进状态后元数据仍保留
            assertThat(service.markSucceed(key, winnerWorker.get())).isTrue();
            OutboxEvent succeeded = repository.findByEventIdAndChannel(key.eventId(), key.channel());
            assertThat(succeeded.getState()).isEqualTo(EventState.SUCCEED);
            assertThat(succeeded.getEventTypeName()).isEqualTo("order.created");
            assertThat(succeeded.getSchemaVersion()).isEqualTo(2);
            assertThat(succeeded.getStreamId()).isEqualTo(streamId);
            assertThat(succeeded.getSequenceNo()).isEqualTo(0L);
        } finally {
            executor.shutdownNow();
        }
    }

    private static OutboxDeliveryKey localKey(String eventId) {
        return new OutboxDeliveryKey(eventId, Channel.LOCAL);
    }
}
