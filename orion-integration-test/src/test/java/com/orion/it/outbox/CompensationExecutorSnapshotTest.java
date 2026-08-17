package com.orion.it.outbox;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.EventProcessingMode;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.event.core.domain.EventDispatcher;
import com.orion.event.core.receive.ReceiptAwareEventExecutor;
import com.orion.event.transport.TransportTargetMismatchException;
import com.orion.outbox.core.compensator.CompensationExecutor;
import com.orion.outbox.core.port.OutboxChannelPublisher;
import com.orion.outbox.core.port.OutboxDeliveryReader;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.core.service.OutboxFindNextRetry;
import com.orion.outbox.core.service.DefaultOutboxChannelPublisher;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** U2 仅快照投递状态机中补偿部分的单元契约。 */
class CompensationExecutorSnapshotTest {

    private static final String WORKER_ID = "compensator-test-worker";
    private static final Instant RAISED_AT = Instant.parse("2026-08-02T14:00:00Z");

    @Test
    void claimsReadsDispatchesAndSucceedsTheSameKey() {
        OutboxEventService service = mock(OutboxEventService.class);
        OutboxDeliveryReader reader = mock(OutboxDeliveryReader.class);
        OutboxChannelPublisher publisher = mock(OutboxChannelPublisher.class);
        OutboxDeliveryKey key = new OutboxDeliveryKey("compensator-success", Channel.DISTRIBUTED);
        OutboxDelivery delivery = delivery(key);
        when(service.claim(key, WORKER_ID, FixedCompensator.LEASE_EXPIRED_BEFORE)).thenReturn(true);
        when(reader.require(key)).thenReturn(delivery);
        when(service.markSucceed(key, WORKER_ID)).thenReturn(true);

        int compensated = compensator(service, reader, publisher).compensateOne(key);

        assertThat(compensated).isOne();
        var order = inOrder(service, reader, publisher);
        order.verify(service).claim(key, WORKER_ID, FixedCompensator.LEASE_EXPIRED_BEFORE);
        order.verify(reader).require(key);
        order.verify(publisher).publish(delivery);
        order.verify(service).markSucceed(key, WORKER_ID);
    }

    @Test
    void localFirstCompensationUsesTheSameReceiptAwarePublisherPath() {
        OutboxEventService service = mock(OutboxEventService.class);
        OutboxDeliveryReader reader = mock(OutboxDeliveryReader.class);
        OutboxDeliveryKey key = new OutboxDeliveryKey(
                "compensator-local-first", Channel.LOCAL);
        OutboxDelivery delivery = delivery(key, "consumer-A");
        when(service.claim(key, WORKER_ID, FixedCompensator.LEASE_EXPIRED_BEFORE))
                .thenReturn(true);
        when(reader.require(key)).thenReturn(delivery);
        when(service.markSucceed(key, WORKER_ID)).thenReturn(true);
        List<String> trace = new ArrayList<>();
        EventDispatcher dispatcher = (mode, envelope) -> {
            assertThat(mode).isEqualTo(EventProcessingMode.SYNC);
            assertThat(envelope.getEventId()).isEqualTo(key.eventId());
            trace.add("dispatch");
        };
        ReceiptAwareEventExecutor receiptExecutor = (envelope, consumerId, dispatch) -> {
            assertThat(consumerId).isEqualTo("consumer-A");
            trace.add("receipt:start");
            dispatch.run();
            trace.add("receipt:end");
        };
        OutboxChannelPublisher publisher = new DefaultOutboxChannelPublisher(
                dispatcher, null, receiptExecutor);

        int compensated = compensator(service, reader, publisher).compensateOne(key);

        assertThat(compensated).isOne();
        assertThat(trace).containsExactly("receipt:start", "dispatch", "receipt:end");
        verify(service).markSucceed(key, WORKER_ID);
    }

    @Test
    void claimFailureDoesNotReadPublishOrTransition() {
        OutboxEventService service = mock(OutboxEventService.class);
        OutboxDeliveryReader reader = mock(OutboxDeliveryReader.class);
        OutboxChannelPublisher publisher = mock(OutboxChannelPublisher.class);
        OutboxDeliveryKey key = new OutboxDeliveryKey("compensator-claim-loss", Channel.LOCAL);
        when(service.claim(key, WORKER_ID, FixedCompensator.LEASE_EXPIRED_BEFORE)).thenReturn(false);

        int compensated = compensator(service, reader, publisher).compensateOne(key);

        assertThat(compensated).isZero();
        verifyNoInteractions(reader, publisher);
        verify(service, never()).markSucceed(any(OutboxDeliveryKey.class), anyString());
        verify(service, never()).markFailed(any(OutboxDeliveryKey.class), anyString(), anyString());
        verify(service, never()).markParked(any(OutboxDeliveryKey.class), anyString(), anyString());
    }

