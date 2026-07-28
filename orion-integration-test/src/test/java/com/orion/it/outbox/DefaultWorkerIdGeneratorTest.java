package com.orion.it.outbox;

import com.orion.outbox.core.port.DefaultWorkerIdGenerator;
import org.junit.jupiter.api.Test;

import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class DefaultWorkerIdGeneratorTest {

    private static final Pattern WORKER_ID_PATTERN = Pattern.compile(
            "^[^#]+#[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    @Test
    void currentWorkerIdStableAcrossInvocations() {
        DefaultWorkerIdGenerator generator = new DefaultWorkerIdGenerator();

        String first = generator.currentWorkerId();
        String second = generator.currentWorkerId();

        assertThat(first).isEqualTo(second);
    }

    @Test
    void currentWorkerIdHasHostnameHashUuidShape() {
        DefaultWorkerIdGenerator generator = new DefaultWorkerIdGenerator();

        String workerId = generator.currentWorkerId();

        assertThat(workerId).matches(WORKER_ID_PATTERN);
    }

    @Test
    void currentHostnameIsPrefixOfWorkerId() {
        DefaultWorkerIdGenerator generator = new DefaultWorkerIdGenerator();

        String workerId = generator.currentWorkerId();
        String hostname = generator.currentHostname();

        assertThat(workerId).startsWith(hostname + "#");
    }

    @Test
    void distinctInstancesProduceDistinctWorkerIds() {
        DefaultWorkerIdGenerator first = new DefaultWorkerIdGenerator();
        DefaultWorkerIdGenerator second = new DefaultWorkerIdGenerator();

        assertThat(first.currentWorkerId()).isNotEqualTo(second.currentWorkerId());
        assertThat(first.currentHostname()).isEqualTo(second.currentHostname());
    }
}
