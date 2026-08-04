package com.orion.it.flyway;

import com.orion.it.fixture.MySqlContainerFixture;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P2-4 Flyway 引入验收（Option 1：既有库升级路径）。
 *
 * <p>直接驱动 Flyway Java API（不经 Spring Boot 自动配置），对真 MySQL 验证 baseline 策略：
 * {@code classpath:db/migration} 合并 outbox-jpa（010/020/030/050）+ orion-jpa（040/051）；
 * {@code baseline-on-migrate=true} + {@code baseline-version=2.0.0.040}。</p>
 *
 * <p>不依赖 Spring 上下文，故不受其他 IT 影响、也不触发 {@code FlywayAutoConfiguration}。
 * 「空库全量」不在 Option 1 范围（基础表由 ddl-auto 建，迁移脚本为增量 ALTER）——见验收文档设计偏差记录。</p>
 */
@Testcontainers
class FlywayBaselineIT {

    @Container
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @BeforeEach
    void cleanSlate() throws Exception {
        try (Connection conn = open(); Statement s = conn.createStatement()) {
            s.execute("DROP TABLE IF EXISTS flyway_schema_history");
            s.execute("DROP TABLE IF EXISTS outbox_event");
            s.execute("DROP TABLE IF EXISTS event_record");
            s.execute("DROP TABLE IF EXISTS received_event");
            s.execute("DROP TABLE IF EXISTS projection_checkpoint");
        }
    }

    @Test
    void existingDbWithoutHistoryBaselinesAt040AndAppliesOnly050Plus() throws Exception {
        createPreP2Schema();

        MigrateResult result = newFlyway().migrate();

        // 仅 050 + 051 + 052 + 053 + 060 + 061 + 062 被应用（010~040 ≤ baseline，跳过）
        assertThat(result.migrationsExecuted).isEqualTo(7);

        List<String> appliedSql = appliedVersions("SQL");
        assertThat(appliedSql).containsExactly(
                "2.0.0.050",
                "2.0.0.051",
                "2.0.0.052",
                "2.0.0.053",
                "2.0.0.060",
                "2.0.0.061",
                "2.0.0.062");
        assertThat(appliedSql).doesNotContain("2.0.0.010", "2.0.0.020", "2.0.0.030", "2.0.0.040");

        // baseline 标记落在 2.0.0.040
        assertThat(appliedVersions("BASELINE")).containsExactly("2.0.0.040");

        // 050/051/052 真实生效：outbox_event 改名 + 新列 + stream 列，event_record 新列
        assertThat(columnExists("outbox_event", "event_kind")).isTrue();
        assertThat(columnExists("outbox_event", "event_type")).isTrue();
        assertThat(columnExists("outbox_event", "schema_version")).isTrue();
        assertThat(columnExists("outbox_event", "stream_id")).isTrue();
        assertThat(columnExists("outbox_event", "sequence_no")).isTrue();
        assertThat(columnExists("outbox_event", "channel")).isTrue();
        assertThat(columnExists("outbox_event", "transport_target")).isTrue();
        assertThat(columnExists("outbox_event", "topic")).isTrue();
        assertThat(columnExists("outbox_event", "origin_consumer_id")).isTrue();
        assertThat(columnIsNullable("outbox_event", "event_id")).isFalse();
        assertThat(columnIsNullable("outbox_event", "channel")).isFalse();
        assertThat(indexExists("outbox_event", "idx_event_id")).isFalse();
        assertThat(hasUniqueIndex("outbox_event", List.of("event_id", "channel"))).isTrue();
        assertThat(checkConstraintExists("outbox_event", "ck_outbox_event_event_id_not_blank")).isTrue();
        assertThat(columnExists("event_record", "event_type")).isTrue();
        assertThat(columnExists("event_record", "schema_version")).isTrue();
    }

    @Test
    void dbWithHistorySecondMigrateIsNoop() throws Exception {
        createPreP2Schema();

        // 首次迁移建立 history（baseline@040 + 050 + 051 + 052 + 053 + 060 + 061 + 062）
        assertThat(newFlyway().migrate().migrationsExecuted).isEqualTo(7);

        // 已有 flyway_schema_history 的库再次迁移：无待应用，不重跑
        MigrateResult second = newFlyway().migrate();
        assertThat(second.migrationsExecuted).isZero();
    }

