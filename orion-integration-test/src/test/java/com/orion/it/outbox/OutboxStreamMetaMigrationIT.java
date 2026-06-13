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
 * P2-6 迁移脚本验证（真 MySQL + ScriptUtils）：{@code V2_0_0_052} 为 outbox_event 增加
 * stream_id / sequence_no（write-only reservation），历史行 stream_id 回填 = event_id、sequence_no = 0，
 * 并建 idx_outbox_stream。与 {@link OutboxMigrationIT} 同范式：仅 {@link DataSourceAutoConfiguration}。
 */
@SpringBootTest(classes = OutboxStreamMetaMigrationIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class OutboxStreamMetaMigrationIT {

    private static final String SCRIPT = "db/migration/V2_0_0_052__outbox_stream_meta.sql";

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
    void streamMetaMigrationBackfillsStreamIdAndAddsIndex() throws Exception {
        try (Connection conn = dataSource.getConnection()) {
            applyBaseline(conn);
            seedRows(conn);

            ScriptUtils.executeSqlScript(conn, new ClassPathResource(SCRIPT));

            // stream_id 列存在，历史行回填 = event_id
            assertThat(columnExists(conn, "stream_id")).as("stream_id 列应存在").isTrue();
            assertThat(scalar(conn, "SELECT stream_id FROM outbox_event WHERE event_id='evt-1'")).isEqualTo("evt-1");
            assertThat(scalar(conn, "SELECT stream_id FROM outbox_event WHERE event_id='evt-2'")).isEqualTo("evt-2");

            // sequence_no 列存在，既有行取默认 0
            assertThat(columnExists(conn, "sequence_no")).as("sequence_no 列应存在").isTrue();
            assertThat(scalar(conn, "SELECT sequence_no FROM outbox_event WHERE event_id='evt-1'")).isEqualTo("0");

            // 预留索引建成
            assertThat(indexExists(conn, "idx_outbox_stream")).as("idx_outbox_stream 索引应存在").isTrue();
        }
    }

    /** 升级前 outbox_event：无 stream_id / sequence_no。 */
    private static void applyBaseline(Connection conn) throws Exception {
        exec(conn, """
                CREATE TABLE outbox_event (
                    id          BIGINT       NOT NULL AUTO_INCREMENT,
                    event_id    VARCHAR(255),
                    event_class VARCHAR(255),
                    state       VARCHAR(32)  NOT NULL DEFAULT 'INIT',
                    PRIMARY KEY (id),
                    UNIQUE KEY idx_event_id (event_id)
                )
                """);
    }

    private static void seedRows(Connection conn) throws Exception {
        exec(conn, "INSERT INTO outbox_event (event_id, event_class, state) VALUES ('evt-1', 'X', 'INIT')");
        exec(conn, "INSERT INTO outbox_event (event_id, event_class, state) VALUES ('evt-2', 'X', 'SUCCEED')");
    }

    private static void exec(Connection conn, String sql) throws Exception {
        try (Statement s = conn.createStatement()) {
            s.execute(sql);
        }
    }

    private static String scalar(Connection conn, String sql) throws Exception {
        try (Statement s = conn.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            return rs.next() ? rs.getString(1) : null;
        }
    }

    private static boolean columnExists(Connection conn, String column) throws Exception {
        try (Statement s = conn.createStatement();
             ResultSet rs = s.executeQuery("SHOW COLUMNS FROM outbox_event LIKE '" + column + "'")) {
            return rs.next();
        }
    }

    private static boolean indexExists(Connection conn, String indexName) throws Exception {
        try (Statement s = conn.createStatement();
             ResultSet rs = s.executeQuery("SHOW INDEX FROM outbox_event WHERE Key_name = '" + indexName + "'")) {
            return rs.next();
        }
    }
}
