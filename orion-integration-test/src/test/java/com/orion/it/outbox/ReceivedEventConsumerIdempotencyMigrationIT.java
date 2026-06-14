package com.orion.it.outbox;

import com.orion.it.fixture.MySqlContainerFixture;
import org.junit.jupiter.api.BeforeEach;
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
 * P2-7 迁移脚本验证（真 MySQL + ScriptUtils）：{@code V2_0_0_053} 给 received_event 加 consumer_id（回填
 * {@code __default__}）、按 (consumer_id, event_id) 去重保留最小 id、单列唯一索引 idx_event_id 换为复合唯一索引
 * uk_received_consumer_event。覆盖「旧索引不存在（可造重复 event_id）」与「旧唯一索引存在（真升级路径）」两场景。
 */
@SpringBootTest(classes = ReceivedEventConsumerIdempotencyMigrationIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ReceivedEventConsumerIdempotencyMigrationIT {

    private static final String SCRIPT = "db/migration/V2_0_0_053__received_event_consumer_idempotency.sql";

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @SpringBootConfiguration
    @ImportAutoConfiguration({DataSourceAutoConfiguration.class})
    static class TestApplication {
    }

    @Autowired
    private DataSource dataSource;

    @BeforeEach
    void cleanSlate() throws Exception {
        try (Connection conn = dataSource.getConnection()) {
            exec(conn, "DROP TABLE IF EXISTS received_event");
        }
    }

    @Test
    void dedupesByConsumerEventAndAddsCompositeUniqueWhenLegacyIndexAbsent() throws Exception {
        try (Connection conn = dataSource.getConnection()) {
            // 无 idx_event_id → 可造重复 event_id 以验证去重
            baseline(conn, false);
            exec(conn, "INSERT INTO received_event (event_id, event_class) VALUES ('evt-dup', 'X')");   // id 1
            exec(conn, "INSERT INTO received_event (event_id, event_class) VALUES ('evt-dup', 'X')");   // id 2（重复）
            exec(conn, "INSERT INTO received_event (event_id, event_class) VALUES ('evt-uniq', 'X')");  // id 3

            ScriptUtils.executeSqlScript(conn, new ClassPathResource(SCRIPT));

            // consumer_id 加列 + 回填 '__default__'
            assertThat(columnExists(conn, "consumer_id")).as("consumer_id 列应存在").isTrue();
            assertThat(scalar(conn, "SELECT consumer_id FROM received_event WHERE event_id='evt-uniq'"))
                    .isEqualTo("__default__");
            // 去重保留最小 id：evt-dup 仅剩 id=1
            assertThat(scalar(conn, "SELECT COUNT(*) FROM received_event WHERE event_id='evt-dup'")).isEqualTo("1");
            assertThat(scalar(conn, "SELECT MIN(id) FROM received_event WHERE event_id='evt-dup'")).isEqualTo("1");
            // 复合唯一索引建成
            assertThat(indexExists(conn, "uk_received_consumer_event")).as("复合唯一索引应存在").isTrue();
        }
    }

    @Test
    void dropsLegacyUniqueIndexAndAddsCompositeWhenPresent() throws Exception {
        try (Connection conn = dataSource.getConnection()) {
            // 真升级路径：旧单列唯一索引 idx_event_id 存在
            baseline(conn, true);
            exec(conn, "INSERT INTO received_event (event_id, event_class) VALUES ('evt-1', 'X')");
            exec(conn, "INSERT INTO received_event (event_id, event_class) VALUES ('evt-2', 'X')");

            ScriptUtils.executeSqlScript(conn, new ClassPathResource(SCRIPT));

            assertThat(columnExists(conn, "consumer_id")).isTrue();
            assertThat(indexExists(conn, "idx_event_id")).as("旧单列唯一索引应被删除").isFalse();
            assertThat(indexExists(conn, "uk_received_consumer_event")).as("复合唯一索引应存在").isTrue();
        }
    }

    /** 升级前 received_event；{@code withUniqueIndex} 决定是否带旧单列唯一索引 idx_event_id。 */
    private static void baseline(Connection conn, boolean withUniqueIndex) throws Exception {
        String uniqueKey = withUniqueIndex ? ", UNIQUE KEY idx_event_id (event_id)" : "";
        exec(conn, """
                CREATE TABLE received_event (
                    id          BIGINT NOT NULL AUTO_INCREMENT,
                    event_id    VARCHAR(255),
                    event_class VARCHAR(255),
                    event_data  JSON,
                    PRIMARY KEY (id)%s
                )
                """.formatted(uniqueKey));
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
             ResultSet rs = s.executeQuery("SHOW COLUMNS FROM received_event LIKE '" + column + "'")) {
            return rs.next();
        }
    }

    private static boolean indexExists(Connection conn, String indexName) throws Exception {
        try (Statement s = conn.createStatement();
             ResultSet rs = s.executeQuery("SHOW INDEX FROM received_event WHERE Key_name = '" + indexName + "'")) {
            return rs.next();
        }
    }
}
