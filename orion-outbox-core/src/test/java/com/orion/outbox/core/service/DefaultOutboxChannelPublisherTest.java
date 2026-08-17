package com.orion.outbox.core.service;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.EventProcessingMode;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.domain.EventDispatcher;
import com.orion.event.core.receive.ReceiptAwareEventExecutor;
import com.orion.event.transport.EventTransport;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DefaultOutboxChannelPublisherTest {

    @Test
    void acceptsAnOptionalSharedReceiptExecutor() {
        assertThatCode(() -> DefaultOutboxChannelPublisher.class.getConstructor(
                EventDispatcher.class,
                EventTransport.class,
                ReceiptAwareEventExecutor.class))
                .doesNotThrowAnyException();
    }

    @Test
    void wrapsTheCompleteLocalDispatchForASnapshotWithOrigin() {
        List<String> trace = new ArrayList<>();
        RecordingDispatcher dispatcher = new RecordingDispatcher(trace);
        RecordingReceiptExecutor executor = new RecordingReceiptExecutor(trace, false);
        DefaultOutboxChannelPublisher publisher =
                new DefaultOutboxChannelPublisher(dispatcher, null, executor);
        OutboxDelivery delivery = delivery(Channel.LOCAL, "consumer-A");

        publisher.publish(delivery);

        assertThat(trace).containsExactly("receipt:start", "dispatch", "receipt:end");
        assertThat(executor.envelope.getEventId()).isEqualTo("evt-1");
        assertThat(executor.consumerId).isEqualTo("consumer-A");
        assertThat(dispatcher.mode).isEqualTo(EventProcessingMode.SYNC);
        assertThat(dispatcher.envelope).isSameAs(executor.envelope);
    }

    @Test
    void existingReceiptSkipsTheLocalDispatcher() {
        List<String> trace = new ArrayList<>();
        RecordingReceiptExecutor executor = new RecordingReceiptExecutor(trace, true);
        DefaultOutboxChannelPublisher publisher = new DefaultOutboxChannelPublisher(
                new RecordingDispatcher(trace), null, executor);

        publisher.publish(delivery(Channel.LOCAL, "consumer-A"));

        assertThat(trace).containsExactly("receipt:start", "receipt:end");
    }

    @Test
    void localFirstSnapshotFailsClosedWithoutAReceiptExecutor() {
        List<String> trace = new ArrayList<>();
        DefaultOutboxChannelPublisher publisher = new DefaultOutboxChannelPublisher(
                new RecordingDispatcher(trace), null);

        assertThatThrownBy(() -> publisher.publish(delivery(Channel.LOCAL, "consumer-A")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ReceiptAwareEventExecutor");
        assertThat(trace).isEmpty();
    }

    @Test
    void localSnapshotRejectsBlankOrigin() {
        List<String> trace = new ArrayList<>();
        DefaultOutboxChannelPublisher publisher = new DefaultOutboxChannelPublisher(
                new RecordingDispatcher(trace), null,
                new RecordingReceiptExecutor(trace, false));

        assertThatThrownBy(() -> publisher.publish(delivery(Channel.LOCAL, " ")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("delivery.originConsumerId must not be blank");
        assertThat(trace).isEmpty();
    }

    @Test
    void ordinaryLocalSnapshotRemainsDirect() {
        List<String> trace = new ArrayList<>();
        RecordingDispatcher dispatcher = new RecordingDispatcher(trace);
        RecordingReceiptExecutor executor = new RecordingReceiptExecutor(trace, false);
        DefaultOutboxChannelPublisher publisher =
                new DefaultOutboxChannelPublisher(dispatcher, null, executor);

        publisher.publish(delivery(Channel.LOCAL, null));

        assertThat(trace).containsExactly("dispatch");
        assertThat(dispatcher.mode).isEqualTo(EventProcessingMode.SYNC);
    }

    @Test
    void distributedSnapshotNeverUsesTheLocalReceiptExecutor() {
        List<String> trace = new ArrayList<>();
        RecordingTransport transport = new RecordingTransport(trace);
        DefaultOutboxChannelPublisher publisher = new DefaultOutboxChannelPublisher(
                new RecordingDispatcher(trace), transport,
                new RecordingReceiptExecutor(trace, false));
        OutboxDelivery delivery = delivery(Channel.DISTRIBUTED, "consumer-A");

        publisher.publish(delivery);

        assertThat(trace).containsExactly("send");
        assertThat(transport.delivery).isSameAs(delivery);
    }

    private static OutboxDelivery delivery(Channel channel, String originConsumerId) {
        TestEvent event = new TestEvent("evt-1");
        return new OutboxDelivery(
                new TestEnvelope(event),
                channel,
                channel == Channel.DISTRIBUTED ? "kafka" : null,
                channel == Channel.DISTRIBUTED ? "orders.created" : null,
                "order-1",
                "orders.created",
                1,
                originConsumerId);
    }

    private static final class RecordingDispatcher implements EventDispatcher {
        private final List<String> trace;
        private EventProcessingMode mode;
        private DomainEventEnvelope<?> envelope;

        private RecordingDispatcher(List<String> trace) {
            this.trace = trace;
        }

        @Override
        public void dispatch(EventProcessingMode mode, DomainEventEnvelope<?> event) {
            trace.add("dispatch");
            this.mode = mode;
            this.envelope = event;
        }
    }

    private static final class RecordingReceiptExecutor implements ReceiptAwareEventExecutor {
        private final List<String> trace;
        private final boolean skipDispatch;
        private DomainEventEnvelope<? extends DomainEvent> envelope;
        private String consumerId;

        private RecordingReceiptExecutor(List<String> trace, boolean skipDispatch) {
            this.trace = trace;
            this.skipDispatch = skipDispatch;
        }

        @Override
        public void execute(
                DomainEventEnvelope<? extends DomainEvent> envelope,
                String consumerId,
                Runnable dispatch) {
            trace.add("receipt:start");
            this.envelope = envelope;
            this.consumerId = consumerId;
            if (!skipDispatch) {
                dispatch.run();
            }
            trace.add("receipt:end");
        }
    }

    private static final class RecordingTransport implements EventTransport {
        private final List<String> trace;
        private OutboxDelivery delivery;

        private RecordingTransport(List<String> trace) {
            this.trace = trace;
        }

        @Override
        public String transportTarget() {
            return "kafka";
        }

        @Override
        public void send(OutboxDelivery delivery) {
            trace.add("send");
            this.delivery = delivery;
        }
    }

    private record TestEnvelope(TestEvent event) implements DomainEventEnvelope<TestEvent> {

        @Override
        public String getEventId() {
            return event.getId();
        }

        @Override
        public TestEvent getPayload() {
            return event;
        }

        @Override
        public Instant getTimestamp() {
            return event.getRaisedAt();
        }

        @Override
        public String getArId() {
            return "order-1";
        }
    }

    private record TestEvent(String id) implements DomainEvent {

        @Override
        public String getId() {
            return id;
        }

        @Override
        public Instant getRaisedAt() {
            return Instant.parse("2026-08-01T00:00:00Z");
        }
    }
}
