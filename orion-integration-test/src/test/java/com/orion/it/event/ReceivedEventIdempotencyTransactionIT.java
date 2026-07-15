package com.orion.it.event;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.application.annotation.Subscribe;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.core.event.integration.IntegrationHandler;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.jpa.repository.JpaReceivedEventRepository;
import com.orion.jpa.repository.ReceivedEventJpaRepository;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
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

import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2.1-K6 D2：真实事务幂等链（真 MySQL + Spring 代理 {@link IntegrationEventHandlerInvoker}，`@Transactional` 生效）。
 *
 * <p>与 {@link ReceivedEventIdempotencyIT}（手工 `new` invoker，无代理、`@Transactional` 不生效）不同，本 IT 把 invoker
 * 声明为 `@Bean`，Spring 代理之，`consume` 的 `@Transactional` 真实激活--暴露并验证「已提交重复消息」在生产事务路径下的
 * rollback-only 缺陷及 `exists()` 预检修复。
 *
 * <p>不声称 Kafka ACK（无 Kafka error handler）；Kafka 顺序重复 ACK 由 Fidelity 场景②验证。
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

        /** Proxied invoker (`@Transactional` active on consume) -- the production-faithful path. */
        @Bean
        IntegrationEventHandlerInvoker integrationEventHandlerInvoker(
                JpaReceivedEventRepository repo, TxIdemHandler handler) {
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
     * <p>确定性：winner handler 首次调用阻塞（持事务开），确保 loser 的 `exists=false`（winner 未提交）-> save 冲突。
     */
    @Test
    void concurrentDuplicateSave_loserRollbackOnlyThenRetryExistsAcks() throws Exception {
        handler.reset();
        handler.blockFirst.set(true);
        TxIdemEvent event = new TxIdemEvent();
        TxIdemEventData data = new TxIdemEventData(event);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        AtomicReference<Throwable> err1 = new AtomicReference<>();
        AtomicReference<Throwable> err2 = new AtomicReference<>();
        try {
            pool.submit(() -> { try { invoker.consume(data); } catch (Throwable t) { err1.set(t); } });
            pool.submit(() -> { try { invoker.consume(data); } catch (Throwable t) { err2.set(t); } });

            // winner 进入 handler（save 成功，事务持开）--此时 loser 的 exists=false -> save 冲突 -> URE
            assertThat(handler.enteredFirst.await(15, TimeUnit.SECONDS))
                    .as("winner should reach handler (save succeeded, tx held open)").isTrue();

            // 等 loser 完成（抛 URE）。winner 仍阻塞在 handler。
            long deadline = System.currentTimeMillis() + 15_000L;
            while (err1.get() == null && err2.get() == null && System.currentTimeMillis() < deadline) {
                Thread.sleep(50);
            }
            // 释放 winner（handler 返回 -> 事务提交）
            handler.releaseFirst.countDown();

            // 等两线程结束
            long done = System.currentTimeMillis() + 15_000L;
            while ((err1.get() == null) == (err2.get() == null) && System.currentTimeMillis() < done) {
                // 一者仍运行（winner 待提交完成）；等至一抛一正常
                Thread.sleep(50);
            }
            Thread.sleep(500); // 余裕让 winner 提交完成

            // 断言：恰好一者抛 URE（loser），一者正常（winner）；handler 仅一次
            int errors = (err1.get() != null ? 1 : 0) + (err2.get() != null ? 1 : 0);
            assertThat(errors).as("exactly one loser throws").isEqualTo(1);
            Throwable loser = err1.get() != null ? err1.get() : err2.get();
            Throwable c = loser;
            while (c != null && !(c instanceof UnexpectedRollbackException)) {
                c = c.getCause();
            }
            assertThat(c).as("loser throws UnexpectedRollbackException (rollback-only)")
                    .isInstanceOf(UnexpectedRollbackException.class);
            assertThat(handler.count.get()).as("handler invoked exactly once (winner)").isEqualTo(1);
        } finally {
            pool.shutdownNow();
            handler.blockFirst.set(false);
        }

        // loser 二次 consume（winner 已提交）-> exists 命中正常返回（无 URE）
        handler.blockFirst.set(false);
        invoker.consume(data);
        assertThat(handler.count.get())
                .as("loser retry hits exists, idempotent skip, handler still once").isEqualTo(1);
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
}
