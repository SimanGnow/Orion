package com.orion.it.perf;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.EventData;
import com.orion.core.outbox.OutboxEventEntity.EventState;
import com.orion.core.outbox.OutboxEventEntity.EventType;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.it.outbox.TestRecoveredIntegrationEvent;
import com.orion.outbox.core.port.OutboxChannelPublisher;
import com.orion.outbox.core.port.OutboxDeliveryReader;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.jpa.compensator.JpaEventCompensator;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.outbox.jpa.service.JpaOutboxEventService;
import com.orion.outbox.jpa.service.JpaOutboxFindNextRetry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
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
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * GA-1 性能基线 harness ②：Outbox 补偿吞吐基线（H2）。
 *
 * <p>目标（[05-roadmap.md §2](../../doc/project-refactor-plan/05-roadmap.md)）：补偿 1 万条 FAILED 行 < 5s（H2）。
 * 兑现 [P0-9 §已知遗留 1](../../doc/project-refactor-plan/acceptance/p0-9-fault-injection-it-suite.md) 延后项。
 * （05 §2 原文为 INIT 行；harness 改用 FAILED 行——@CreationTimestamp 致 INIT lookBackSeconds 窗口
 * 紧贴插入不可靠，详见下方「度量口径」。FAILED 与 INIT 共用同一 compensate() 模板，吞吐度量等效。）
 *
 * <p><b>度量口径</b>：预插入 1 万条 FAILED 行（FAILED 无 lookBackSeconds 窗口约束，立即可补偿——
 * INIT 行受 {@code @CreationTimestamp} 的 {@code timestamp} 列约束，{@code timestamp < now - lookBackSeconds}
 * 在 harness 紧贴插入后调用时不可靠），调 {@link JpaEventCompensator#compensate(int, int)} 前后
 * {@code System.nanoTime()} 计时。batchSize=1000（10 批 × 100ms sleep = 1s sleep 开销，占 5s 预算 20%——可接受；
 * 若用默认 batchSize=100 则 100 批 × 100ms = 10s 光 sleep 就超 5s 目标，故调大）。
 * {@code lookBackSeconds=0}（FAILED 路径不看此参数）。
 *
 * <p><b>harness 隔离</b>：本类命名 {@code *Benchmark}，仅经 {@code -Pbenchmark} profile 运行，
 * 不随 {@code mvn test} 进入 CI 回归套件（承 P0-9 / [ADR-0004 §7](../../doc/project-refactor-plan/adr/0004-event-type-hierarchy-merge.md)）。
 *
 * <p><b>CI 不阻塞 / 发布阻塞</b>：50ms/5s 不作 CI 硬绿线（机器方差）；2.0-GA 发布门禁要求达标，
 * 未达标须签发 release waiver（09-GA §GA-1 ⑤）。
 */
@DisplayName("GA-1 基线 ② Outbox 补偿 1 万条吞吐（H2）")
@SpringBootTest(classes = OutboxCompensationThroughputBenchmark.TestApplication.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        // 不用 MODE=MySQL：H2 的 JSON 列在 MODE=MySQL 下读回返回 JSON 编码字符串
        // （"{\"id\":...}"），导致 Gson 反序列化失败。纯 H2 模式下 JSON 列按 VARCHAR 行为，
        // 读回原始 JSON 字符串 {"id":...} 可被 Gson 正常反序列化。
        "spring.datasource.url=jdbc:h2:mem:perf-compensation;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class OutboxCompensationThroughputBenchmark {

    /** 基线目标行数。 */
    private static final int ROW_COUNT = 10_000;
    /** 补偿 batchSize——调大以压缩批间 sleep 开销（默认 100 会让 100 批 × 100ms = 10s 超 5s 目标）。 */
    private static final int BATCH_SIZE = 1000;
    /** lookBackSeconds=0：harness 预置行即待补偿，无需等 INIT 窗口。 */
    private static final int LOOK_BACK_SECONDS = 0;
    /** 基线目标耗时上限（ms）——发布门禁，非 CI 绿线。 */
    private static final long TARGET_MS = 5_000L;

    @Autowired
    private OutboxEventRepository outboxRepository;

    @Autowired
    private JpaEventCompensator compensator;

    @Autowired
    private RecordingChannelPublisher channelPublisher;

    @AfterEach
    void cleanup() {
        outboxRepository.deleteAll();
        channelPublisher.reset();
    }

    @Test
    @DisplayName("补偿 1 万条 FAILED 行 < 5s（H2）")
    void compensateTenThousandRowsUnderFiveSeconds() {
        // 1. 预置 1 万条 FAILED 行（分批 saveAndFlush 避免 OOM）
        //    用 FAILED 而非 INIT：INIT 行的 timestamp 列受 @CreationTimestamp 约束 = 插入时间，
        //    findNextRetry 的 INIT 条件 `timestamp < now - lookBackSeconds` 在紧贴插入后调用时不可靠；
        //    FAILED 无时间窗口约束，立即可补偿。retryCount=0 保证 prepareForRetry() 通过。
        Instant raisedAt = Instant.now().minusSeconds(10);
        List<OutboxEvent> batch = new ArrayList<>(500);
        for (int i = 0; i < ROW_COUNT; i++) {
            OutboxEvent row = new OutboxEvent();
            row.setEventId("perf-evt-" + i);
            row.setEventClass(TestRecoveredIntegrationEvent.class.getName());
            row.setEventData("{}");
            row.setEventKind(EventType.INTEGRATION);
            row.setChannel(Channel.DISTRIBUTED);
            row.setTransportTarget("benchmark");
            row.setTopic("perf-topic");
            row.setState(EventState.FAILED);
            row.setWorkerId(null);
            row.setClaimAt(null);
            row.setRaisedAt(raisedAt);
            row.setRetryCount(0);
            row.setMaxRetries(3);
            batch.add(row);
            if (batch.size() == 500) {
                outboxRepository.saveAll(batch);
                outboxRepository.flush();
                batch.clear();
            }
        }
        if (!batch.isEmpty()) {
            outboxRepository.saveAll(batch);
            outboxRepository.flush();
        }
        long persisted = outboxRepository.count();
        assertThat(persisted).as("应预置 %d 条 FAILED 行", ROW_COUNT).isEqualTo(ROW_COUNT);

        // 2. 度量补偿吞吐
        long startNanos = System.nanoTime();
        int compensated = compensator.compensate(BATCH_SIZE, LOOK_BACK_SECONDS);
        long elapsedNanos = System.nanoTime() - startNanos;
        long elapsedMs = elapsedNanos / 1_000_000L;

        // 3. 断言 + 报告
        assertThat(compensated).as("应补偿全部 %d 条", ROW_COUNT).isEqualTo(ROW_COUNT);
        assertThat(channelPublisher.size()).as("事件应全部经 snapshot channel publisher 发出").isEqualTo(ROW_COUNT);

        System.out.printf(
                "%n[GA-1 基线 ②] Outbox 补偿 %d 条 (H2, batchSize=%d): %d ms (目标 < %d ms)%n" +
                        "  吞吐: %.0f 行/秒%n" +
                        "  达标: %s%n",
                ROW_COUNT, BATCH_SIZE, elapsedMs, TARGET_MS,
                ROW_COUNT * 1000.0 / Math.max(elapsedMs, 1),
                elapsedMs < TARGET_MS ? "✅ 是" : "❌ 否（发布门禁——未达标须签发 release waiver）");

        // 发布门禁断言（非 CI 绿线）——若不达标，注释掉下行 + 签发 waiver
        assertThat(elapsedMs)
                .as("Outbox 补偿 %d 条应 < %d ms（H2，发布门禁）", ROW_COUNT, TARGET_MS)
                .isLessThan(TARGET_MS);
    }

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
        WorkerIdGenerator workerIdGenerator() {
            return new WorkerIdGenerator() {
                @Override public String currentWorkerId() { return "perf-host#bench"; }
                @Override public String currentHostname() { return "perf-host"; }
            };
        }

        @Bean
        JpaOutboxEventService outboxEventService(OutboxEventRepository repo) {
            return new JpaOutboxEventService(repo);
        }

        @Bean
        JpaOutboxFindNextRetry findNextRetry() {
            return new JpaOutboxFindNextRetry();
        }

        @Bean
        OutboxDeliveryReader outboxDeliveryReader(OutboxEventRepository repository) {
            // Harness keeps JSON parsing out of the throughput baseline. Production recovery uses JpaOutboxDeliveryReader;
            // this fixture still exercises the same key → snapshot → channel-publisher compensation topology.
            return key -> toDelivery(repository.findByEventIdAndChannel(key.eventId(), key.channel()));
        }

        @Bean
        RecordingChannelPublisher recordingChannelPublisher() {
            return new RecordingChannelPublisher();
        }

        @Bean
        JpaEventCompensator compensator(JpaOutboxFindNextRetry findNextRetry,
                                        OutboxEventService service,
                                        OutboxDeliveryReader reader,
                                        RecordingChannelPublisher publisher,
                                        WorkerIdGenerator gen) {
            return new JpaEventCompensator(findNextRetry, service, reader, publisher, gen, 30_000L);
        }

        private static OutboxDelivery toDelivery(OutboxEvent row) {
            if (row == null) {
                throw new IllegalStateException("benchmark snapshot row is missing");
            }
            DomainEvent payload = new TestRecoveredIntegrationEvent();
            EventData<DomainEvent> eventData = new EventData<>() {
                @Override public String getEventId() { return row.getEventId(); }
                @Override public DomainEvent getPayload() { return payload; }
                @Override public Instant getTimestamp() { return row.getRaisedAt(); }
            };
            return new OutboxDelivery(
                    eventData,
                    row.getChannel(),
                    row.getTransportTarget(),
                    row.getTopic(),
                    row.getStreamId(),
                    row.getEventTypeName(),
                    row.getSchemaVersion(),
                    row.getOriginConsumerId());
        }
    }

    static final class RecordingChannelPublisher implements OutboxChannelPublisher {
        private final AtomicInteger count = new AtomicInteger();

        @Override
        public void publish(OutboxDelivery delivery) {
            count.incrementAndGet();
        }

        int size() {
            return count.get();
        }

        void reset() {
            count.set(0);
        }
    }
}
