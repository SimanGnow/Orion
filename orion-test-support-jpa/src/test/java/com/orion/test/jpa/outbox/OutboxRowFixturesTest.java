package com.orion.test.jpa.outbox;

import com.orion.core.outbox.OutboxEventEntity;
import com.orion.event.core.delivery.Channel;
import com.orion.outbox.jpa.entity.OutboxEvent;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;

class OutboxRowFixturesTest {

    @Test
    void initRowHasInitState() {
        OutboxEvent row = OutboxRowFixtures.initRow(key("evt-1", Channel.LOCAL));

        assertThat(row.getEventId()).isEqualTo("evt-1");
        assertThat(row.getState()).isEqualTo(OutboxEventEntity.EventState.INIT);
        assertThat(row.getRetryCount()).isZero();
        assertThat(row.getMaxRetries()).isEqualTo(3);
        assertThat(row.getEventKind()).isEqualTo(OutboxEventEntity.EventType.DOMAIN);
        assertThat(invokeSnapshotGetter(row, "getChannel")).isEqualTo(Channel.LOCAL);
        assertThat(invokeSnapshotGetter(row, "getTransportTarget")).isNull();
        assertThat(invokeSnapshotGetter(row, "getTopic")).isNull();
        assertThat(invokeSnapshotGetter(row, "getOriginConsumerId")).isNull();
    }

    @Test
    void processingRowHasProcessingState() {
        OutboxEvent row = OutboxRowFixtures.processingRow(key("evt-2", Channel.LOCAL));

        assertThat(row.getState()).isEqualTo(OutboxEventEntity.EventState.PROCESSING);
    }

    @Test
    void succeedRowHasSucceedState() {
        OutboxEvent row = OutboxRowFixtures.succeedRow(key("evt-3", Channel.DISTRIBUTED));

        assertThat(row.getState()).isEqualTo(OutboxEventEntity.EventState.SUCCEED);
    }

    @Test
    void failedRowHasFailedStateAndErrorMessage() {
        OutboxEvent row = OutboxRowFixtures.failedRow(key("evt-4", Channel.LOCAL), "boom");

        assertThat(row.getState()).isEqualTo(OutboxEventEntity.EventState.FAILED);
        assertThat(row.getErrorMessage()).isEqualTo("boom");
    }

    @Test
    void rowInStateProducesRequestedState() {
        OutboxEvent row = OutboxRowFixtures.rowInState(
                key("evt-5", Channel.LOCAL), OutboxEventEntity.EventState.PROCESSING);

        assertThat(row.getState()).isEqualTo(OutboxEventEntity.EventState.PROCESSING);
    }

    private static Object invokeSnapshotGetter(OutboxEvent row, String methodName) {
        try {
            Method method = OutboxEvent.class.getMethod(methodName);
            return method.invoke(row);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError("Required U1 fixture snapshot getter is missing: " + methodName, exception);
        }
    }

    private static com.orion.event.core.delivery.OutboxDeliveryKey key(String eventId, Channel channel) {
        return new com.orion.event.core.delivery.OutboxDeliveryKey(eventId, channel);
    }
}
