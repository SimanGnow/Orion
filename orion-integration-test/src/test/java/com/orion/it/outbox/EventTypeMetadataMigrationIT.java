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
 * P2-4 迁移脚本验证（真 MySQL + ScriptUtils）：
 * <ul>
 *   <li>{@code V2_0_0_050}：outbox_event 的 event_type 枚举列改名 event_kind（DOMAIN/INTEGRATION 数据无损）
 *       + 新增业务 event_type / schema_version 列；</li>
 *   <li>{@code V2_0_0_051}：event_record 新增 event_type / schema_version 列。</li>
 * </ul>
 * 与 {@link OutboxMigrationIT} 同范式：仅 {@link DataSourceAutoConfiguration}，不触发 Flyway/JPA 自动配置。
 */
@SpringBootTest(classes = EventTypeMetadataMigrationIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class EventTypeMetadataMigrationIT {

    private static final String OUTBOX_SCRIPT = "db/migration/V2_0_0_050__outbox_event_type.sql";
    private static final String EVENT_RECORD_SCRIPT = "db/migration/V2_0_0_051__event_record_event_type.sql";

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
    void outboxMigrationRenamesEventTypeToEventKindAndAddsBusinessColumns() throws Exception {
        try (Connection conn = dataSource.getConnection()) {
            applyOutboxBaseline(conn);
            seedOutboxRows(conn);

            ScriptUtils.executeSqlScript(conn, new ClassPathResource(OUTBOX_SCRIPT));

            // 1. 枚举语义改名 event_kind，DOMAIN/INTEGRATION 数据无损
            assertThat(columnExists(conn, "outbox_event", "event_kind")).as("event_kind 列应存在").isTrue();
            assertThat(scalar(conn, "SELECT event_kind FROM outbox_event WHERE event_id='evt-domain'"))
                    .isEqualTo("DOMAIN");
            assertThat(scalar(conn, "SELECT event_kind FROM outbox_event WHERE event_id='evt-integration'"))
                    .isEqualTo("INTEGRATION");

            // 2. 新业务 event_type 列存在且为 VARCHAR(128)，历史行 NULL（读回退 event_class）
            assertThat(columnType(conn, "outbox_event", "event_type")).containsIgnoringCase("varchar(128)");
            assertThat(scalar(conn, "SELECT event_type FROM outbox_event WHERE event_id='evt-domain'")).isNull();

            // 3. schema_version 列存在，历史行取默认 1
            assertThat(columnExists(conn, "outbox_event", "schema_version")).as("schema_version 列应存在").isTrue();
            assertThat(scalar(conn, "SELECT schema_version FROM outbox_event WHERE event_id='evt-domain'"))
                    .isEqualTo("1");
        }
    }

    @Test
    void eventRecordMigrationAddsEventTypeAndSchemaVersion() throws Exception {
        try (Connection conn = dataSource.getConnection()) {
            applyEventRecordBaseline(conn);

            ScriptUtils.executeSqlScript(conn, new ClassPathResource(EVENT_RECORD_SCRIPT));

            assertThat(columnType(conn, "event_record", "event_type")).containsIgnoringCase("varchar(128)");
            assertThat(columnExists(conn, "event_record", "schema_version")).as("schema_version 列应存在").isTrue();
            // 历史行（脚本前插入）schema_version 取默认 1
            assertThat(scalar(conn, "SELECT schema_version FROM event_record WHERE event_id='rec-1'"))
                    .isEqualTo("1");
        }
    }

    /** 升级前 outbox_event：含 event_type 枚举列（DOMAIN/INTEGRATION），无 event_kind / schema_version。 */
    private static void applyOutboxBaseline(Connection conn) throws Exception {
        exec(conn, """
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
    }

    private static void seedOutboxRows(Connection conn) throws Exception {
        exec(conn, "INSERT INTO outbox_event (event_id, event_class, event_type, state) "
                + "VALUES ('evt-domain', 'com.acme.OrderCreated', 'DOMAIN', 'INIT')");
        exec(conn, "INSERT INTO outbox_event (event_id, event_class, event_type, state) "
                + "VALUES ('evt-integration', 'com.acme.OrderShipped', 'INTEGRATION', 'SUCCEED')");
    }

    /** 升级前 event_record：无 event_type / schema_version。 */
    private static void applyEventRecordBaseline(Connection conn) throws Exception {
        exec(conn, """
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
        exec(conn, "INSERT INTO event_record (event_id, aggregate_id, event_class) "
                + "VALUES ('rec-1', 'agg-1', 'com.acme.OrderCreated')");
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

    private static boolean columnExists(Connection conn, String table, String column) throws Exception {
        try (Statement s = conn.createStatement();
             ResultSet rs = s.executeQuery("SHOW COLUMNS FROM " + table + " LIKE '" + column + "'")) {
            return rs.next();
        }
    }

    private static String columnType(Connection conn, String table, String column) throws Exception {
        try (Statement s = conn.createStatement();
             ResultSet rs = s.executeQuery("SHOW COLUMNS FROM " + table + " LIKE '" + column + "'")) {
            return rs.next() ? rs.getString("Type") : null;
        }
    }
}
