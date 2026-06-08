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
 * V2_0_0_010 迁移脚本验证：在真实 MySQL 上模拟「升级前 baseline 表 + 历史 PREPARED 数据」
 * → 执行迁移脚本 → 验证状态值改写、新列添加、新索引存在。
 * <p>
 * 与 {@link OutboxStateMachineIT} 互补：后者验证状态机正确性，本测试验证「真升级路径」。
 */
@SpringBootTest(classes = OutboxMigrationIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class OutboxMigrationIT {

    private static final String MIGRATION_PATH = "db/migration/V2_0_0_010__outbox_processing_state.sql";

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @SpringBootConfiguration
    @ImportAutoConfiguration({DataSourceAutoConfiguration.class})
    static class TestApplication {
    }

    @Autowired
    private DataSource dataSource;

    @Test
    void migrationRenamesPreparedToProcessingAndAddsClaimColumns() throws Exception {
        try (Connection conn = dataSource.getConnection()) {
            // 1. Baseline：升级前的 outbox_event 表（无 worker_id / claim_at）
            applyBaselineSchema(conn);
            seedRows(conn);

            // 2. 执行 V2_0_0_010 迁移脚本
            ScriptUtils.executeSqlScript(conn, new ClassPathResource(MIGRATION_PATH));

            // 3. 历史 PREPARED 已改写为 PROCESSING
            assertThat(readState(conn, "evt-prepared")).isEqualTo("PROCESSING");

            // 4. 非 PREPARED 行不受影响
            assertThat(readState(conn, "evt-init")).isEqualTo("INIT");
            assertThat(readState(conn, "evt-succeed")).isEqualTo("SUCCEED");
            assertThat(readState(conn, "evt-failed")).isEqualTo("FAILED");

            // 5. 新列 worker_id / claim_at 已添加
            assertThat(columnExists(conn, "worker_id")).as("worker_id 列应存在").isTrue();
            assertThat(columnExists(conn, "claim_at")).as("claim_at 列应存在").isTrue();

            // 6. 新索引 idx_outbox_worker_state 已建立
            assertThat(indexExists(conn, "idx_outbox_worker_state"))
                    .as("idx_outbox_worker_state 索引应存在").isTrue();
        }
    }

    private static void applyBaselineSchema(Connection conn) throws Exception {
        try (Statement s = conn.createStatement()) {
            s.execute("""
                    CREATE TABLE outbox_event (
                        id            BIGINT       NOT NULL AUTO_INCREMENT,
                        event_id      VARCHAR(255),
                        event_class   VARCHAR(255),
                        event_data    JSON,
                        event_type    VARCHAR(32),
                        state         VARCHAR(32)  NOT NULL DEFAULT 'INIT',
                        retry_count   INT          DEFAULT 0,
                        max_retries   INT          DEFAULT 3,
                        next_retry_at TIMESTAMP    NULL DEFAULT NULL,
                        error_message TEXT,
                        raised_at     TIMESTAMP    NULL DEFAULT NULL,
                        timestamp     TIMESTAMP    NULL DEFAULT CURRENT_TIMESTAMP,
                        updated_at    TIMESTAMP    NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                        processed_at  TIMESTAMP    NULL DEFAULT NULL,
                        PRIMARY KEY (id),
                        UNIQUE KEY idx_event_id (event_id)
                    )
                    """);
        }
    }

    private static void seedRows(Connection conn) throws Exception {
        try (Statement s = conn.createStatement()) {
            s.execute("INSERT INTO outbox_event (event_id, event_class, event_type, state) "
                    + "VALUES ('evt-prepared', 'X', 'INTEGRATION', 'PREPARED')");
            s.execute("INSERT INTO outbox_event (event_id, event_class, event_type, state) "
                    + "VALUES ('evt-init', 'X', 'INTEGRATION', 'INIT')");
            s.execute("INSERT INTO outbox_event (event_id, event_class, event_type, state) "
                    + "VALUES ('evt-succeed', 'X', 'INTEGRATION', 'SUCCEED')");
            s.execute("INSERT INTO outbox_event (event_id, event_class, event_type, state) "
                    + "VALUES ('evt-failed', 'X', 'INTEGRATION', 'FAILED')");
        }
    }

    private static String readState(Connection conn, String eventId) throws Exception {
        try (Statement s = conn.createStatement();
             ResultSet rs = s.executeQuery(
                     "SELECT state FROM outbox_event WHERE event_id = '" + eventId + "'")) {
            if (!rs.next()) {
                return null;
            }
            return rs.getString("state");
        }
    }

    private static boolean columnExists(Connection conn, String column) throws Exception {
        try (Statement s = conn.createStatement();
             ResultSet rs = s.executeQuery(
                     "SHOW COLUMNS FROM outbox_event LIKE '" + column + "'")) {
            return rs.next();
        }
    }

    private static boolean indexExists(Connection conn, String indexName) throws Exception {
        try (Statement s = conn.createStatement();
             ResultSet rs = s.executeQuery(
                     "SHOW INDEX FROM outbox_event WHERE Key_name = '" + indexName + "'")) {
            return rs.next();
        }
    }
}
