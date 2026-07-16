package com.orion.it.event;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.application.annotation.Subscribe;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.core.event.integration.IntegrationHandler;
import com.orion.core.event.integration.ReceivedEventRepository;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.jpa.repository.JpaReceivedEventRepository;
import com.orion.jpa.repository.ReceivedEventJpaRepository;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
import org.awaitility.Awaitility;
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
import org.springframework.transaction.UnexpectedRollbackException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2.1-K6 D2：真实事务幂等链（真 MySQL + Spring 代理 {@link IntegrationEventHandlerInvoker}，`@Transactional` 生效）。
 *
 * <p>与 {@link ReceivedEventIdempotencyIT}（手工 `new` invoker，无代理、`@Transactional` 不生效）不同，本 IT 把 invoker
 * 声明为 `@Bean`，Spring 代理之，`consume` 的 `@Transactional` 真实激活--暴露并验证「已提交重复消息」在生产事务路径下的
 * rollback-only 缺陷及 `exists()` 预检修复。
 *
 * <p>不声称 Kafka ACK（无 Kafka error handler）；Kafka 顺序重复 ACK 由 Fidelity 场景②验证。
 *
 * <p>并发用例（{@link #concurrentDuplicateSave_loserRollbackOnlyThenRetryExistsAcks}）完全 latch/条件驱动：
 * 无固定 `Thread.sleep` 宽限。`SaveCountingRepository` 的 save-latch 硬保证「loser 的 exists 早于 winner 提交」
 * （否则 winner 提交后 loser exists=true -> 干净跳过 -> 无 URE，断言失效）；两线程经 `CompletableFuture` join；
 * 终态经 Awaitility 断言「行已提交」。
 */
@SpringBootTest(classes = ReceivedEventIdempotencyTransactionIT.TestApp.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class ReceivedEventIdempotencyTransactionIT {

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
    static class TestApp {
        @Bean
        JpaReceivedEventRepository jpaReceivedEventRepository(ReceivedEventJpaRepository jpaRepository) {
            return new JpaReceivedEventRepository(jpaRepository);
        }

        /**
         * 包装真实 repo 以在 save() 入口 countDown（并发用例的 save-latch 协调）。非并发用例不 arm latch（no-op）。
         */
        @Bean
        SaveCountingRepository receivedEventRepository(JpaReceivedEventRepository delegate) {
            return new SaveCountingRepository(delegate);
        }

        /** Proxied invoker (`@Transactional` active on consume) -- the production-faithful path. */
        @Bean
        IntegrationEventHandlerInvoker integrationEventHandlerInvoker(
                SaveCountingRepository repo, TxIdemHandler handler) {
            IntegrationEventHandlerInvoker invoker = new IntegrationEventHandlerInvoker(repo, "tx-consumer");
            invoker.registerHandler(handler);
            return invoker;
        }

        @Bean
        TxIdemHandler txIdemHandler() {
            return new TxIdemHandler();
        }
    }

    @Autowired
    private IntegrationEventHandlerInvoker invoker;

    @Autowired
    private TxIdemHandler handler;

    @Autowired
    private SaveCountingRepository repo;

    /**
     * RED（D2，spike 后正式重取）-> GREEN：已提交重复消息经真实事务 invoker 消费应正常 ACK（无
     * `UnexpectedRollbackException`），handler 仅一次。当前代码（无 `exists()` 预检）第二次 consume 的 IDENTITY
     * INSERT 冲突标记事务 rollback-only -> catch-and-return 提交抛 `UnexpectedRollbackException`（RED）。
     * GREEN：`consume` 加 `exists(payload.getId())` 预检 -> 重复消息事务内无 INSERT -> 干净提交 -> ACK。
     */
    @Test
    void duplicateConsumedViaTransactionalInvokerAcksNormallyWithoutRollbackOnly() {
        handler.reset();
        TxIdemEvent event = new TxIdemEvent();
        TxIdemEventData data = new TxIdemEventData(event);

        invoker.consume(data); // first: new event, save succeeds, handler invoked
        assertThat(handler.count.get()).as("first consume invokes handler once").isEqualTo(1);

        invoker.consume(data); // duplicate: exists pre-check hits -> ACK normal (no UnexpectedRollbackException)
        assertThat(handler.count.get())
                .as("duplicate is idempotently skipped, handler still once").isEqualTo(1);
    }

    /**
     * mismatch 子用例：envelope `eventId` != `payload.getId()` 时，预检用 `payload.getId()`（= 持久化键）
     * 仍正确幂等。防回归到 `eventData.getEventId()` 预检（不等时失效）。
     */
    @Test
    void mismatchedEnvelopeEventIdStillIdempotentViaPayloadId() {
        handler.reset();
        TxIdemEvent event = new TxIdemEvent();
        // envelope eventId 故意 != payload.getId()
        MismatchEventData data = new MismatchEventData(event, "envelope-id-!=" + event.getId());

        invoker.consume(data);
        assertThat(handler.count.get()).isEqualTo(1);

        invoker.consume(data); // duplicate -- exists(payload.getId()) 命中（非 envelope eventId）
        assertThat(handler.count.get())
                .as("mismatched envelope eventId: idempotency keyed on payload.getId(), handler still once")
                .isEqualTo(1);
    }

    /**
     * 并发子用例（事务级，非 Kafka）：两事务并发 consume 同新事件，唯一约束仲裁--winner save 成功（handler 一次），
     * loser save 冲突 -> rollback-only -> 首次 consume 抛 `UnexpectedRollbackException`；测试显式发起 loser 二次
     * consume -> `exists` 命中正常返回。不声称 Kafka ACK。
     *
     * <p>确定性协调（零固定 sleep）：
     * <ol>
     *   <li>{@code blockFirst} 持 winner 事务开（handler 内阻塞），令 loser 的 save 阻塞在 InnoDB 唯一锁。</li>
     *   <li>{@code enteredFirst} latch 确认 winner 已入 handler（save 成功、tx 持开）。</li>
     *   <li>{@code repo.armSaveLatch(2)} + await 硬保证「两 consume 均入 save」=> loser 的 exists 已执行且 winner 仍未提交。
     *       此为「loser exists 早于 winner 提交」的必要条件--否则 winner 提交后 loser exists=true -> 干净跳过 -> 无 URE。</li>
     *   <li>{@code releaseFirst} 释放 winner -> 提交；loser 阻塞的 INSERT 见 winner 已提交行 -> 冲突 -> rollback-only -> URE。</li>
     *   <li>两线程经 {@link CompletableFuture} join（终态，无固定延时）；winner 正常返回=已提交，loser 抛 URE。</li>
     *   <li>Awaitility 断言 winner 的 received_event 行已提交（替代原 {@code Thread.sleep(500)} 宽限）。</li>
     * </ol>
     */
    @Test
    void concurrentDuplicateSave_loserRollbackOnlyThenRetryExistsAcks() throws Exception {
        handler.reset();
        handler.blockFirst.set(true);
        TxIdemEvent event = new TxIdemEvent();
        TxIdemEventData data = new TxIdemEventData(event);
        String payloadId = event.getId();

        // arm fresh save-latch（per-test；singleton repo 跨用例累积，须重 arm 避免污染）
        repo.armSaveLatch(2);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CompletableFuture<Throwable> c1 = new CompletableFuture<>();
        CompletableFuture<Throwable> c2 = new CompletableFuture<>();
        try {
            pool.submit(() -> runConsume(data, c1));
            pool.submit(() -> runConsume(data, c2));

            // winner 入 handler（save 成功，tx 持开）-> loser 的 exists=false（winner 未提交）-> save 阻塞在唯一锁
            assertThat(handler.enteredFirst.await(15, TimeUnit.SECONDS))
                    .as("winner should reach handler (save succeeded, tx held open)").isTrue();

            // 硬保证：两 consume 均入 save（loser 的 exists 已执行，winner 仍未提交）。无此等待则释放 winner 后
            // loser 的 exists 可能命中已提交行 -> 干净跳过 -> 无 URE（断言失效）。
            assertThat(repo.awaitSavesEntered(15, TimeUnit.SECONDS))
                    .as("both consumes entered save (loser's exists ran before winner commits)").isTrue();

            // 释放 winner -> 提交；loser 阻塞的 INSERT -> 冲突 -> rollback-only -> 提交抛 URE
            handler.releaseFirst.countDown();

            // join 两线程（终态：无固定延时）。winner 正常返回=已提交；loser 抛 URE。
            Throwable e1 = c1.get(30, TimeUnit.SECONDS);
            Throwable e2 = c2.get(30, TimeUnit.SECONDS);

            // 恰一者抛 URE（loser），一者正常（winner）；handler 仅一次
            int errors = (e1 != null ? 1 : 0) + (e2 != null ? 1 : 0);
            assertThat(errors).as("exactly one loser throws").isEqualTo(1);
            Throwable loser = e1 != null ? e1 : e2;
            Throwable cause = loser;
            while (cause != null && !(cause instanceof UnexpectedRollbackException)) {
                cause = cause.getCause();
            }
            assertThat(cause).as("loser throws UnexpectedRollbackException (rollback-only)")
                    .isInstanceOf(UnexpectedRollbackException.class);
            assertThat(handler.count.get()).as("handler invoked exactly once (winner)").isEqualTo(1);
        } finally {
            pool.shutdownNow();
            handler.blockFirst.set(false);
        }

        // 终态条件等待（替代原 sleep(500)）：winner 的 received_event 行已提交。
        Awaitility.await()
                .atMost(Duration.ofSeconds(15))
                .pollInterval(Duration.ofMillis(100))
                .untilAsserted(() -> assertThat(repo.exists("tx-consumer", payloadId))
                        .as("winner's received_event row committed before loser retry").isTrue());

        // loser 二次 consume（winner 已提交）-> exists 命中 -> 干净 ACK（无 URE）
        handler.blockFirst.set(false);
        invoker.consume(data);
        assertThat(handler.count.get())
                .as("loser retry hits exists, idempotent skip, handler still once").isEqualTo(1);
    }

    /** 单次 consume 的结果封装（正常完成=null，抛出=异常）。 */
    private void runConsume(TxIdemEventData data, CompletableFuture<Throwable> future) {
        try {
            invoker.consume(data);
            future.complete(null);
        } catch (Throwable t) {
            future.complete(t);
        }
    }

    // ---------- fixtures ----------

    @Subscribe("k6-tx-idem-topic")
    public static class TxIdemEvent extends IntegrationEvent {
    }

    /** envelope eventId == payload.getId()（隔离 D2 rollback-only 缺陷，mismatch 由 {@link MismatchEventData} 覆盖）。 */
    public static class TxIdemEventData implements IntegrationEventData<TxIdemEvent> {
        final TxIdemEvent payload;

        TxIdemEventData(TxIdemEvent payload) {
            this.payload = payload;
        }

        @Override public String getEventId() { return payload.getId(); }
        @Override public TxIdemEvent getPayload() { return payload; }
        @Override public Instant getTimestamp() { return Instant.now(); }
        @Override public String getTopic() { return payload.getTopic(); }
        @Override public Class<TxIdemEvent> getType() { return TxIdemEvent.class; }
    }

    /** envelope eventId 故意 != payload.getId()，验证预检用 payload.getId()。 */
    public static class MismatchEventData implements IntegrationEventData<TxIdemEvent> {
        final TxIdemEvent payload;
        final String envelopeEventId;

        MismatchEventData(TxIdemEvent payload, String envelopeEventId) {
            this.payload = payload;
            this.envelopeEventId = envelopeEventId;
        }

        @Override public String getEventId() { return envelopeEventId; }
        @Override public TxIdemEvent getPayload() { return payload; }
        @Override public Instant getTimestamp() { return Instant.now(); }
        @Override public String getTopic() { return payload.getTopic(); }
        @Override public Class<TxIdemEvent> getType() { return TxIdemEvent.class; }
    }

    /** 首次调用可阻塞（并发用例持 winner 事务开）。 */
    public static class TxIdemHandler implements IntegrationHandler<TxIdemEvent> {
        final AtomicInteger count = new AtomicInteger();
        final AtomicBoolean blockFirst = new AtomicBoolean(false);
        volatile CountDownLatch enteredFirst = new CountDownLatch(1);
        volatile CountDownLatch releaseFirst = new CountDownLatch(1);

        @Override
        public void handle(TxIdemEvent integrationEvent) {
            if (count.get() == 0 && blockFirst.get()) {
                enteredFirst.countDown();
                try {
                    releaseFirst.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            count.incrementAndGet();
        }

        void reset() {
            count.set(0);
            blockFirst.set(false);
            enteredFirst = new CountDownLatch(1);
            releaseFirst = new CountDownLatch(1);
        }
    }

    /**
     * 包装真实 {@link ReceivedEventRepository}：在 save() 入口 countDown 一个可重 arm 的 latch，供并发用例
     * 硬协调「两 consume 均入 save」。非并发用例不 arm（latch 计数 0，countDown no-op）。
     *
     * <p>latch 经 {@code volatile} 字段 + {@link #armSaveLatch(int)} per-test 重 arm，避免 singleton 跨用例累积污染。
     */
    static final class SaveCountingRepository implements ReceivedEventRepository {
        private final ReceivedEventRepository delegate;
        private volatile CountDownLatch saveLatch = new CountDownLatch(0);

        SaveCountingRepository(ReceivedEventRepository delegate) {
            this.delegate = delegate;
        }

        /** 并发用例调用：arm 一个 fresh latch，期望 {@code expectedSaves} 次 save 后归零。 */
        void armSaveLatch(int expectedSaves) {
            this.saveLatch = new CountDownLatch(expectedSaves);
        }

        /** 并发用例 await：两 consume 均入 save。 */
        boolean awaitSavesEntered(long timeout, TimeUnit unit) throws InterruptedException {
            return saveLatch.await(timeout, unit);
        }

        @Override
        public void save(IntegrationEventData<?> eventData, String consumerId) {
            saveLatch.countDown();
            delegate.save(eventData, consumerId);
        }

        @Override
        public boolean exists(String consumerId, String eventId) {
            return delegate.exists(consumerId, eventId);
        }
    }
}
