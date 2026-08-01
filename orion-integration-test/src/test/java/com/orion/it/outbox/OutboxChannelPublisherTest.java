package com.orion.it.outbox;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.EventProcessingMode;
import com.orion.api.event.data.DomainEventData;
import com.orion.api.event.data.EventData;
import com.orion.event.bus.DomainEventBus;
import com.orion.event.bus.EventBusImplementation;
import com.orion.event.bus.TransportTargetMismatchException;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDelivery;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.time.Instant;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OutboxChannelPublisherTest {

    private static final String SNAPSHOT =
            "com.orion.event.core.delivery.DomainEventDataSnapshot";
    private static final String PUBLISHER_PORT =
            "com.orion.outbox.core.port.OutboxChannelPublisher";
    private static final String DEFAULT_PUBLISHER =
            "com.orion.outbox.core.service.DefaultOutboxChannelPublisher";
    private static final Instant RAISED_AT = Instant.parse("2026-08-02T10:00:00Z");

    @Test
    void exposesNeutralSnapshotAndSingleChannelPublisherShapes() throws Exception {
        Class<?> snapshot = loadRequiredClass(SNAPSHOT);
        Class<?> publisherPort = loadRequiredClass(PUBLISHER_PORT);
        Class<?> publisher = loadRequiredClass(DEFAULT_PUBLISHER);

        assertThat(snapshot.isRecord()).isTrue();
        assertThat(DomainEventData.class).isAssignableFrom(snapshot);
        RecordComponent[] components = snapshot.getRecordComponents();
        assertThat(Arrays.stream(components).map(RecordComponent::getName))
                .containsExactly("eventId", "payload", "arId", "timestamp");
        assertThat(Arrays.stream(components).map(RecordComponent::getType))
                .containsExactly(String.class, DomainEvent.class, String.class, Instant.class);
        Method fromDelivery = snapshot.getMethod("from", OutboxDelivery.class);
        assertThat(Modifier.isStatic(fromDelivery.getModifiers())).isTrue();
        assertThat(fromDelivery.getReturnType()).isEqualTo(snapshot);

        assertThat(publisherPort.isInterface()).isTrue();
        Method[] abstractMethods = Arrays.stream(publisherPort.getDeclaredMethods())
                .filter(method -> Modifier.isAbstract(method.getModifiers()))
                .toArray(Method[]::new);
        assertThat(abstractMethods).hasSize(1);
        assertThat(abstractMethods[0].getName()).isEqualTo("publish");
        assertThat(abstractMethods[0].getParameterTypes()).containsExactly(OutboxDelivery.class);
        assertThat(abstractMethods[0].getReturnType()).isEqualTo(void.class);
        assertThat(publisherPort).isAssignableFrom(publisher);
        assertThat(publisher.getConstructor(DomainEventBus.class, EventBusImplementation.class)).isNotNull();
    }

    @Test
    void localDeliveryInvokesOnlyTheLocalBusWithPersistedData() throws Exception {
        RecordingDomainBus localBus = new RecordingDomainBus();
        RecordingBroker broker = new RecordingBroker();
        OutboxDelivery delivery = delivery("event-local", Channel.LOCAL);

        invokePublish(newPublisher(localBus, broker), delivery);

        assertThat(localBus.publishCount).isOne();
        assertThat(localBus.mode).isEqualTo(EventProcessingMode.SYNC);
        assertThat(localBus.data).isInstanceOf(loadRequiredClass(SNAPSHOT));
        assertThat(localBus.data.getEventId()).isEqualTo("event-local");
        assertThat(localBus.data.getPayload()).isSameAs(delivery.eventData().getPayload());
        assertThat(localBus.data.getTimestamp()).isEqualTo(RAISED_AT);
        assertThat(localBus.data.getArId()).isEqualTo("stored-partition-key");
        assertThat(broker.publishCount).isZero();
    }

    @Test
    void distributedDeliveryInvokesExactlyTheBrokerWithTheExactSnapshot() throws Exception {
        RecordingDomainBus localBus = new RecordingDomainBus();
        RecordingBroker broker = new RecordingBroker();
        OutboxDelivery delivery = delivery("event-distributed", Channel.DISTRIBUTED);

        invokePublish(newPublisher(localBus, broker), delivery);

        assertThat(localBus.publishCount).isZero();
        assertThat(broker.publishCount).isOne();
        assertThat(broker.delivery).isSameAs(delivery);
    }

    @Test
    void distributedDeliveryWithoutBrokerFailsBeforeAnyLocalDispatch() throws Exception {
        RecordingDomainBus localBus = new RecordingDomainBus();

        assertThatIllegalStateException()
                .isThrownBy(() -> invokePublish(newPublisher(localBus, null),
                        delivery("event-missing-broker", Channel.DISTRIBUTED)))
                .withMessageContaining("broker");

        assertThat(localBus.publishCount).isZero();
    }

    @Test
    void nullOrUnexpectedChannelFailsLoudlyWithoutDispatch() throws Exception {
        RecordingDomainBus localBus = new RecordingDomainBus();
        RecordingBroker broker = new RecordingBroker();
        Object publisher = newPublisher(localBus, broker);

        assertThatIllegalArgumentException().isThrownBy(() -> invokePublish(publisher, null));
        assertThatIllegalArgumentException().isThrownBy(() -> invokePublish(publisher,
                delivery("event-null-channel", null)));

        assertThat(localBus.publishCount).isZero();
        assertThat(broker.publishCount).isZero();
    }

    @Test
    void targetMismatchPropagatesWithoutRetryOrLocalFallback() throws Exception {
        RecordingDomainBus localBus = new RecordingDomainBus();
        RecordingBroker broker = new RecordingBroker();
        TransportTargetMismatchException mismatch =
                new TransportTargetMismatchException("snapshot target does not match active broker");
        broker.failure = mismatch;

        assertThatThrownBy(() -> invokePublish(newPublisher(localBus, broker),
                delivery("event-mismatch", Channel.DISTRIBUTED)))
                .isSameAs(mismatch);

        assertThat(localBus.publishCount).isZero();
        assertThat(broker.publishCount).isOne();
    }

    private static Object newPublisher(DomainEventBus localBus, EventBusImplementation broker) throws Exception {
        Class<?> publisher = loadRequiredClass(DEFAULT_PUBLISHER);
        return publisher.getConstructor(DomainEventBus.class, EventBusImplementation.class)
                .newInstance(localBus, broker);
    }

    private static void invokePublish(Object publisher, OutboxDelivery delivery) {
        try {
            publisher.getClass().getMethod("publish", OutboxDelivery.class).invoke(publisher, delivery);
        } catch (NoSuchMethodException | IllegalAccessException exception) {
            throw new AssertionError(exception);
        } catch (InvocationTargetException exception) {
            if (exception.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new AssertionError(exception.getCause());
        }
    }

    private static OutboxDelivery delivery(String eventId, Channel channel) {
        TestEvent payload = new TestEvent(eventId, "payload-ar-id", RAISED_AT);
        return new OutboxDelivery(
                new TestEventData(eventId, payload, RAISED_AT),
                channel,
                channel == Channel.DISTRIBUTED ? "kafka" : null,
                channel == Channel.DISTRIBUTED ? "stored.orders.topic" : null,
                "stored-partition-key",
                "stored.orders.created",
                3,
                "stored-origin-consumer");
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

    private static final class RecordingDomainBus implements DomainEventBus {
        private int publishCount;
        private EventProcessingMode mode;
        private DomainEventData<?> data;

        @Override
        public void publish(EventProcessingMode mode, DomainEventData<?> data) {
            publishCount++;
            this.mode = mode;
            this.data = data;
        }
    }

    private static final class RecordingBroker implements EventBusImplementation {
        private int publishCount;
        private OutboxDelivery delivery;
        private RuntimeException failure;

        @Override
        public String type() {
            return "kafka";
        }

        @Override
        public void publish(OutboxDelivery delivery) {
            publishCount++;
            this.delivery = delivery;
            if (failure != null) {
                throw failure;
            }
        }
    }

    private static Class<?> loadRequiredClass(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException exception) {
            throw new AssertionError("Required U2 channel publisher type is missing: " + name, exception);
        }
    }
}
