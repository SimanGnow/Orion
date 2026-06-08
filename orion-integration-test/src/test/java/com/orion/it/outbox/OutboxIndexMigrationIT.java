package com.orion.it.outbox;

import com.orion.it.fixture.MySqlContainerFixture;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P0-5 P1 修复：验证 V2_0_0_030 / V2_0_0_040 迁移脚本的<b>真实升级路径</b>。
 * <p>
 * 与 {@link OutboxIndexCoverageIT} 互补：后者用 ddl-auto 验证实体注解；
 * 本测试用 raw JDBC + {@link ScriptUtils} 真实执行脚本，覆盖：
 * <ul>
 *   <li>V2_0_0_030 对已有 outbox_event 表添加 3 个复合索引（state_retry / state_time / state_claim）</li>
 *   <li>V2_0_0_040 在有/无旧 idx_event_id 两种历史环境下都能成功（条件 DROP）</li>
 *   <li>V2_0_0_040 历史重复 event_id 行被正确去重</li>
 *   <li>V2_0_0_040 完成后 uk_event_id 真正生效（重复插入抛 SQL 错误）</li>
 * </ul>
 */
@SpringBootTest(classes = OutboxIndexMigrationIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class OutboxIndexMigrationIT {

    private static final String V2_0_0_030 = "db/migration/V2_0_0_030__outbox_indexes.sql";
    private static final String V2_0_0_040 = "db/migration/V2_0_0_040__event_record_unique.sql";

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @SpringBootConfiguration
    @ImportAutoConfiguration({DataSourceAutoConfiguration.class})
    static class TestApplication {
    }

    @Autowired
    private DataSource dataSource;

    // ---------- V2_0_0_030 outbox_event 复合索引 ----------

    @Test
    void v030AddsThreeCompositeIndexesToExistingOutboxEvent() throws Exception {
        try (Connection conn = dataSource.getConnection()) {
            // baseline: V2_0_0_010 + V2_0_0_020 完成后的 outbox_event schema
            applyOutboxBaselineSchema(conn);

            ScriptUtils.executeSqlScript(conn, new ClassPathResource(V2_0_0_030));

            assertThat(indexExists(conn, "outbox_event", "idx_outbox_state_retry")).isTrue();
            assertThat(indexExists(conn, "outbox_event", "idx_outbox_state_time")).isTrue();
            assertThat(indexExists(conn, "outbox_event", "idx_outbox_state_claim"))
                    .as("P1 修复加入：lease 过期回收专用 (state, claim_at, id)").isTrue();

            // 已有索引仍在
            assertThat(indexExists(conn, "outbox_event", "idx_event_id")).isTrue();
            assertThat(indexExists(conn, "outbox_event", "idx_outbox_worker_state")).isTrue();

            // 三个 P0-5 索引的列序正确
            assertThat(indexColumnsInOrder(conn, "outbox_event", "idx_outbox_state_retry"))
                    .containsExactly("state", "next_retry_at", "id");
            assertThat(indexColumnsInOrder(conn, "outbox_event", "idx_outbox_state_time"))
                    .containsExactly("state", "timestamp", "id");
            assertThat(indexColumnsInOrder(conn, "outbox_event", "idx_outbox_state_claim"))
                    .containsExactly("state", "claim_at", "id");
        }
    }

    // ---------- V2_0_0_040 event_record 唯一索引 ----------

    @Test
    void v040DedupsAndUpgradesToUniqueIndexWhenLegacyIndexExists() throws Exception {
        try (Connection conn = dataSource.getConnection()) {
            // baseline: 旧 schema 含非唯一 idx_event_id + 重复行
            applyEventRecordBaselineSchema(conn, /* createLegacyIndex */ true);
            seedDuplicateEventRecords(conn);

            ScriptUtils.executeSqlScript(conn, new ClassPathResource(V2_0_0_040));

            assertThat(rowCount(conn, "event_record", "event_id = 'evt-dup'"))
                    .as("重复 event_id 行已去重至 1 条").isEqualTo(1);
            assertThat(rowCount(conn, "event_record", "event_id = 'evt-distinct'")).isEqualTo(1);

            assertThat(indexExists(conn, "event_record", "idx_event_id"))
                    .as("旧非唯一索引已删除").isFalse();
            assertThat(indexExists(conn, "event_record", "uk_event_id")).isTrue();
            assertThat(isUniqueIndex(conn, "event_record", "uk_event_id"))
                    .as("uk_event_id 必须是唯一索引").isTrue();

            // 重新插入重复行应被数据库拒绝
            try (Statement s = conn.createStatement()) {
                org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        s.execute("INSERT INTO event_record (event_id, aggregate_id, event_class, raised_at) "
                                + "VALUES ('evt-dup', 'ar-violation', 'X', NOW())")
                ).hasMessageContaining("Duplicate");
            }
        }
    }

    @Test
    void v040SucceedsWhenLegacyIndexAbsent() throws Exception {
        try (Connection conn = dataSource.getConnection()) {
            // baseline: 全新部署，无 idx_event_id（模拟 Flyway baseline 在干净库上）
            applyEventRecordBaselineSchema(conn, /* createLegacyIndex */ false);

            ScriptUtils.executeSqlScript(conn, new ClassPathResource(V2_0_0_040));

            assertThat(indexExists(conn, "event_record", "uk_event_id"))
                    .as("即使旧索引不存在，uk_event_id 仍被建立").isTrue();
            assertThat(isUniqueIndex(conn, "event_record", "uk_event_id")).isTrue();
        }
    }

    // ---------- helpers ----------

    private static void applyOutboxBaselineSchema(Connection conn) throws Exception {
        try (Statement s = conn.createStatement()) {
            s.execute("DROP TABLE IF EXISTS outbox_event");
            // 反映 V2_0_0_010 + V2_0_0_020 落地后的 outbox_event 形态
            s.execute(
                    "CREATE TABLE outbox_event (" +
                    "  id            BIGINT       NOT NULL AUTO_INCREMENT," +
                    "  event_id      VARCHAR(255)," +
                    "  event_class   VARCHAR(255)," +
                    "  event_data    JSON," +
                    "  event_type    VARCHAR(32)," +
                    "  state         VARCHAR(32)  NOT NULL DEFAULT 'INIT'," +
                    "  retry_count   INT          DEFAULT 0," +
                    "  max_retries   INT          DEFAULT 3," +
                    "  next_retry_at TIMESTAMP    NULL DEFAULT NULL," +
                    "  error_message TEXT," +
                    "  worker_id     VARCHAR(255)," +
                    "  claim_at      TIMESTAMP    NULL DEFAULT NULL," +
                    "  raised_at     TIMESTAMP    NULL DEFAULT NULL," +
                    "  timestamp     TIMESTAMP    NULL DEFAULT CURRENT_TIMESTAMP," +
                    "  updated_at    TIMESTAMP    NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP," +
                    "  processed_at  TIMESTAMP    NULL DEFAULT NULL," +
                    "  PRIMARY KEY (id)," +
                    "  UNIQUE KEY idx_event_id (event_id)," +
                    "  INDEX idx_outbox_worker_state (worker_id, state)" +
                    ")"
            );
        }
    }

    private static void applyEventRecordBaselineSchema(Connection conn, boolean createLegacyIndex) throws Exception {
        try (Statement s = conn.createStatement()) {
            s.execute("DROP TABLE IF EXISTS event_record");
            String legacy = createLegacyIndex ? ", INDEX idx_event_id (event_id)" : "";
            s.execute(
                    "CREATE TABLE event_record (" +
                    "  id            BIGINT       NOT NULL AUTO_INCREMENT," +
                    "  event_id      VARCHAR(255)," +
                    "  aggregate_id  VARCHAR(255)," +
                    "  event_class   VARCHAR(255)," +
                    "  event_data    JSON," +
                    "  raised_at     TIMESTAMP    NULL DEFAULT NULL," +
                    "  event_version BIGINT," +
                    "  version       BIGINT," +
                    "  PRIMARY KEY (id)," +
                    "  INDEX idx_aggregate_id (aggregate_id)" + legacy +
                    ")"
            );
        }
    }

    private static void seedDuplicateEventRecords(Connection conn) throws Exception {
        try (Statement s = conn.createStatement()) {
            s.execute("INSERT INTO event_record (event_id, aggregate_id, event_class) VALUES "
                    + "('evt-dup', 'ar-1', 'X'), "
                    + "('evt-dup', 'ar-1', 'X'), "
                    + "('evt-dup', 'ar-1', 'X'), "
                    + "('evt-distinct', 'ar-2', 'X')");
        }
    }

    private static boolean indexExists(Connection conn, String table, String indexName) throws Exception {
        try (Statement s = conn.createStatement();
             ResultSet rs = s.executeQuery(
                     "SHOW INDEX FROM " + table + " WHERE Key_name = '" + indexName + "'")) {
            return rs.next();
        }
    }

    private static boolean isUniqueIndex(Connection conn, String table, String indexName) throws Exception {
        try (Statement s = conn.createStatement();
             ResultSet rs = s.executeQuery(
                     "SHOW INDEX FROM " + table + " WHERE Key_name = '" + indexName + "'")) {
            return rs.next() && rs.getInt("Non_unique") == 0;
        }
    }

    private static java.util.List<String> indexColumnsInOrder(Connection conn, String table, String indexName) throws Exception {
        java.util.List<String> cols = new java.util.ArrayList<>();
        // SHOW INDEX 不支持 ORDER BY，改查 information_schema
        try (Statement s = conn.createStatement();
             ResultSet rs = s.executeQuery(
                     "SELECT column_name FROM information_schema.statistics "
                             + "WHERE table_schema = DATABASE()"
                             + "  AND table_name = '" + table + "'"
                             + "  AND index_name = '" + indexName + "' "
                             + "ORDER BY seq_in_index")) {
            while (rs.next()) {
                cols.add(rs.getString("column_name"));
            }
        }
        return cols;
    }

    private static int rowCount(Connection conn, String table, String whereClause) throws Exception {
        try (Statement s = conn.createStatement();
             ResultSet rs = s.executeQuery(
                     "SELECT COUNT(*) AS c FROM " + table + " WHERE " + whereClause)) {
            rs.next();
            return rs.getInt("c");
        }
    }
}
