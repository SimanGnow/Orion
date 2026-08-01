package com.orion.spring.event;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.EventData;
import com.orion.core.event.data.GenericDomainEventData;
import com.orion.core.event.domain.TransactionCommittedEventPublisher;
import com.orion.event.bus.DomainEventBus;
import com.orion.event.bus.EventBus;
import com.orion.event.bus.TransportTargetMismatchException;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.outbox.core.port.OutboxChannelPublisher;
import com.orion.outbox.core.port.OutboxDeliveryReader;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.spring.event.domain.DomainEventTransactionCommittedEvent;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.lang.reflect.Field;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OutboxDeliveryTransactionCommittedEventTest {

    private static final String WORKER_ID = "worker-u2";
    private static final Instant RAISED_AT = Instant.parse("2026-08-02T12:00:00Z");

    @Test
    void committedEventCarriesOnlyImmutableDeliveryKeys() throws Exception {
        Field[] fields = OutboxDeliveryTransactionCommittedEvent.class.getDeclaredFields();

        assertThat(fields).extracting(Field::getType).containsExactly(List.class);
        assertThat(OutboxDeliveryTransactionCommittedEvent.class
                .getConstructor(Object.class, List.class)).isNotNull();
        assertThat(OutboxDeliveryTransactionCommittedEvent.class
                .getMethod("getKeys").getReturnType()).isEqualTo(List.class);
        assertThat(OutboxDeliveryTransactionCommittedEvent.class.getDeclaredMethods())
                .extracting(method -> method.getReturnType().getName())
                .doesNotContain(EventData.class.getName());
    }

    @Test
    void committedPublisherEmitsTheKeyOnlySpringEvent() {
        ApplicationEventPublisher applicationEvents = mock(ApplicationEventPublisher.class);
        TransactionCommittedEventPublisher publisher = new DefaultTransactionCommittedEventPublisher(applicationEvents);
        OutboxDeliveryKey key = new OutboxDeliveryKey("event-key-only", Channel.LOCAL);

        publisher.publishDeliveries(this, List.of(key));

        verify(applicationEvents).publishEvent(
                org.mockito.ArgumentMatchers.argThat(event -> event instanceof OutboxDeliveryTransactionCommittedEvent
                        && ((OutboxDeliveryTransactionCommittedEvent) event).getKeys().equals(List.of(key))));
        verify(applicationEvents, never()).publishEvent(org.mockito.ArgumentMatchers.isA(com.orion.spring.event.domain.DomainEventTransactionCommittedEvent.class));
        verify(applicationEvents, never()).publishEvent(org.mockito.ArgumentMatchers.isA(
                com.orion.spring.event.integration.IntegrationEventTransactionCommittedEvent.class));
    }

    @Test
    void listenerClaimsReadsPublishesAndSucceedsTheSameKeyInOrder() {
        OutboxEventService service = mock(OutboxEventService.class);
        OutboxDeliveryReader reader = mock(OutboxDeliveryReader.class);
        OutboxChannelPublisher channelPublisher = mock(OutboxChannelPublisher.class);
        OutboxDeliveryKey key = new OutboxDeliveryKey("event-success", Channel.DISTRIBUTED);
        OutboxDelivery delivery = delivery(key);
        when(service.claim(key, WORKER_ID)).thenReturn(true);
        when(reader.require(key)).thenReturn(delivery);
        when(service.markSucceed(key, WORKER_ID)).thenReturn(true);

        listener(service, reader, channelPublisher).handle(committed(key));

        var order = inOrder(service, reader, channelPublisher);
        order.verify(service).claim(key, WORKER_ID);
        order.verify(reader).require(key);
        order.verify(channelPublisher).publish(delivery);
        order.verify(service).markSucceed(key, WORKER_ID);
        verify(service, never()).markFailed(
                org.mockito.ArgumentMatchers.<OutboxDeliveryKey>any(), anyString(), anyString());
        verify(service, never()).markParked(
                org.mockito.ArgumentMatchers.<OutboxDeliveryKey>any(), anyString(), anyString());
    }

    @Test
    void claimFailureDoesNotReadPublishOrTransitionTheKey() {
        OutboxEventService service = mock(OutboxEventService.class);
        OutboxDeliveryReader reader = mock(OutboxDeliveryReader.class);
        OutboxChannelPublisher channelPublisher = mock(OutboxChannelPublisher.class);
        OutboxDeliveryKey key = new OutboxDeliveryKey("event-claim-failure", Channel.LOCAL);
        when(service.claim(key, WORKER_ID)).thenReturn(false);

        listener(service, reader, channelPublisher).handle(committed(key));

        verify(service).claim(key, WORKER_ID);
        verifyNoInteractions(reader, channelPublisher);
        verify(service, never()).markSucceed(org.mockito.ArgumentMatchers.<OutboxDeliveryKey>any(), anyString());
        verify(service, never()).markFailed(
                org.mockito.ArgumentMatchers.<OutboxDeliveryKey>any(), anyString(), anyString());
        verify(service, never()).markParked(
                org.mockito.ArgumentMatchers.<OutboxDeliveryKey>any(), anyString(), anyString());
    }

    @Test
    void readerFailureMarksOnlyTheClaimedKeyFailed() {
        OutboxEventService service = mock(OutboxEventService.class);
        OutboxDeliveryReader reader = mock(OutboxDeliveryReader.class);
        OutboxChannelPublisher channelPublisher = mock(OutboxChannelPublisher.class);
        OutboxDeliveryKey key = new OutboxDeliveryKey("event-reader-failure", Channel.LOCAL);
        OutboxDeliveryKey sibling = new OutboxDeliveryKey("event-reader-failure", Channel.DISTRIBUTED);
        when(service.claim(key, WORKER_ID)).thenReturn(true);
        doThrow(new IllegalStateException("snapshot missing")).when(reader).require(key);

        listener(service, reader, channelPublisher).handle(committed(key));

        verify(service).markFailed(key, WORKER_ID, "snapshot missing");
        verify(service, never()).claim(sibling, WORKER_ID);
        verify(service, never()).markFailed(sibling, WORKER_ID, "snapshot missing");
        verifyNoInteractions(channelPublisher);
    }

    @Test
    void ordinaryChannelFailureMarksTheSameKeyFailed() {
        OutboxEventService service = mock(OutboxEventService.class);
        OutboxDeliveryReader reader = mock(OutboxDeliveryReader.class);
        OutboxChannelPublisher channelPublisher = mock(OutboxChannelPublisher.class);
        OutboxDeliveryKey key = new OutboxDeliveryKey("event-publish-failure", Channel.LOCAL);
        OutboxDelivery delivery = delivery(key);
        when(service.claim(key, WORKER_ID)).thenReturn(true);
        when(reader.require(key)).thenReturn(delivery);
        doThrow(new IllegalStateException("publisher boom")).when(channelPublisher).publish(delivery);

        listener(service, reader, channelPublisher).handle(committed(key));

        verify(service).markFailed(key, WORKER_ID, "publisher boom");
        verify(service, never()).markParked(
                org.mockito.ArgumentMatchers.<OutboxDeliveryKey>any(), anyString(), anyString());
    }

    @Test
    void targetMismatchParksTheSameKeyWithoutFallingBackOrRetrying() {
        OutboxEventService service = mock(OutboxEventService.class);
        OutboxDeliveryReader reader = mock(OutboxDeliveryReader.class);
        OutboxChannelPublisher channelPublisher = mock(OutboxChannelPublisher.class);
        OutboxDeliveryKey key = new OutboxDeliveryKey("event-target-mismatch", Channel.DISTRIBUTED);
        OutboxDelivery delivery = delivery(key);
        when(service.claim(key, WORKER_ID)).thenReturn(true);
        when(reader.require(key)).thenReturn(delivery);
        doThrow(new TransportTargetMismatchException("snapshot=kafka, adapter=redis"))
                .when(channelPublisher).publish(delivery);

        listener(service, reader, channelPublisher).handle(committed(key));

        verify(service).markParked(key, WORKER_ID, "snapshot=kafka, adapter=redis");
        verify(service, never()).markFailed(
                org.mockito.ArgumentMatchers.<OutboxDeliveryKey>any(), anyString(), anyString());
    }

    @Test
    void legacyDomainOverloadUsesTheLocalDeliveryKeyForStateTransitions() {
        EventBus eventBus = mock(EventBus.class);
        DomainEventBus domainEventBus = mock(DomainEventBus.class);
        OutboxEventService service = mock(OutboxEventService.class);
        OutboxDeliveryReader reader = mock(OutboxDeliveryReader.class);
        OutboxChannelPublisher channelPublisher = mock(OutboxChannelPublisher.class);
        WorkerIdGenerator workerIdGenerator = mock(WorkerIdGenerator.class);
        when(workerIdGenerator.currentWorkerId()).thenReturn(WORKER_ID);
        when(eventBus.domain()).thenReturn(domainEventBus);
        LegacyDomainEvent payload = new LegacyDomainEvent();
        GenericDomainEventData<LegacyDomainEvent> eventData = GenericDomainEventData.fromEvent(payload);
        OutboxDeliveryKey key = new OutboxDeliveryKey(payload.getId(), Channel.LOCAL);
        when(service.claim(key, WORKER_ID)).thenReturn(true);
        when(service.markSucceed(key, WORKER_ID)).thenReturn(true);
        EventPublisherListener listener = new EventPublisherListener(
                eventBus, service, workerIdGenerator, reader, channelPublisher);

        listener.handle(new DomainEventTransactionCommittedEvent(this, List.of(eventData)));

        verify(service).claim(key, WORKER_ID);
        verify(domainEventBus).publish(com.orion.api.event.EventProcessingMode.SYNC, eventData);
        verify(service).markSucceed(key, WORKER_ID);
        verify(service, never()).claim(payload.getId(), WORKER_ID);
        verifyNoInteractions(reader, channelPublisher);
    }

    private static EventPublisherListener listener(
            OutboxEventService service,
            OutboxDeliveryReader reader,
            OutboxChannelPublisher channelPublisher) {
        WorkerIdGenerator workerIdGenerator = mock(WorkerIdGenerator.class);
        when(workerIdGenerator.currentWorkerId()).thenReturn(WORKER_ID);
        return new EventPublisherListener(service, workerIdGenerator, reader, channelPublisher);
    }

    private OutboxDeliveryTransactionCommittedEvent committed(OutboxDeliveryKey key) {
        return new OutboxDeliveryTransactionCommittedEvent(this, List.of(key));
    }

    private static OutboxDelivery delivery(OutboxDeliveryKey key) {
        TestEvent event = new TestEvent(key.eventId(), "aggregate-" + key.eventId(), RAISED_AT);
        return new OutboxDelivery(
                new TestEventData(event.getId(), event, RAISED_AT),
                key.channel(),
                key.channel() == Channel.DISTRIBUTED ? "kafka" : null,
                key.channel() == Channel.DISTRIBUTED ? "orders.topic" : null,
                event.getArId(),
                "orders.created",
                1,
                null);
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

    private record TestEventData(String eventId, DomainEvent payload, Instant timestamp)
            implements EventData<DomainEvent> {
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
    }

    private static final class LegacyDomainEvent extends com.orion.core.event.DomainEvent {
    }
}
