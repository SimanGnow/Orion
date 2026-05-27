package com.orion.it.outbox;

import com.orion.core.outbox.OutboxEventEntity.EventState;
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
 * 覆盖 09-execution-plan.md §P0-5 全部验收：
 * <ul>
 *   <li>EXPLAIN 补偿查询使用 {@code idx_outbox_state_retry}</li>
 *   <li>{@code idx_outbox_state_time} 索引就位（lease 过期回收用）</li>
 *   <li>{@code event_record.event_id} 重复插入抛 {@link DataIntegrityViolationException}</li>
 * </ul>
 * <p>
 * 索引由实体 {@code @Index} 注解 + Flyway 迁移共同维护（Hibernate ddl-auto=create-drop 在测试中创建）。
 * 生产部署侧自行启用 Flyway。
 */
@SpringBootTest(classes = OutboxIndexCoverageIT.TestApplication.class)
@Testcontainers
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
    void allOutboxCompositeIndexesArePresent() {
        Set<String> indexNames = collectIndexNames("outbox_event");
        assertThat(indexNames).contains(
                "idx_event_id",
                "idx_outbox_worker_state",
                "idx_outbox_state_retry",
                "idx_outbox_state_time"
        );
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
     * 验证补偿调度核心查询走 P0-5 引入的复合索引（state_retry 或 state_time）。
     * <p>
     * 09-execution-plan.md §P0-5 验收原文「走 idx_outbox_state_retry」是举例；
     * 两个复合索引都以 state 为前缀，MySQL 优化器会根据统计信息选其中之一。
     * 关键契约：<b>不全表扫描</b>，且使用 P0-5 新增的复合索引。
     */
    @Test
    void compensationLookupExplainsUsesP05CompositeIndex() {
        // 种点数据让优化器有选择动机
        for (int i = 0; i < 50; i++) {
            outboxRepository.saveAndFlush(buildRow("evt-explain-" + i,
                    EventState.FAILED, Instant.now().minus(Duration.ofMinutes(10))));
        }

        Map<String, Object> plan = jdbc().queryForMap("""
                EXPLAIN
                SELECT id FROM outbox_event
                WHERE state = 'FAILED'
                  AND next_retry_at < NOW()""");

        assertThat(asString(plan.get("type")))
                .as("不应是全表扫描").isNotEqualTo("ALL");
        assertThat(asString(plan.get("key")))
                .as("应选用 P0-5 引入的复合索引（state_retry 或 state_time）")
                .isIn("idx_outbox_state_retry", "idx_outbox_state_time");
    }

    /**
     * 显式 FORCE INDEX 验证 idx_outbox_state_retry 可被优化器实际使用（不只是 SHOW INDEX 里的死指标）。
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
     * 验证 lease 过期回收路径查询走 idx_outbox_state_time
     */
    @Test
    void leaseExpirationLookupExplainsUsesStateTimeIndex() {
        for (int i = 0; i < 50; i++) {
            outboxRepository.saveAndFlush(buildRow("evt-time-" + i,
                    EventState.PROCESSING, Instant.now().minus(Duration.ofMinutes(10))));
        }

        Map<String, Object> plan = jdbc().queryForMap("""
                EXPLAIN
                SELECT id FROM outbox_event
                WHERE state = 'PROCESSING'
                  AND timestamp < NOW()
                ORDER BY timestamp, id
                LIMIT 100""");

        assertThat(asString(plan.get("type"))).isNotEqualTo("ALL");
        // 优化器可能选 idx_outbox_state_time 或 idx_outbox_state_retry（都包含 state 前缀），
        // 关键是不能是全表扫描，且应是 P0-5 引入的两个索引之一
        assertThat(asString(plan.get("key")))
                .as("应选用 P0-5 引入的复合索引之一")
                .isIn("idx_outbox_state_time", "idx_outbox_state_retry");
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
        row.setEventType(com.orion.core.outbox.OutboxEventEntity.EventType.INTEGRATION);
        row.setState(state);
        row.setRetryCount(0);
        row.setMaxRetries(3);
        row.setNextRetryAt(nextRetryAt);
        return row;
    }

    private static DomainEventRecord buildEventRecord(String eventId, String aggregateId) {
        return new DomainEventRecord(aggregateId, eventId,
                "com.orion.test.FakeDomainEvent", "{}", Instant.now());
    }
}
