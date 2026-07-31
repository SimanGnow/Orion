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
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** True-MySQL contract for the U1 expand-only Outbox delivery snapshot migration. */
@SpringBootTest(classes = OutboxDeliverySnapshotMigrationIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class OutboxDeliverySnapshotMigrationIT {

    private static final String SCRIPT = "db/migration/V2_0_0_061__outbox_delivery_snapshot.sql";

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @SpringBootConfiguration
    @ImportAutoConfiguration(DataSourceAutoConfiguration.class)
    static class TestApplication {
    }

    @Autowired
    private DataSource dataSource;

    @BeforeEach
    void resetTable() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            exec(connection, "DROP TABLE IF EXISTS outbox_event");
            applyPostV052Baseline(connection);
        }
    }

    @Test
    void expandBackfillsMixedRowsAndPreservesOldWriterAndUniqueKey() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            seedMixedRows(connection);
            applyMigrationWhenPresent(connection);

            assertSnapshotColumn(connection, "channel", 16);
            assertSnapshotColumn(connection, "transport_target", 16);
            assertSnapshotColumn(connection, "topic", 255);
            assertSnapshotColumn(connection, "origin_consumer_id", 255);

            assertThat(scalar(connection,
                    "SELECT channel FROM outbox_event WHERE event_id='domain-1'"))
                    .isEqualTo("LOCAL");
            assertThat(scalar(connection,
                    "SELECT channel FROM outbox_event WHERE event_id='integration-1'"))
                    .isEqualTo("DISTRIBUTED");
            assertThat(scalar(connection,
                    "SELECT state FROM outbox_event WHERE event_id='integration-1'"))
                    .isEqualTo("FAILED");
            assertThat(scalar(connection, "SELECT COUNT(*) FROM outbox_event")).isEqualTo("2");

            // A rolling-upgrade 2.2 writer omits all new columns; expand must keep that write legal.
            exec(connection, """
                    INSERT INTO outbox_event
                        (event_id, event_class, event_data, event_kind, event_type, state)
                    VALUES
                        ('old-writer-1', 'LegacyEvent', JSON_OBJECT(), 'DOMAIN', 'legacy.event', 'INIT')
                    """);
            assertThat(scalar(connection,
                    "SELECT channel FROM outbox_event WHERE event_id='old-writer-1'"))
                    .isNull();

            assertThat(indexColumns(connection, "idx_event_id")).containsExactly("event_id");
            assertThat(indexIsUnique(connection, "idx_event_id")).isTrue();
            assertThat(hasUniqueIndex(connection, List.of("event_id", "channel"))).isFalse();
            assertThatThrownBy(() -> exec(connection, """
                    INSERT INTO outbox_event
                        (event_id, event_class, event_data, event_kind, event_type, state)
                    VALUES
                        ('domain-1', 'DuplicateEvent', JSON_OBJECT(), 'DOMAIN', 'duplicate.event', 'INIT')
                    """))
                    .isInstanceOf(SQLException.class);
        }
    }

    @Test
    void expandRollbackDropsOnlySnapshotColumns() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            applyMigrationWhenPresent(connection);
            assertThat(columnExists(connection, "channel")).isTrue();

            exec(connection, """
                    ALTER TABLE outbox_event
                      DROP COLUMN channel,
                      DROP COLUMN transport_target,
                      DROP COLUMN topic,
                      DROP COLUMN origin_consumer_id
                    """);

            assertThat(columnExists(connection, "channel")).isFalse();
            assertThat(columnExists(connection, "transport_target")).isFalse();
            assertThat(columnExists(connection, "topic")).isFalse();
            assertThat(columnExists(connection, "origin_consumer_id")).isFalse();
            assertThat(indexColumns(connection, "idx_event_id")).containsExactly("event_id");
            assertThat(indexIsUnique(connection, "idx_event_id")).isTrue();
        }
    }

    private static void applyPostV052Baseline(Connection connection) throws Exception {
        exec(connection, """
                CREATE TABLE outbox_event (
                    id             BIGINT       NOT NULL AUTO_INCREMENT,
                    event_id       VARCHAR(255),
                    event_class    VARCHAR(255),
                    event_data     JSON,
                    event_kind     VARCHAR(32),
                    event_type     VARCHAR(255),
                    schema_version INT          NOT NULL DEFAULT 1,
                    stream_id      VARCHAR(255),
                    sequence_no    BIGINT       NOT NULL DEFAULT 0,
                    state          VARCHAR(32)  NOT NULL DEFAULT 'INIT',
                    PRIMARY KEY (id),
                    UNIQUE KEY idx_event_id (event_id),
                    KEY idx_outbox_stream (stream_id, sequence_no)
                )
                """);
    }

    private static void seedMixedRows(Connection connection) throws Exception {
        exec(connection, """
                INSERT INTO outbox_event
                    (event_id, event_class, event_data, event_kind, event_type, stream_id, state)
                VALUES
                    ('domain-1', 'DomainEvent', JSON_OBJECT('name', 'domain'), 'DOMAIN',
                     'sample.domain', 'aggregate-1', 'SUCCEED'),
                    ('integration-1', 'IntegrationEvent', JSON_OBJECT('name', 'integration'), 'INTEGRATION',
                     'sample.integration', 'integration-1', 'FAILED')
                """);
    }

    private static void applyMigrationWhenPresent(Connection connection) {
        ClassPathResource migration = new ClassPathResource(SCRIPT);
        if (migration.exists()) {
            ScriptUtils.executeSqlScript(connection, migration);
        }
    }

    private static void assertSnapshotColumn(Connection connection, String name, long length) throws Exception {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT IS_NULLABLE, CHARACTER_MAXIMUM_LENGTH
                     FROM information_schema.columns
                     WHERE table_schema = DATABASE()
                       AND table_name = 'outbox_event'
                       AND column_name = '%s'
                     """.formatted(name))) {
            assertThat(result.next()).as(name + " column should exist").isTrue();
            assertThat(result.getString("IS_NULLABLE")).isEqualTo("YES");
            assertThat(result.getLong("CHARACTER_MAXIMUM_LENGTH")).isEqualTo(length);
        }
    }

    private static boolean columnExists(Connection connection, String column) throws Exception {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SHOW COLUMNS FROM outbox_event LIKE '" + column + "'")) {
            return result.next();
        }
    }

    private static List<String> indexColumns(Connection connection, String indexName) throws Exception {
        List<String> columns = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT column_name
                     FROM information_schema.statistics
                     WHERE table_schema = DATABASE()
                       AND table_name = 'outbox_event'
                       AND index_name = '%s'
                     ORDER BY seq_in_index
                     """.formatted(indexName))) {
            while (result.next()) {
                columns.add(result.getString("column_name"));
            }
        }
        return columns;
    }

    private static boolean indexIsUnique(Connection connection, String indexName) throws Exception {
        return "0".equals(scalar(connection, """
                SELECT non_unique
                FROM information_schema.statistics
                WHERE table_schema = DATABASE()
                  AND table_name = 'outbox_event'
                  AND index_name = '%s'
                LIMIT 1
                """.formatted(indexName)));
    }

    private static boolean hasUniqueIndex(Connection connection, List<String> expectedColumns) throws Exception {
        try (Statement statement = connection.createStatement();
             ResultSet indexes = statement.executeQuery("""
                     SELECT index_name
                     FROM information_schema.statistics
                     WHERE table_schema = DATABASE()
                       AND table_name = 'outbox_event'
                       AND non_unique = 0
                     GROUP BY index_name
                     """)) {
            while (indexes.next()) {
                if (indexColumns(connection, indexes.getString("index_name")).equals(expectedColumns)) {
                    return true;
                }
            }
            return false;
        }
    }

    private static String scalar(Connection connection, String sql) throws Exception {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            return result.next() ? result.getString(1) : null;
        }
    }

    private static void exec(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
