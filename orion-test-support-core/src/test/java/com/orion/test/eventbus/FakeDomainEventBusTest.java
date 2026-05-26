package com.orion.test.eventbus;

import com.orion.core.event.DomainEvent;
import com.orion.core.event.EventProcessingMode;
import com.orion.core.event.data.DomainEventData;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class FakeDomainEventBusTest {

    @Test
    void publishRecordsModeAndData() {
        FakeDomainEventBus bus = new FakeDomainEventBus();
        StubDomainEventData event = new StubDomainEventData();

        bus.publish(EventProcessingMode.SYNC, event);

        assertThat(bus.size()).isEqualTo(1);
        FakeDomainEventBus.Recorded recorded = bus.published().get(0);
        assertThat(recorded.mode()).isEqualTo(EventProcessingMode.SYNC);
        assertThat(recorded.data()).isSameAs(event);
    }

    @Test
    void distinctModesAreRecordedSeparately() {
        FakeDomainEventBus bus = new FakeDomainEventBus();
        bus.publish(EventProcessingMode.SYNC, new StubDomainEventData());
        bus.publish(EventProcessingMode.ASYNC, new StubDomainEventData());
        bus.publish(EventProcessingMode.AUTO, new StubDomainEventData());

        assertThat(bus.published())
                .extracting(FakeDomainEventBus.Recorded::mode)
                .containsExactly(EventProcessingMode.SYNC, EventProcessingMode.ASYNC, EventProcessingMode.AUTO);
    }

    @Test
    void resetClearsRecording() {
        FakeDomainEventBus bus = new FakeDomainEventBus();
        bus.publish(EventProcessingMode.SYNC, new StubDomainEventData());

        bus.reset();

        assertThat(bus.size()).isZero();
        assertThat(bus.published()).isEmpty();
    }

    static final class StubDomainEvent extends DomainEvent {
    }

    static final class StubDomainEventData implements DomainEventData<StubDomainEvent> {

        private final StubDomainEvent payload = new StubDomainEvent();

        @Override
        public String getEventId() {
            return payload.getId();
        }

        @Override
        public StubDomainEvent getPayload() {
            return payload;
        }

        @Override
        public Instant getTimestamp() {
            return payload.getRaisedAt();
        }

        @Override
        public String getArId() {
            return "ar-1";
        }
    }
}
