package com.orion.test.eventbus;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FakeDurableEventPublisherTest {

    private static final Instant RAISED_AT = Instant.parse("2026-08-03T00:00:00Z");

    @Test
    void recordsSingleAndBatchPublishesAsSeparateEnvelopeBatches() {
        FakeDurableEventPublisher publisher = new FakeDurableEventPublisher();
        TestEvent first = new TestEvent("event-1", RAISED_AT);
        TestEvent second = new TestEvent("event-2", RAISED_AT);
        TestEventEnvelope firstData = new TestEventEnvelope(first.getId(), first, RAISED_AT);
        TestEventEnvelope secondData = new TestEventEnvelope(second.getId(), second, RAISED_AT);

        publisher.publish(this, firstData);
        publisher.publishAll(this, List.of(firstData, secondData));

        assertThat(publisher.publishedBatches())
                .containsExactly(List.of(firstData), List.of(firstData, secondData));
        assertThat(publisher.publishedEvents()).containsExactly(firstData, firstData, secondData);
        assertThat(publisher.size()).isEqualTo(3);
    }

    private record TestEvent(String id, Instant raisedAt) implements DomainEvent {

        @Override
        public String getId() {
            return id;
        }

        @Override
        public Instant getRaisedAt() {
            return raisedAt;
        }
    }

    private record TestEventEnvelope(String eventId, TestEvent payload, Instant timestamp)
            implements DomainEventEnvelope<TestEvent> {

        @Override
        public String getEventId() {
            return eventId;
        }

        @Override
        public TestEvent getPayload() {
            return payload;
        }

        @Override
        public Instant getTimestamp() {
            return timestamp;
        }

        @Override
        public String getArId() {
            return payload.getArId();
        }
    }
}
