package com.orion.test.jpa.outbox;

import com.orion.core.outbox.OutboxEventEntity;
import com.orion.outbox.jpa.entity.OutboxEvent;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OutboxRowFixturesTest {

    @Test
    void initRowHasInitState() {
        OutboxEvent row = OutboxRowFixtures.initRow("evt-1");

        assertThat(row.getEventId()).isEqualTo("evt-1");
        assertThat(row.getState()).isEqualTo(OutboxEventEntity.EventState.INIT);
        assertThat(row.getRetryCount()).isZero();
        assertThat(row.getMaxRetries()).isEqualTo(3);
        assertThat(row.getEventType()).isEqualTo(OutboxEventEntity.EventType.INTEGRATION);
    }

    @Test
    void processingRowHasProcessingState() {
        OutboxEvent row = OutboxRowFixtures.processingRow("evt-2");

        assertThat(row.getState()).isEqualTo(OutboxEventEntity.EventState.PROCESSING);
    }

    @Test
    void succeedRowHasSucceedState() {
        OutboxEvent row = OutboxRowFixtures.succeedRow("evt-3");

        assertThat(row.getState()).isEqualTo(OutboxEventEntity.EventState.SUCCEED);
    }

    @Test
    void failedRowHasFailedStateAndErrorMessage() {
        OutboxEvent row = OutboxRowFixtures.failedRow("evt-4", "boom");

        assertThat(row.getState()).isEqualTo(OutboxEventEntity.EventState.FAILED);
        assertThat(row.getErrorMessage()).isEqualTo("boom");
    }

    @Test
    void rowInStateProducesRequestedState() {
        OutboxEvent row = OutboxRowFixtures.rowInState("evt-5", OutboxEventEntity.EventState.PROCESSING);

        assertThat(row.getState()).isEqualTo(OutboxEventEntity.EventState.PROCESSING);
    }
}
