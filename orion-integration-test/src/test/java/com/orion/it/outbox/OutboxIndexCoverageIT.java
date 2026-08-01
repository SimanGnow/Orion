package com.orion.it.outbox;

import com.orion.core.outbox.OutboxEventEntity.EventState;
import com.orion.event.core.delivery.Channel;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.jpa.entity.DomainEventRecord;
import com.orion.jpa.repository.DomainEventRecordRepository;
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
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import javax.sql.DataSource;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * P0-5 IT: 补偿查询索引覆盖 + event_record 唯一性。
 * <p>
 * 通过 ddl-auto=create-drop 让 Hibernate 根据实体 {@code @Index} 注解生成 schema，
 * 验证 OutboxEvent / DomainEventRecord 实体与 P0-5 索引设计对齐。
 * 与 {@link OutboxIndexMigrationIT} 互补：本测试看 ddl-auto 路径，后者看 Flyway 脚本路径。
 * <p>
 * 覆盖 09-execution-plan.md §P0-5（含 review followup）验收：
 * <ul>
 *   <li>三个 P0-5 复合索引存在：
 *     <ul>
 *       <li>{@code idx_outbox_state_retry (state, next_retry_at, id)} — INIT/FAILED 补偿主路径</li>
 *       <li>{@code idx_outbox_state_time  (state, timestamp,     id)} — 状态时间排序</li>
 *       <li>{@code idx_outbox_state_claim (state, claim_at,      id)} — PROCESSING lease 过期回收</li>
 *     </ul>
 *   </li>
 *   <li>真实补偿查询 EXPLAIN 烟囱（验证查询语句与 schema 兼容；不强制 type/key）</li>
 *   <li>FORCE INDEX 证明 idx_outbox_state_retry / idx_outbox_state_claim 真实可用</li>
 *   <li>{@code event_record.event_id} 重复插入抛 {@link DataIntegrityViolationException}</li>
 * </ul>
 * <p>
 * 生产部署侧自行启用 Flyway 即可拾取 V2_0_0_030 / V2_0_0_040 脚本。
 */
