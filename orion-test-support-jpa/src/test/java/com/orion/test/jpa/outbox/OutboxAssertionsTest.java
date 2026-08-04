package com.orion.test.jpa.outbox;

import com.orion.core.outbox.OutboxEventEntity;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDeliveryKey;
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
        OutboxDeliveryKey key = key("evt-1");
        when(repository.findByEventIdAndChannel(key.eventId(), key.channel()))
                .thenReturn(OutboxRowFixtures.succeedRow(key));

        OutboxAssertions.against(repository)
                .assertEventually(key)
                .reachesState(OutboxEventEntity.EventState.SUCCEED, OutboxAssertions.within(Duration.ofMillis(500)));
    }

    @Test
    void reachesStatePassesWhenStateEventuallyChanges() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        OutboxDeliveryKey key = key("evt-2");
        AtomicReference<OutboxEvent> current = new AtomicReference<>(OutboxRowFixtures.initRow(key));
        when(repository.findByEventIdAndChannel(key.eventId(), key.channel())).thenAnswer(inv -> current.get());

        new Thread(() -> {
            sleep(150);
            current.set(OutboxRowFixtures.succeedRow(key));
        }).start();

        OutboxAssertions.against(repository)
                .assertEventually(key)
                .reachesState(OutboxEventEntity.EventState.SUCCEED, OutboxAssertions.within(Duration.ofSeconds(2)));
    }

    @Test
    void reachesStateTimesOutWhenRowNeverReachesTarget() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        OutboxDeliveryKey key = key("evt-3");
        when(repository.findByEventIdAndChannel(key.eventId(), key.channel()))
                .thenReturn(OutboxRowFixtures.initRow(key));

        assertThatThrownBy(() ->
                OutboxAssertions.against(repository)
                        .assertEventually(key)
                        .reachesState(OutboxEventEntity.EventState.SUCCEED, OutboxAssertions.within(Duration.ofMillis(400)))
        ).isInstanceOf(ConditionTimeoutException.class);
    }

    @Test
    void reachesStateTimesOutWhenRowDoesNotExist() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        OutboxDeliveryKey key = key("evt-4");
        when(repository.findByEventIdAndChannel(key.eventId(), key.channel())).thenReturn(null);

        assertThatThrownBy(() ->
                OutboxAssertions.against(repository)
                        .assertEventually(key)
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

    private static OutboxDeliveryKey key(String eventId) {
        return new OutboxDeliveryKey(eventId, Channel.LOCAL);
    }
}
