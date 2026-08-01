package com.orion.it.outbox;

import com.orion.it.fixture.MySqlContainerFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Resource-level contract for the irreversible U2 Outbox delivery migration. */
@Testcontainers
class OutboxDeliveryContractMigrationIT {

    private static final String PREFLIGHT = "db/operations/u2_outbox_contract_preflight.sql";
    private static final String EXPAND_MIGRATION = "db/migration/V2_0_0_061__outbox_delivery_snapshot.sql";
    private static final String MIGRATION = "db/migration/V2_0_0_062__outbox_delivery_contract.sql";

    @Container
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @BeforeEach
    void resetTable() throws Exception {
        try (Connection connection = open()) {
            exec(connection, "DROP TABLE IF EXISTS outbox_event");
            createPreV061Table(connection);
            apply(connection, EXPAND_MIGRATION);
        }
    }

    @Test
    void resourcesDeclarePreflightAndPerChannelIdentityContract() throws IOException {
        ClassPathResource preflight = new ClassPathResource(PREFLIGHT);
        ClassPathResource migration = new ClassPathResource(MIGRATION);

        assertThat(preflight.exists()).as("U2 operational preflight").isTrue();
        assertThat(migration.exists()).as("V062 contract migration").isTrue();

        String preflightSql = new String(preflight.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String migrationSql = new String(migration.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

        assertThat(preflightSql)
                .contains("event_id")
                .contains("channel")
                .contains("transport_target")
                .contains("topic")
                .contains("INIT")
                .contains("PROCESSING")
                .contains("FAILED");
        assertThat(migrationSql)
                .contains("event_id IS NOT NULL")
                .contains("channel IS NOT NULL")
                .contains("MODIFY COLUMN event_id VARCHAR(255) NOT NULL")
                .contains("MODIFY COLUMN channel VARCHAR(16) NOT NULL")
                .contains("DROP INDEX idx_event_id")
                .contains("uk_outbox_event_channel")
                .contains("ck_outbox_event_event_id_not_blank")
                .contains("(event_id, channel)");
    }

    @Test
    void invalidIdentityAbortsBeforeReplacingTheLegacyUniqueKey() throws Exception {
        try (Connection connection = open()) {
            exec(connection, """
                    INSERT INTO outbox_event
                        (event_id, event_class, event_data, event_kind, event_type, state)
                    VALUES
                        (NULL, 'BrokenEvent', JSON_OBJECT(), 'DOMAIN', 'broken.event', 'INIT')
                    """);

            assertThatThrownBy(() -> apply(connection, MIGRATION))
                    .isInstanceOf(RuntimeException.class);

            assertThat(indexColumns(connection, "idx_event_id")).containsExactly("event_id");
            assertThat(hasUniqueIndex(connection, List.of("event_id", "channel"))).isFalse();
            assertThat(columnNullable(connection, "event_id")).isTrue();
        }
    }

    @Test
    void tabAndLineBreakOnlyIdentityAbortsBeforeReplacingTheLegacyUniqueKey() throws Exception {
        try (Connection connection = open();
             PreparedStatement statement = connection.prepareStatement("""
                     INSERT INTO outbox_event
                         (event_id, event_class, event_data, event_kind, event_type, state)
                     VALUES
                         (?, 'BrokenEvent', JSON_OBJECT(), 'DOMAIN', 'broken.event', 'INIT')
                     """)) {
            statement.setString(1, "\t\n");
            statement.executeUpdate();

            assertThatThrownBy(() -> apply(connection, MIGRATION))
                    .isInstanceOf(RuntimeException.class);

            assertThat(indexColumns(connection, "idx_event_id")).containsExactly("event_id");
            assertThat(hasUniqueIndex(connection, List.of("event_id", "channel"))).isFalse();
            assertThat(columnNullable(connection, "event_id")).isTrue();
        }
    }

    @Test
    void incompleteNonTerminalDistributedSnapshotAbortsBeforeReplacingTheLegacyUniqueKey() throws Exception {
        try (Connection connection = open()) {
            exec(connection, """
                    INSERT INTO outbox_event
                        (event_id, event_class, event_data, event_kind, event_type, state)
                    VALUES
                        ('missing-snapshot', 'LegacyIntegrationEvent', JSON_OBJECT(), 'INTEGRATION',
                         'broken.distributed', 'FAILED')
                    """);

            assertThatThrownBy(() -> apply(connection, MIGRATION))
                    .isInstanceOf(RuntimeException.class);

            assertThat(indexColumns(connection, "idx_event_id")).containsExactly("event_id");
            assertThat(hasUniqueIndex(connection, List.of("event_id", "channel"))).isFalse();
        }
    }

    @Test
    void cleanRowsReceiveCompositeIdentityAndRejectBlankOrDuplicateKeys() throws Exception {
        try (Connection connection = open()) {
            exec(connection, """
                    INSERT INTO outbox_event
                        (event_id, event_class, event_data, event_kind, event_type, state)
                    VALUES
                        ('late-local', 'LegacyDomainEvent', JSON_OBJECT(), 'DOMAIN', 'legacy.local', 'INIT')
                    """);
            exec(connection, """
                    INSERT INTO outbox_event
                        (event_id, event_class, event_data, event_kind, event_type, state,
                         channel, transport_target, topic)
                    VALUES
                        ('legacy-distributed', 'LegacyIntegrationEvent', JSON_OBJECT(), 'INTEGRATION',
                         'legacy.distributed', 'FAILED', 'DISTRIBUTED', 'redis', 'legacy.topic')
                    """);
            exec(connection, """
                    INSERT INTO outbox_event
                        (event_id, event_class, event_data, event_kind, event_type, state)
                    VALUES
                        ('terminal-legacy-distributed', 'LegacyIntegrationEvent', JSON_OBJECT(), 'INTEGRATION',
                         'legacy.terminal', 'SUCCEED')
                    """);

            apply(connection, MIGRATION);

            assertThat(columnNullable(connection, "event_id")).isFalse();
            assertThat(columnNullable(connection, "channel")).isFalse();
            assertThat(indexExists(connection, "idx_event_id")).isFalse();
            assertThat(hasUniqueIndex(connection, List.of("event_id", "channel"))).isTrue();
            assertThat(scalar(connection,
                    "SELECT channel FROM outbox_event WHERE event_id = 'late-local'"))
                    .isEqualTo("LOCAL");
            assertThat(scalar(connection,
                    "SELECT channel FROM outbox_event WHERE event_id = 'terminal-legacy-distributed'"))
                    .isEqualTo("DISTRIBUTED");

            insertDelivery(connection, "shared-event", "LOCAL", null, null);
            insertDelivery(connection, "shared-event", "DISTRIBUTED", "redis", "orders.events");
            assertThatThrownBy(() -> insertDelivery(connection, "shared-event", "LOCAL", null, null))
                    .isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> insertDelivery(connection, "", "LOCAL", null, null))
                    .isInstanceOf(SQLException.class);
            assertThat(checkConstraintExists(connection, "ck_outbox_event_u2_preflight")).isFalse();
            assertThat(checkConstraintExists(connection, "ck_outbox_event_event_id_not_blank")).isTrue();
        }
    }

    private static void createPreV061Table(Connection connection) throws SQLException {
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

    private static void insertDelivery(
            Connection connection,
            String eventId,
            String channel,
            String transportTarget,
            String topic) throws SQLException {
        String targetValue = transportTarget == null ? "NULL" : "'" + transportTarget + "'";
        String topicValue = topic == null ? "NULL" : "'" + topic + "'";
        exec(connection, """
                INSERT INTO outbox_event
                    (event_id, event_class, event_data, event_kind, event_type, state,
                     channel, transport_target, topic)
                VALUES
                    ('%s', 'DomainEvent', JSON_OBJECT(), 'DOMAIN', 'sample.event', 'INIT', '%s', %s, %s)
                """.formatted(eventId, channel, targetValue, topicValue));
    }

    private static boolean columnNullable(Connection connection, String column) throws SQLException {
        return "YES".equals(scalar(connection, """
                SELECT is_nullable
                FROM information_schema.columns
                WHERE table_schema = DATABASE()
                  AND table_name = 'outbox_event'
                  AND column_name = '%s'
                """.formatted(column)));
    }

    private static boolean indexExists(Connection connection, String indexName) throws SQLException {
        return scalar(connection, """
                SELECT COUNT(*)
                FROM information_schema.statistics
                WHERE table_schema = DATABASE()
                  AND table_name = 'outbox_event'
                  AND index_name = '%s'
                """.formatted(indexName)).equals("1");
    }

    private static List<String> indexColumns(Connection connection, String indexName) throws SQLException {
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

    private static boolean hasUniqueIndex(Connection connection, List<String> expectedColumns) throws SQLException {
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

    private static boolean checkConstraintExists(Connection connection, String constraintName) throws SQLException {
        return "1".equals(scalar(connection, """
                SELECT COUNT(*)
                FROM information_schema.table_constraints
                WHERE constraint_schema = DATABASE()
                  AND table_name = 'outbox_event'
                  AND constraint_name = '%s'
                  AND constraint_type = 'CHECK'
                """.formatted(constraintName)));
    }

    private static String scalar(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            return result.next() ? result.getString(1) : null;
        }
    }

    private static void apply(Connection connection, String path) {
        ScriptUtils.executeSqlScript(connection, new ClassPathResource(path));
    }

    private static Connection open() throws SQLException {
        return DriverManager.getConnection(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
    }

    private static void exec(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