@SpringBootTest(classes = OutboxIndexCoverageIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class OutboxIndexCoverageIT {

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @SpringBootConfiguration
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class
    })
    @EntityScan(basePackages = {
            "com.orion.outbox.jpa.entity",
            "com.orion.jpa.entity"
    })
    @EnableJpaRepositories(basePackages = {
            "com.orion.outbox.jpa.repository",
            "com.orion.jpa.repository"
    })
    static class TestApplication {
    }

    @Autowired
    private OutboxEventRepository outboxRepository;

    @Autowired
    private DomainEventRecordRepository eventRecordRepository;

    @Autowired
    private DataSource dataSource;

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(dataSource);
    }

    @AfterEach
    void cleanup() {
        outboxRepository.deleteAll();
        eventRecordRepository.deleteAll();
    }

    // ---------- 索引存在性（基线） ----------

    @Test
    void allOutboxCompositeIndexesIncludePerChannelDeliveryIdentity() {
        Set<String> indexNames = collectIndexNames("outbox_event");
        assertThat(indexNames).contains(
                "uk_outbox_event_channel",
                "idx_outbox_worker_state",
                "idx_outbox_state_retry",
                "idx_outbox_state_time",
                "idx_outbox_state_claim"
        );
        assertThat(indexNames).doesNotContain("idx_event_id");

        List<Map<String, Object>> deliveryIdentity = jdbc().queryForList(
                "SHOW INDEX FROM outbox_event WHERE Key_name = 'uk_outbox_event_channel'");
        assertThat(deliveryIdentity).hasSize(2);
        assertThat(deliveryIdentity)
                .extracting(row -> asString(row.get("Column_name")))
                .containsExactly("event_id", "channel");
        assertThat(deliveryIdentity)
                .allSatisfy(row -> assertThat(((Number) row.get("Non_unique")).intValue()).isZero());
    }

    @Test
    void eventRecordHasUniqueIndexOnEventId() {
        List<Map<String, Object>> result = jdbc().queryForList(
                "SHOW INDEX FROM event_record WHERE Key_name = 'uk_event_id'");
        assertThat(result).hasSize(1);
        // MySQL 'Non_unique' = 0 表示唯一索引（类型 Integer 或 Long 由驱动决定）
        assertThat(((Number) result.get(0).get("Non_unique")).intValue())
                .as("uk_event_id 应是唯一索引").isZero();
    }

    // ---------- EXPLAIN 查询计划 ----------

    /**
     * P2 修复：用 {@code JpaOutboxFindNextRetry} 真实补偿查询形态做 EXPLAIN 烟囱测试。
     * <p>
     * 真实查询包含：
     * <ul>
     *   <li>{@code (state IN (INIT, FAILED) OR (state = PROCESSING AND claim_at < ?))}</li>
     *   <li>{@code (state = PROCESSING OR next_retry_at IS NULL OR next_retry_at < ?)}</li>
     *   <li>{@code retry_count < max_retries}</li>
     *   <li>{@code ORDER BY timestamp, id LIMIT ?}</li>
     * </ul>
     * <p>
     * MySQL 8.x 小表场景（&lt;200 行）通常选择全表扫描而非索引；
     * 本测试只验证<b>查询能正确 plan 出来</b>（不抛 SQL 错误，索引列不缺失），
     * 不断言具体 type/key —— 优化器选择由统计信息驱动，与索引正确性无关。
     * 索引可用性由 {@link #compensationLookupForceUsingStateRetryIsAccepted} /
     * {@link #leaseExpirationLookupForceStateClaimIsAccepted} 等 FORCE INDEX 测试证明。
     */
    @Test
    void realCompensationQueryExplainsParseableAgainstSchema() {
        for (int i = 0; i < 100; i++) {
            outboxRepository.saveAndFlush(buildRow("evt-real-" + i,
                    i % 2 == 0 ? EventState.FAILED : EventState.INIT,
                    Instant.now().minus(Duration.ofMinutes(10))));
        }
        for (int i = 0; i < 20; i++) {
            outboxRepository.saveAndFlush(buildProcessingRow("evt-proc-" + i,
                    Instant.now().minus(Duration.ofMinutes(2))));
        }

        // 不抛 SQL 错误 = 列名 / 索引引用都对得上真实 schema
        List<Map<String, Object>> plans = jdbc().queryForList("""
                EXPLAIN
                SELECT id FROM outbox_event
                WHERE (state IN ('INIT','FAILED')
                       OR (state = 'PROCESSING' AND claim_at < DATE_SUB(NOW(), INTERVAL 30 SECOND)))
                  AND (state = 'PROCESSING' OR next_retry_at IS NULL OR next_retry_at < NOW())
                  AND retry_count < max_retries
                ORDER BY timestamp, id
                LIMIT 100""");

        assertThat(plans).as("EXPLAIN 至少产出一行计划").isNotEmpty();
    }

    /**
     * 显式 FORCE INDEX 验证 idx_outbox_state_retry 可被优化器实际使用
     */
    @Test
    void compensationLookupForceUsingStateRetryIsAccepted() {
        for (int i = 0; i < 50; i++) {
            outboxRepository.saveAndFlush(buildRow("evt-force-" + i,
                    EventState.FAILED, Instant.now().minus(Duration.ofMinutes(10))));
        }

        Map<String, Object> plan = jdbc().queryForMap("""
                EXPLAIN
                SELECT id FROM outbox_event FORCE INDEX (idx_outbox_state_retry)
                WHERE state = 'FAILED'
                  AND next_retry_at < NOW()""");

        assertThat(asString(plan.get("key")))
                .as("FORCE INDEX 后必须真正命中 idx_outbox_state_retry").isEqualTo("idx_outbox_state_retry");
        assertThat(asString(plan.get("type")))
                .as("被 FORCE 的索引不应退化为 ALL").isNotEqualTo("ALL");
    }

    /**
     * P1 修复：FORCE INDEX 验证 {@code idx_outbox_state_claim (state, claim_at, id)} 真实可用，
     * 不仅是 SHOW INDEX 里的死指标。
     * <p>
     * 在大数据集 + selective claim_at 分布下，优化器会主动选 state_claim；
     * 本测试在小数据集下用 FORCE 让 plan 直接走该索引，证明 schema 与索引设计兼容。
     */
    @Test
    void leaseExpirationLookupForceStateClaimIsAccepted() {
        for (int i = 0; i < 50; i++) {
            outboxRepository.saveAndFlush(buildProcessingRow("evt-lease-" + i,
                    Instant.now().minus(Duration.ofMinutes(2))));
        }

        Map<String, Object> plan = jdbc().queryForMap("""
                EXPLAIN
                SELECT id FROM outbox_event FORCE INDEX (idx_outbox_state_claim)
                WHERE state = 'PROCESSING'
                  AND claim_at < DATE_SUB(NOW(), INTERVAL 30 SECOND)""");

        assertThat(asString(plan.get("key")))
                .as("FORCE INDEX 后必须命中 idx_outbox_state_claim").isEqualTo("idx_outbox_state_claim");
        assertThat(asString(plan.get("type"))).isNotEqualTo("ALL");
    }

    // ---------- 唯一性约束 ----------

    @Test
    void duplicateEventIdInsertThrowsDataIntegrityViolation() {
        String duplicateId = "evt-dup-" + UUID.randomUUID();
        eventRecordRepository.saveAndFlush(buildEventRecord(duplicateId, "ar-1"));

        assertThatThrownBy(() ->
                eventRecordRepository.saveAndFlush(buildEventRecord(duplicateId, "ar-2"))
        ).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void distinctEventIdInsertsAllSucceed() {
        for (int i = 0; i < 5; i++) {
            eventRecordRepository.saveAndFlush(buildEventRecord("evt-distinct-" + i, "ar-" + i));
        }
        assertThat(eventRecordRepository.findAll()).hasSize(5);
    }

    // ---------- helpers ----------

    private Set<String> collectIndexNames(String table) {
        List<Map<String, Object>> rows = jdbc().queryForList("SHOW INDEX FROM " + table);
        Set<String> names = new HashSet<>();
        for (Map<String, Object> row : rows) {
            names.add(asString(row.get("Key_name")));
        }
        return names;
    }

    private static String asString(Object o) {
        return o == null ? null : o.toString();
    }

    private static OutboxEvent buildRow(String eventId, EventState state, Instant nextRetryAt) {
        OutboxEvent row = new OutboxEvent();
        row.setEventId(eventId);
        row.setEventClass("com.orion.test.FakeEvent");
        row.setEventData("{}");
        row.setEventKind(com.orion.core.outbox.OutboxEventEntity.EventType.INTEGRATION);
        row.setChannel(Channel.DISTRIBUTED);
        row.setState(state);
        row.setRetryCount(0);
        row.setMaxRetries(3);
        row.setNextRetryAt(nextRetryAt);
        return row;
    }

    private static OutboxEvent buildProcessingRow(String eventId, Instant claimAt) {
        OutboxEvent row = new OutboxEvent();
        row.setEventId(eventId);
        row.setEventClass("com.orion.test.FakeEvent");
        row.setEventData("{}");
        row.setEventKind(com.orion.core.outbox.OutboxEventEntity.EventType.INTEGRATION);
        row.setChannel(Channel.DISTRIBUTED);
        row.setState(EventState.PROCESSING);
        row.setWorkerId("stale-worker");
        row.setClaimAt(claimAt);
        row.setRetryCount(0);
        row.setMaxRetries(3);
        return row;
    }

    private static DomainEventRecord buildEventRecord(String eventId, String aggregateId) {
        return new DomainEventRecord(aggregateId, eventId,
                "com.orion.test.FakeDomainEvent", "{}", Instant.now());
    }
}