    @Test
    void targetMismatchParksTheExactKeyAndNeverMarksFailed() {
        OutboxEventService service = mock(OutboxEventService.class);
        OutboxDeliveryReader reader = mock(OutboxDeliveryReader.class);
        OutboxChannelPublisher publisher = mock(OutboxChannelPublisher.class);
        OutboxDeliveryKey key = new OutboxDeliveryKey("compensator-mismatch", Channel.DISTRIBUTED);
        OutboxDelivery delivery = delivery(key);
        when(service.claim(key, WORKER_ID, FixedCompensator.LEASE_EXPIRED_BEFORE)).thenReturn(true);
        when(reader.require(key)).thenReturn(delivery);
        when(service.markParked(key, WORKER_ID, "snapshot=kafka, adapter=redis")).thenReturn(true);
        doThrow(new TransportTargetMismatchException("snapshot=kafka, adapter=redis"))
                .when(publisher).publish(delivery);

        int compensated = compensator(service, reader, publisher).compensateOne(key);

        assertThat(compensated).isZero();
        verify(service).markParked(key, WORKER_ID, "snapshot=kafka, adapter=redis");
        verify(service, never()).markFailed(any(OutboxDeliveryKey.class), anyString(), anyString());
    }

    @Test
    void readerFailureMarksTheSameKeyFailed() {
        OutboxEventService service = mock(OutboxEventService.class);
        OutboxDeliveryReader reader = mock(OutboxDeliveryReader.class);
        OutboxChannelPublisher publisher = mock(OutboxChannelPublisher.class);
        OutboxDeliveryKey key = new OutboxDeliveryKey("compensator-reader-failure", Channel.LOCAL);
        when(service.claim(key, WORKER_ID, FixedCompensator.LEASE_EXPIRED_BEFORE)).thenReturn(true);
        when(service.markFailed(key, WORKER_ID, "snapshot missing")).thenReturn(true);
        doThrow(new IllegalStateException("snapshot missing")).when(reader).require(key);

        int compensated = compensator(service, reader, publisher).compensateOne(key);

        assertThat(compensated).isZero();
        verify(service).markFailed(key, WORKER_ID, "snapshot missing");
        verifyNoInteractions(publisher);
    }

    private static FixedCompensator compensator(
            OutboxEventService service,
            OutboxDeliveryReader reader,
            OutboxChannelPublisher publisher) {
        WorkerIdGenerator workerIdGenerator = mock(WorkerIdGenerator.class);
        when(workerIdGenerator.currentWorkerId()).thenReturn(WORKER_ID);
        return new FixedCompensator(service, reader, publisher, workerIdGenerator);
    }

    private static OutboxDelivery delivery(OutboxDeliveryKey key) {
        return delivery(key, null);
    }

    private static OutboxDelivery delivery(
            OutboxDeliveryKey key,
            String originConsumerId) {
        TestEvent payload = new TestEvent(key.eventId(), "aggregate-" + key.eventId(), RAISED_AT);
        return new OutboxDelivery(
                new TestEventEnvelope(key.eventId(), payload, RAISED_AT),
                key.channel(),
                key.channel() == Channel.DISTRIBUTED ? "kafka" : null,
                key.channel() == Channel.DISTRIBUTED ? "stored.topic" : null,
                payload.getArId(),
                "stored.event.type",
                1,
                originConsumerId);
    }

    private static final class FixedCompensator extends CompensationExecutor {
        private static final Instant LEASE_EXPIRED_BEFORE = Instant.parse("2026-08-02T13:00:00Z");

        private FixedCompensator(
                OutboxEventService eventService,
                OutboxDeliveryReader deliveryReader,
                OutboxChannelPublisher channelPublisher,
                WorkerIdGenerator workerIdGenerator) {
            super(
                    mock(OutboxFindNextRetry.class),
                    eventService,
                    deliveryReader,
                    channelPublisher,
                    workerIdGenerator,
                    1L);
        }

        int compensateOne(OutboxDeliveryKey key) {
            return compensateEvents(List.of(key), LEASE_EXPIRED_BEFORE);
        }

        @Override
        protected List<?> findNextRetryBatch(
                Object cursor, int batchSize, int lookBackSeconds, Instant leaseExpiredBefore) {
            return List.of();
        }

        @Override
        protected OutboxDeliveryKey extractDeliveryKey(Object event) {
            return (OutboxDeliveryKey) event;
        }

        @Override
        protected Object extractCursor(List<?> events) {
            return null;
        }
    }

    private record TestEvent(String id, String arId, Instant raisedAt) implements DomainEvent {
        @Override
        public String getId() {
            return id;
        }

        @Override
        public String getArId() {
            return arId;
        }

        @Override
        public Instant getRaisedAt() {
            return raisedAt;
        }
    }

    private record TestEventEnvelope(String eventId, DomainEvent payload, Instant timestamp)
            implements DomainEventEnvelope<DomainEvent> {
        @Override
        public String getEventId() {
            return eventId;
        }

        @Override
        public DomainEvent getPayload() {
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
