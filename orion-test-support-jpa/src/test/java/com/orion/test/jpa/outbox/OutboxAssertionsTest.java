package com.orion.test.jpa.outbox;

import com.orion.core.outbox.OutboxEventEntity;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import org.awaitility.core.ConditionTimeoutException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OutboxAssertionsTest {

    @Test
    void reachesStatePassesWhenRowIsAlreadyInTargetState() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        when(repository.findByEventId("evt-1"))
                .thenReturn(OutboxRowFixtures.succeedRow("evt-1"));

        OutboxAssertions.against(repository)
                .assertEventually("evt-1")
                .reachesState(OutboxEventEntity.EventState.SUCCEED, OutboxAssertions.within(Duration.ofMillis(500)));
    }

    @Test
    void reachesStatePassesWhenStateEventuallyChanges() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        AtomicReference<OutboxEvent> current = new AtomicReference<>(OutboxRowFixtures.initRow("evt-2"));
        when(repository.findByEventId("evt-2")).thenAnswer(inv -> current.get());

        new Thread(() -> {
            sleep(150);
            current.set(OutboxRowFixtures.succeedRow("evt-2"));
        }).start();

        OutboxAssertions.against(repository)
                .assertEventually("evt-2")
                .reachesState(OutboxEventEntity.EventState.SUCCEED, OutboxAssertions.within(Duration.ofSeconds(2)));
    }

    @Test
    void reachesStateTimesOutWhenRowNeverReachesTarget() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        when(repository.findByEventId("evt-3"))
                .thenReturn(OutboxRowFixtures.initRow("evt-3"));

        assertThatThrownBy(() ->
                OutboxAssertions.against(repository)
                        .assertEventually("evt-3")
                        .reachesState(OutboxEventEntity.EventState.SUCCEED, OutboxAssertions.within(Duration.ofMillis(400)))
        ).isInstanceOf(ConditionTimeoutException.class);
    }

    @Test
    void reachesStateTimesOutWhenRowDoesNotExist() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        when(repository.findByEventId("evt-4")).thenReturn(null);

        assertThatThrownBy(() ->
                OutboxAssertions.against(repository)
                        .assertEventually("evt-4")
                        .reachesState(OutboxEventEntity.EventState.SUCCEED, OutboxAssertions.within(Duration.ofMillis(400)))
        ).isInstanceOf(ConditionTimeoutException.class);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
