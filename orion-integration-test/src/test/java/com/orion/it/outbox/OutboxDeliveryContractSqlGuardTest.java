package com.orion.it.outbox;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/** Keeps the V062 MySQL whitespace contract aligned with the Java String.isBlank() writer guard. */
class OutboxDeliveryContractSqlGuardTest {

    @Test
    void migrationAndPreflightRejectEveryWhitespaceOnlyRequiredSnapshotField() throws IOException {
        String migration = read("db/migration/V2_0_0_062__outbox_delivery_contract.sql");
        String preflight = read("db/operations/u2_outbox_contract_preflight.sql");

        assertThat(migration)
                .contains("REGEXP_LIKE(event_id, '[^[:space:]]')")
                .contains("REGEXP_LIKE(channel, '[^[:space:]]')")
                .contains("REGEXP_LIKE(transport_target, '[^[:space:]]')")
                .contains("REGEXP_LIKE(topic, '[^[:space:]]')");
        assertThat(preflight)
                .contains("NOT REGEXP_LIKE(event_id, '[^[:space:]]')")
                .contains("NOT REGEXP_LIKE(channel, '[^[:space:]]')")
                .contains("NOT REGEXP_LIKE(transport_target, '[^[:space:]]')")
                .contains("NOT REGEXP_LIKE(topic, '[^[:space:]]')");
    }

    private static String read(String path) throws IOException {
        ClassPathResource resource = new ClassPathResource(path);
        return new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }
}
