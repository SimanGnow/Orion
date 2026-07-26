package com.orion.it.perf;

import com.orion.example.ExampleApp;
import com.orion.example.application.command.OrderCreateCmdHandler.OrderCreateCmd;
import com.orion.core.application.mediator.IMediator;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.it.fixture.RedisContainerFixture;
import com.orion.spring.event.domain.DomainEventTransactionCommittedEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * GA-1 性能基线 harness ①：命令发起 → AFTER_COMMIT 时延基线。
 *
 * <p>目标（[09-GA §GA-1](../../doc/project-refactor-plan/09-execution-plan-ga.md)）：
 * {@code IMediator.send(cmd) → AFTER_COMMIT 触发 < 50ms}。需完整 CommandBus 管道上下文
 * （orion-spring + starter-jpa），度量同步命令到事务提交后 AFTER_COMMIT 触发的时延。
 *
 * <p><b>度量口径</b>：boot 真实 {@link ExampleApp}（MySQL + Redis Testcontainers，全链路自动装配），
 * 直接调 {@link IMediator#send} 发 {@link OrderCreateCmd}。test-only 探针
 * {@link AfterCommitLatencyProbe} 以 {@code @TransactionalEventListener(AFTER_COMMIT)} +
 * {@code @Order(HIGHEST_PRECEDENCE)} 在 AFTER_COMMIT 阶段最早期捕获 {@code System.nanoTime()}——
 * 度量「命令发起 → AFTER_COMMIT 触发」时延（含 mediator dispatch + handler + JPA save +
 * beforeCommit 持久化 outbox + 事务提交，不含 AFTER_COMMIT handler 自身执行）。
 *
 * <p><b>为什么 AFTER_COMMIT 同步可见</b>：事务边界是 {@code BaseRepository.save()} 的
 * {@code @Transactional}——commit 与 AFTER_COMMIT 回调在 save() 代理返回前同步完成（同线程），
 * 故 {@code mediator.send()} 返回时探针 nanoTime 已写入。
 *
 * <p><b>预热</b>：WARMUP 轮 send 不计时（JIT / Spring 反射缓存预热），随后 MEASURE 轮计时取平均。
 *
 * <p><b>harness 隔离</b>：本类命名 {@code *Benchmark}，仅经 {@code -Pbenchmark} profile 运行，
 * 不随 {@code mvn test} 进入 CI 回归套件（承 P0-9 / [ADR-0004 §7](../../doc/project-refactor-plan/adr/0004-event-type-hierarchy-merge.md)）。
 *
 * <p><b>CI 不阻塞 / 发布阻塞</b>：50ms 不作 CI 硬绿线（机器方差）；2.0-GA 发布门禁要求达标，
 * 未达标须签发 release waiver（09-GA §GA-1 ⑤）。
 */
@DisplayName("GA-1 基线 ① 命令发起 → AFTER_COMMIT 时延")
@SpringBootTest(classes = ExampleApp.class)
@Import(CommandToAfterCommitLatencyBenchmark.LatencyProbeConfig.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration,"
                + "com.orion.redis.config.OrionRedisAutoConfig,"
                // #16a：benchmark 同样以未 opt-in projection-jpa 的 ExampleApp 为测量对象。
                + "com.orion.projection.jpa.config.OrionProjectionJpaAutoConfig,"
                + "com.orion.starter.jpa.OrionProjectionAutoConfig"
})
class CommandToAfterCommitLatencyBenchmark {

    /** 预热轮数——JIT / 反射缓存预热，不计入度量。 */
    private static final int WARMUP = 20;
    /** 度量轮数——取平均 / p99 / max。 */
    private static final int MEASURE = 100;
    /** 基线目标耗时上限（ms）——发布门禁，非 CI 绿线。 */
    private static final long TARGET_MS = 50L;

