package com.orion.projection;

import com.orion.api.event.DomainEvent;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProjectionReceivedEventHandlerTest {

    @Test
    void rejectsMissingOrIncompletePositionBeforeProjectionSideEffects() {
        AtomicInteger projectionCalls = new AtomicInteger();
        ProjectionReceivedEventHandler<TestEvent> handler = new ProjectionReceivedEventHandler<>(
                projection(projectionCalls, new ArrayList<>()), checkpoint -> { });

        List<BrokerPosition> invalid = List.of(
                new BrokerPosition(null, "1", BrokerPosition.Kind.KAFKA_OFFSET),
                new BrokerPosition(" ", "1", BrokerPosition.Kind.KAFKA_OFFSET),
                new BrokerPosition("kafka:orders:0", null, BrokerPosition.Kind.KAFKA_OFFSET),
                new BrokerPosition("kafka:orders:0", " ", BrokerPosition.Kind.KAFKA_OFFSET),
                new BrokerPosition("kafka:orders:0", "1", null));

        assertThatThrownBy(() -> handler.handle(envelope(null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("position");
        invalid.forEach(position -> assertThatThrownBy(() -> handler.handle(envelope(position)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("position"));
        assertThat(projectionCalls).hasValue(0);
    }

    @Test
    void invokesProjectionBeforeWritingExactCheckpoint() {
        List<String> order = new ArrayList<>();
        AtomicInteger calls = new AtomicInteger();
        List<ProjectionCheckpoint> checkpoints = new ArrayList<>();
        ProjectionReceivedEventHandler<TestEvent> handler = new ProjectionReceivedEventHandler<>(
                projection(calls, order), checkpoint -> {
                    order.add("checkpoint");
                    checkpoints.add(checkpoint);
                });

        handler.handle(envelope(BrokerPosition.redis("events:orders", "1754000000000-7")));

        assertThat(calls).hasValue(1);
        assertThat(order).containsExactly("projection", "checkpoint");
        assertThat(checkpoints).singleElement().satisfies(checkpoint -> {
            assertThat(checkpoint.getProjectionName()).isEqualTo("orders-view");
            assertThat(checkpoint.getShard()).isEqualTo("redis:events:orders");
            assertThat(checkpoint.getLastProcessedPosition()).isEqualTo("1754000000000-7");
        });
    }

    private static Projection<TestEvent> projection(AtomicInteger calls, List<String> order) {
        return new Projection<>() {
            @Override public void on(TestEvent event) {
                calls.incrementAndGet();
                order.add("projection");
            }
            @Override public String projectionName() { return "orders-view"; }
        };
    }

    private static ReceivedEventEnvelope<TestEvent> envelope(BrokerPosition position) {
        TestEvent payload = new TestEvent("event-1");
        if (position == null) {
            return new ReceivedEventEnvelope<>(
                    payload.getId(), Instant.EPOCH, "orders.v1", 1, "orders", "order-1",
                    null, payload, null);
        }
        return ReceivedEventEnvelope.canonical(
                payload.getId(), Instant.EPOCH, "orders.v1", 1, "orders", "order-1",
                null, payload, position);
    }

    record TestEvent(String id) implements DomainEvent {
        @Override public String getId() { return id; }
        @Override public Instant getRaisedAt() { return Instant.EPOCH; }
    }
}
