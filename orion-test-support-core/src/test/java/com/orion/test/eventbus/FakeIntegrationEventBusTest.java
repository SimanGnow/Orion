package com.orion.test.eventbus;

import com.orion.core.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

class FakeIntegrationEventBusTest {

    @Test
    void publishRecordsEventAndReturnsCompletedFutureOfEventId() throws Exception {
        FakeIntegrationEventBus bus = new FakeIntegrationEventBus();
        StubIntegrationEventData event = new StubIntegrationEventData();

        CompletableFuture<String> future = bus.publish(event);

        assertThat(future).isCompleted();
        assertThat(future.get()).isEqualTo(event.getEventId());
        assertThat(bus.size()).isEqualTo(1);
        assertThat(bus.published()).containsExactly(event);
    }

    @Test
    void multiplePublishCallsArePreservedInOrder() {
        FakeIntegrationEventBus bus = new FakeIntegrationEventBus();
        StubIntegrationEventData a = new StubIntegrationEventData();
        StubIntegrationEventData b = new StubIntegrationEventData();
        StubIntegrationEventData c = new StubIntegrationEventData();

        bus.publish(a);
        bus.publish(b);
        bus.publish(c);

        assertThat(bus.published()).containsExactly(a, b, c);
    }

    @Test
    void resetClearsRecordedEvents() {
        FakeIntegrationEventBus bus = new FakeIntegrationEventBus();
        bus.publish(new StubIntegrationEventData());
        bus.publish(new StubIntegrationEventData());

        bus.reset();

        assertThat(bus.size()).isZero();
        assertThat(bus.published()).isEmpty();
    }

    @Test
    void publishedSnapshotIsUnmodifiable() {
        FakeIntegrationEventBus bus = new FakeIntegrationEventBus();
        bus.publish(new StubIntegrationEventData());

        var snapshot = bus.published();

        assertThat(snapshot).hasSize(1);
        org.junit.jupiter.api.Assertions.assertThrows(
                UnsupportedOperationException.class,
                () -> snapshot.add(new StubIntegrationEventData())
        );
    }

    static final class StubIntegrationEvent extends IntegrationEvent {
    }

    static final class StubIntegrationEventData implements IntegrationEventData<StubIntegrationEvent> {

        private final StubIntegrationEvent payload = new StubIntegrationEvent();
        private final Instant timestamp = Instant.now();

        @Override
        public String getEventId() {
            return payload.getId();
        }

        @Override
        public StubIntegrationEvent getPayload() {
            return payload;
        }

        @Override
        public Instant getTimestamp() {
            return timestamp;
        }

        @Override
        public String getTopic() {
            return payload.getTopic();
        }

        @Override
        public Class<StubIntegrationEvent> getType() {
            return StubIntegrationEvent.class;
        }
    }
}