    @Container
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @Container
    static final GenericContainer<?> REDIS = RedisContainerFixture.newContainer()
            .withCommand("redis-server", "--requirepass", "testpass");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(RedisContainerFixture.REDIS_PORT));
        registry.add("spring.data.redis.password", () -> "testpass");
    }

    @Autowired
    private IMediator mediator;

    @Autowired
    private AfterCommitLatencyProbe probe;

    @Test
    @DisplayName("命令发起 → AFTER_COMMIT 平均时延 < 50ms")
    void commandToAfterCommitLatencyUnderFiftyMillis() {
        BigDecimal amount = new BigDecimal("1.00");

        // 1. 预热
        for (int i = 0; i < WARMUP; i++) {
            mediator.send(new OrderCreateCmd("perf-warmup-" + i, "warmup", amount, "w"));
            probe.consumeAfterCommitNanos();
        }

        // 2. 度量
        long[] latenciesNanos = new long[MEASURE];
        for (int i = 0; i < MEASURE; i++) {
            long startNanos = System.nanoTime();
            mediator.send(new OrderCreateCmd("perf-measure-" + i, "measure", amount, "m"));
            long afterCommitNanos = probe.consumeAfterCommitNanos();
            assertThat(afterCommitNanos)
                    .as("AFTER_COMMIT 探针应在 send() 返回前同步触发（同线程）— 第 %d 轮", i)
                    .isPositive();
            latenciesNanos[i] = afterCommitNanos - startNanos;
        }

        // 3. 统计 + 报告
        long[] sorted = latenciesNanos.clone();
        Arrays.sort(sorted);
        long sumMs = 0;
        for (long n : latenciesNanos) {
            sumMs += n / 1_000_000L;
        }
        long avgMs = sumMs / MEASURE;
        long p50Ms = sorted[MEASURE / 2] / 1_000_000L;
        long p99Ms = sorted[(int) (MEASURE * 0.99)] / 1_000_000L;
        long maxMs = sorted[MEASURE - 1] / 1_000_000L;

        System.out.printf(
                "%n[GA-1 基线 ①] 命令发起 → AFTER_COMMIT 时延 (ExampleApp + MySQL/Redis Testcontainers)%n" +
                        "  预热: %d 轮 | 度量: %d 轮%n" +
                        "  平均: %d ms (目标 < %d ms)%n" +
                        "  p50:  %d ms | p99: %d ms | max: %d ms%n" +
                        "  达标: %s%n",
                WARMUP, MEASURE,
                avgMs, TARGET_MS,
                p50Ms, p99Ms, maxMs,
                avgMs < TARGET_MS ? "✅ 是" : "❌ 否（发布门禁——未达标须签发 release waiver）");

        // 发布门禁断言（非 CI 绿线）——若不达标，注释掉下行 + 签发 waiver
        assertThat(avgMs)
                .as("命令发起 → AFTER_COMMIT 平均时延应 < %d ms（发布门禁，%d 轮平均）", TARGET_MS, MEASURE)
                .isLessThan(TARGET_MS);
    }

    /**
     * test-only 探针装配。
     *
     * <p>{@link AfterCommitLatencyProbe} 以 {@code @Order(HIGHEST_PRECEDENCE)} 在 AFTER_COMMIT 阶段
     * 最早期触发——度量「AFTER_COMMIT 触发点」而非 AFTER_COMMIT handler 完成时间。
     */
    @TestConfiguration
    static class LatencyProbeConfig {
        @Bean
        AfterCommitLatencyProbe afterCommitLatencyProbe() {
            return new AfterCommitLatencyProbe();
        }
    }

    /**
     * AFTER_COMMIT 时延探针：捕获 {@link DomainEventTransactionCommittedEvent} 触发时的 {@code nanoTime}。
     *
     * <p>{@code @Order(HIGHEST_PRECEDENCE)} 保证探针在 AFTER_COMMIT 阶段最先执行——先于生产
     * {@code EventPublisherListener.handle}，度量的是「AFTER_COMMIT 触发点」时延（不含 handler 自身开销）。
     * 每次 {@code send()} 产生一个事件、探针写一次；调用方在 {@code send()} 返回后
     * {@link #consumeAfterCommitNanos()} 读取并重置。
     */
    static class AfterCommitLatencyProbe {
        private final AtomicLong afterCommitNanos = new AtomicLong(-1L);

        @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
        @org.springframework.core.annotation.Order(Ordered.HIGHEST_PRECEDENCE)
        public void onCommitted(DomainEventTransactionCommittedEvent event) {
            afterCommitNanos.set(System.nanoTime());
        }

        long consumeAfterCommitNanos() {
            return afterCommitNanos.getAndSet(-1L);
        }
    }
}