    private Flyway newFlyway() {
        return Flyway.configure()
                .dataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword())
                .locations("classpath:db/migration")
                .baselineOnMigrate(true)
                .baselineVersion("2.0.0.040")
                .load();
    }

    /** 模拟 P1 既有库：ddl-auto 建的基础表（outbox_event 含 event_type 枚举列，event_record 无新列），无 flyway history。 */
    private void createPreP2Schema() throws Exception {
        try (Connection conn = open(); Statement s = conn.createStatement()) {
            s.execute("""
                    CREATE TABLE outbox_event (
                        id          BIGINT       NOT NULL AUTO_INCREMENT,
                        event_id    VARCHAR(255),
                        event_class VARCHAR(255),
                        event_data  JSON,
                        event_type  VARCHAR(32),
                        state       VARCHAR(32)  NOT NULL DEFAULT 'INIT',
                        PRIMARY KEY (id),
                        UNIQUE KEY idx_event_id (event_id)
                    )
                    """);
            s.execute("""
                    CREATE TABLE event_record (
                        id           BIGINT       NOT NULL AUTO_INCREMENT,
                        event_id     VARCHAR(255),
                        aggregate_id VARCHAR(255),
                        event_class  VARCHAR(255),
                        event_data   JSON,
                        PRIMARY KEY (id),
                        UNIQUE KEY uk_event_id (event_id)
                    )
                    """);
            s.execute("""
                    CREATE TABLE received_event (
                        id          BIGINT       NOT NULL AUTO_INCREMENT,
                        event_id    VARCHAR(255),
                        event_class VARCHAR(255),
                        event_data  JSON,
                        PRIMARY KEY (id),
                        UNIQUE KEY idx_event_id (event_id)
                    )
                    """);
        }
    }

    private List<String> appliedVersions(String type) throws Exception {
        List<String> versions = new ArrayList<>();
        try (Connection conn = open();
             Statement s = conn.createStatement();
             ResultSet rs = s.executeQuery(
                     "SELECT version FROM flyway_schema_history WHERE type='" + type
                             + "' AND version IS NOT NULL ORDER BY installed_rank")) {
            while (rs.next()) {
                versions.add(rs.getString("version"));
            }
        }
        return versions;
    }

    private boolean columnExists(String table, String column) throws Exception {
        try (Connection conn = open();
             Statement s = conn.createStatement();
             ResultSet rs = s.executeQuery("SHOW COLUMNS FROM " + table + " LIKE '" + column + "'")) {
            return rs.next();
        }
    }

    private boolean columnIsNullable(String table, String column) throws Exception {
        try (Connection conn = open();
             Statement s = conn.createStatement();
             ResultSet rs = s.executeQuery("""
                     SELECT is_nullable
                     FROM information_schema.columns
                     WHERE table_schema = DATABASE()
                       AND table_name = '%s'
                       AND column_name = '%s'
                     """.formatted(table, column))) {
            return rs.next() && "YES".equals(rs.getString(1));
        }
    }

    private boolean indexExists(String table, String index) throws Exception {
        try (Connection conn = open();
             Statement s = conn.createStatement();
             ResultSet rs = s.executeQuery("""
                     SELECT COUNT(*)
                     FROM information_schema.statistics
                     WHERE table_schema = DATABASE()
                       AND table_name = '%s'
                       AND index_name = '%s'
                     """.formatted(table, index))) {
            return rs.next() && rs.getInt(1) > 0;
        }
    }

    private boolean hasUniqueIndex(String table, List<String> expectedColumns) throws Exception {
        try (Connection conn = open();
             Statement indexes = conn.createStatement();
             ResultSet names = indexes.executeQuery("""
                     SELECT index_name
                     FROM information_schema.statistics
                     WHERE table_schema = DATABASE()
                       AND table_name = '%s'
                       AND non_unique = 0
                     GROUP BY index_name
                     """.formatted(table))) {
            while (names.next()) {
                String indexName = names.getString(1);
                if (indexColumns(conn, table, indexName).equals(expectedColumns)) {
                    return true;
                }
            }
            return false;
        }
    }

    private List<String> indexColumns(Connection conn, String table, String indexName) throws Exception {
        List<String> columns = new ArrayList<>();
        try (Statement s = conn.createStatement();
             ResultSet rs = s.executeQuery("""
                     SELECT column_name
                     FROM information_schema.statistics
                     WHERE table_schema = DATABASE()
                       AND table_name = '%s'
                       AND index_name = '%s'
                     ORDER BY seq_in_index
                     """.formatted(table, indexName))) {
            while (rs.next()) {
                columns.add(rs.getString(1));
            }
        }
        return columns;
    }

    private boolean checkConstraintExists(String table, String constraint) throws Exception {
        try (Connection conn = open();
             Statement s = conn.createStatement();
             ResultSet rs = s.executeQuery("""
                     SELECT COUNT(*)
                     FROM information_schema.table_constraints
                     WHERE constraint_schema = DATABASE()
                       AND table_name = '%s'
                       AND constraint_name = '%s'
                       AND constraint_type = 'CHECK'
                     """.formatted(table, constraint))) {
            return rs.next() && rs.getInt(1) == 1;
        }
    }

    private Connection open() throws Exception {
        return DriverManager.getConnection(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
    }
}
