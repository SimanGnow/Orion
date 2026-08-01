package com.orion.it.event;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.EventData;
import com.orion.core.event.domain.TransactionCommittedEventPublisher;
import com.orion.event.bus.DomainEventBus;
import com.orion.event.bus.EventBus;
import com.orion.event.bus.IntegrationEventBus;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.DomainEventDataSnapshot;
import com.orion.event.core.delivery.DeliveryPlanner;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.outbox.core.port.OutboxDeliveryWriter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DurableEventPublisherTest {

    private static final String DURABLE_PUBLISHER =
            "com.orion.event.core.delivery.DurableEventPublisher";
    private static final String DEFAULT_DURABLE_PUBLISHER =
            "com.orion.spring.event.DefaultDurableEventPublisher";
    private static final String SIMPLE_EVENT_BUS_MANAGER =
            "com.orion.eventbus.inmemory.SimpleEventBusManager";
    private static final Instant RAISED_AT = Instant.parse("2026-08-02T11:00:00Z");

    @AfterEach
    void clearTransactionState() {
        TransactionSynchronizationManager.clear();
    }

    @Test
    void exposesTheDurablePublishAndKeyOnlyCommittedSignalShapes() throws Exception {
        Class<?> durablePublisher = loadRequiredClass(DURABLE_PUBLISHER);
        Class<?> defaultPublisher = loadRequiredClass(DEFAULT_DURABLE_PUBLISHER);
        Class<?> eventBusManager = loadRequiredClass(SIMPLE_EVENT_BUS_MANAGER);

        assertThat(durablePublisher.isInterface()).isTrue();
        Method publish = durablePublisher.getMethod("publish", Object.class, EventData.class);
        Method publishAll = durablePublisher.getMethod("publishAll", Object.class, List.class);
        assertThat(publish.getReturnType()).isEqualTo(void.class);
        assertThat(publishAll.getReturnType()).isEqualTo(void.class);
        assertThat(defaultPublisher).isAssignableTo(durablePublisher);
        assertThat(defaultPublisher.getConstructor(
                DeliveryPlanner.class, OutboxDeliveryWriter.class, TransactionCommittedEventPublisher.class))
                .isNotNull();

        Method eventBusPublish = EventBus.class.getMethod("publish", DomainEvent.class);
        assertThat(eventBusPublish.getReturnType()).isEqualTo(void.class);
        Method publishDeliveries = TransactionCommittedEventPublisher.class
                .getMethod("publishDeliveries", Object.class, List.class);
        assertThat(publishDeliveries.getReturnType()).isEqualTo(void.class);
        assertThat(Modifier.isAbstract(publishDeliveries.getModifiers())).isFalse();

        assertThat(eventBusManager.getConstructor(DomainEventBus.class, IntegrationEventBus.class)).isNotNull();
        assertThat(eventBusManager.getConstructor(
                DomainEventBus.class, IntegrationEventBus.class, durablePublisher)).isNotNull();
    }

    @Test
    void durablePublisherRequiresTheCallerTransactionBeforePlanningOrWriting() throws Exception {
        RecordingPlanner planner = new RecordingPlanner();
        RecordingWriter writer = new RecordingWriter();
        RecordingCommitter committer = new RecordingCommitter();

        assertThatIllegalStateException()
                .isThrownBy(() -> publish(newDurablePublisher(planner, writer, committer.proxy()),
                        this, eventData("event-no-transaction")))
                .withMessageContaining("transaction");

        assertThat(planner.invocations).isZero();
        assertThat(writer.appendCount).isZero();
        assertThat(committer.signalCount).isZero();
    }

    @Test
    void durablePublisherRequiresTransactionSynchronizationBeforePlanningOrWriting() throws Exception {
        RecordingPlanner planner = new RecordingPlanner();
        RecordingWriter writer = new RecordingWriter();
        RecordingCommitter committer = new RecordingCommitter();
        TransactionSynchronizationManager.setActualTransactionActive(true);

        assertThatIllegalStateException()
                .isThrownBy(() -> publish(newDurablePublisher(planner, writer, committer.proxy()),
                        this, eventData("event-no-synchronization")))
                .withMessageContaining("synchronization");

        assertThat(planner.invocations).isZero();
        assertThat(writer.appendCount).isZero();
        assertThat(committer.signalCount).isZero();
    }

    @Test
    void localPlanWritesOneSnapshotThenEmitsItsKey() throws Exception {
        TestEventData event = eventData("event-local");
        RecordingPlanner planner = new RecordingPlanner();
        OutboxDelivery delivery = delivery(event, Channel.LOCAL);
        planner.plan(event, List.of(delivery));
        RecordingWriter writer = new RecordingWriter();
        RecordingCommitter committer = new RecordingCommitter();
        writer.order = committer.order;
        beginTransaction();

        publish(newDurablePublisher(planner, writer, committer.proxy()), this, event);

        assertThat(writer.appendCount).isOne();
        assertThat(writer.deliveries).containsExactly(delivery);
        assertThat(committer.signalCount).isOne();
        assertThat(committer.keys).containsExactly(OutboxDeliveryKey.from(delivery));
        assertThat(committer.source).isSameAs(this);
        assertThat(committer.order).containsExactly("append", "signal");
    }

    @Test
    void distributedPlanWritesOneSnapshotThenEmitsItsKey() throws Exception {
        TestEventData event = eventData("event-distributed");
        RecordingPlanner planner = new RecordingPlanner();
        OutboxDelivery delivery = delivery(event, Channel.DISTRIBUTED);
        planner.plan(event, List.of(delivery));
        RecordingWriter writer = new RecordingWriter();
        RecordingCommitter committer = new RecordingCommitter();
        writer.order = committer.order;
        beginTransaction();

        publish(newDurablePublisher(planner, writer, committer.proxy()), this, event);

        assertThat(writer.appendCount).isOne();
        assertThat(writer.deliveries).containsExactly(delivery);
        assertThat(committer.keys).containsExactly(OutboxDeliveryKey.from(delivery));
        assertThat(committer.order).containsExactly("append", "signal");
    }

    @Test
    void threeArgumentPublisherFailsClosedForDistributedDeliveryBeforeWriterInteraction() throws Exception {
        TestEventData event = eventData("event-default-distributed");
        RecordingPlanner planner = new RecordingPlanner();
        planner.plan(event, List.of(delivery(event, Channel.DISTRIBUTED)));
        RecordingWriter writer = new RecordingWriter();
        RecordingCommitter committer = new RecordingCommitter();
        beginTransaction();

        assertThatIllegalStateException()
                .isThrownBy(() -> publish(newDefaultDurablePublisher(planner, writer, committer.proxy()), this, event))
                .withMessageContaining("EventBusImplementation");

        assertThat(writer.appendCount).isZero();
        assertThat(committer.signalCount).isZero();
    }

    @Test
    void localFirstPlanFailsBeforeWriterInteraction() throws Exception {
        TestEventData event = eventData("event-local-first");
        RecordingPlanner planner = new RecordingPlanner();
        planner.plan(event, List.of(delivery(event, Channel.LOCAL), delivery(event, Channel.DISTRIBUTED)));
        RecordingWriter writer = new RecordingWriter();
        RecordingCommitter committer = new RecordingCommitter();
        beginTransaction();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> publish(newDurablePublisher(planner, writer, committer.proxy()), this, event))
                .withMessageContaining("LOCAL_FIRST");

        assertThat(writer.appendCount).isZero();
        assertThat(committer.signalCount).isZero();
    }

    @Test
    void multiEventPlanningIsAllOrNothingAndDoesNotSignalBeforeAppend() throws Exception {
        TestEventData first = eventData("event-first");
        TestEventData second = eventData("event-second");
        RecordingPlanner planner = new RecordingPlanner();
        planner.plan(first, List.of(delivery(first, Channel.LOCAL)));
        IllegalArgumentException planningFailure = new IllegalArgumentException("planner sentinel");
        planner.failFor(second.getEventId(), planningFailure);
        RecordingWriter writer = new RecordingWriter();
        RecordingCommitter committer = new RecordingCommitter();
        beginTransaction();

        assertThatThrownBy(() -> publishAll(newDurablePublisher(planner, writer, committer.proxy()),
                this, List.of(first, second))).isSameAs(planningFailure);

        assertThat(planner.invocations).isEqualTo(2);
        assertThat(writer.appendCount).isZero();
        assertThat(committer.signalCount).isZero();
        assertThat(committer.order).isEmpty();
    }

    @Test
    void duplicateDeliveryKeyFailsBeforeWriterInteraction() throws Exception {
        TestEventData event = eventData("event-duplicate");
        RecordingPlanner planner = new RecordingPlanner();
        planner.plan(event, List.of(delivery(event, Channel.LOCAL), delivery(event, Channel.LOCAL)));
        RecordingWriter writer = new RecordingWriter();
        RecordingCommitter committer = new RecordingCommitter();
        beginTransaction();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> publish(newDurablePublisher(planner, writer, committer.proxy()), this, event))
                .withMessageContaining("duplicate delivery key");

        assertThat(writer.appendCount).isZero();
        assertThat(committer.signalCount).isZero();
    }

    @Test
    void twoArgumentManagerKeepsLegacyChannelsButPublishFailsWithoutDurableCapability() throws Exception {
        DomainEventBus domain = (mode, data) -> { };
        IntegrationEventBus integration = event -> CompletableFuture.completedFuture(event.getEventId());
        Class<?> managerType = loadRequiredClass(SIMPLE_EVENT_BUS_MANAGER);
        Object manager = managerType.getConstructor(DomainEventBus.class, IntegrationEventBus.class)
                .newInstance(domain, integration);

        assertThat(managerType.getMethod("domain").invoke(manager)).isSameAs(domain);
        assertThat(managerType.getMethod("integration").invoke(manager)).isSameAs(integration);
        assertThatIllegalStateException()
                .isThrownBy(() -> publishEventBus(manager, new TestEvent("event-no-capability", "ar", RAISED_AT)))
                .withMessageContaining("durable");
    }

    @Test
    void managerWrapsTheApiEventAndDelegatesToTheDurableCapability() throws Exception {
        DomainEventBus domain = (mode, data) -> { };
        IntegrationEventBus integration = event -> CompletableFuture.completedFuture(event.getEventId());
        AtomicReference<Object> source = new AtomicReference<>();
        AtomicReference<EventData<?>> data = new AtomicReference<>();
        Class<?> durableType = loadRequiredClass(DURABLE_PUBLISHER);
        Object durable = Proxy.newProxyInstance(
                durableType.getClassLoader(),
                new Class<?>[]{durableType},
                (proxy, method, args) -> {
                    if ("publish".equals(method.getName())) {
                        source.set(args[0]);
                        data.set((EventData<?>) args[1]);
                        return null;
                    }
                    throw new UnsupportedOperationException("Unexpected durable publisher call: " + method);
                });
        Class<?> managerType = loadRequiredClass(SIMPLE_EVENT_BUS_MANAGER);
        Object manager = managerType.getConstructor(DomainEventBus.class, IntegrationEventBus.class, durableType)
                .newInstance(domain, integration, durable);
        TestEvent event = new TestEvent("event-manager", "ar-manager", RAISED_AT);

        publishEventBus(manager, event);

        assertThat(source.get()).isSameAs(manager);
        assertThat(data.get()).isInstanceOf(DomainEventDataSnapshot.class);
        assertThat(data.get().getEventId()).isEqualTo(event.getId());
        assertThat(data.get().getPayload()).isSameAs(event);
        assertThat(data.get().getTimestamp()).isEqualTo(RAISED_AT);
    }

    private static Object newDurablePublisher(
            DeliveryPlanner planner,
            OutboxDeliveryWriter writer,
            TransactionCommittedEventPublisher committer) throws Exception {
        Class<?> type = loadRequiredClass(DEFAULT_DURABLE_PUBLISHER);
        return type.getConstructor(DeliveryPlanner.class, OutboxDeliveryWriter.class,
                        TransactionCommittedEventPublisher.class, boolean.class)
                .newInstance(planner, writer, committer, true);
    }

    private static Object newDefaultDurablePublisher(
            DeliveryPlanner planner,
            OutboxDeliveryWriter writer,
            TransactionCommittedEventPublisher committer) throws Exception {
        Class<?> type = loadRequiredClass(DEFAULT_DURABLE_PUBLISHER);
        return type.getConstructor(DeliveryPlanner.class, OutboxDeliveryWriter.class,
                        TransactionCommittedEventPublisher.class)
                .newInstance(planner, writer, committer);
    }

    private static void beginTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
    }

    private static void publish(Object publisher, Object source, EventData<? extends DomainEvent> event) {
        invoke(publisher, "publish", new Class<?>[]{Object.class, EventData.class}, source, event);
    }

    private static void publishAll(
            Object publisher,
            Object source,
            List<? extends EventData<? extends DomainEvent>> events) {
        invoke(publisher, "publishAll", new Class<?>[]{Object.class, List.class}, source, events);
    }

    private static void publishEventBus(Object eventBus, DomainEvent event) {
        invoke(eventBus, "publish", new Class<?>[]{DomainEvent.class}, event);
    }

    private static void invoke(Object target, String name, Class<?>[] parameterTypes, Object... arguments) {
        try {
            target.getClass().getMethod(name, parameterTypes).invoke(target, arguments);
        } catch (NoSuchMethodException | IllegalAccessException exception) {
            throw new AssertionError(exception);
        } catch (InvocationTargetException exception) {
            if (exception.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            if (exception.getCause() instanceof Error error) {
                throw error;
            }
            throw new AssertionError(exception.getCause());
        }
    }

    private static TestEventData eventData(String eventId) {
        return new TestEventData(eventId, new TestEvent(eventId, "ar-" + eventId, RAISED_AT), RAISED_AT);
    }

    private static OutboxDelivery delivery(TestEventData event, Channel channel) {
        return new OutboxDelivery(
                event,
                channel,
                channel == Channel.DISTRIBUTED ? "kafka" : null,
                channel == Channel.DISTRIBUTED ? "orders.published" : null,
                "partition-" + event.getEventId(),
                "orders.published",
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

    private static final class RecordingPlanner implements DeliveryPlanner {
        private final Map<String, List<OutboxDelivery>> deliveries = new HashMap<>();
        private String failingEventId;
        private RuntimeException failure;
        private int invocations;

        void plan(TestEventData event, List<OutboxDelivery> plan) {
            deliveries.put(event.getEventId(), List.copyOf(plan));
        }

        void failFor(String eventId, RuntimeException failure) {
            failingEventId = eventId;
            this.failure = failure;
        }

        @Override
        public List<OutboxDelivery> plan(EventData<? extends DomainEvent> event) {
            invocations++;
            if (event.getEventId().equals(failingEventId)) {
                throw failure;
            }
            List<OutboxDelivery> plan = deliveries.get(event.getEventId());
            if (plan == null) {
                throw new IllegalStateException("No planned deliveries for " + event.getEventId());
            }
            return plan;
        }
    }

    private static final class RecordingWriter implements OutboxDeliveryWriter {
        private int appendCount;
        private List<OutboxDelivery> deliveries = List.of();
        private List<String> order;

        @Override
        public void appendAll(List<OutboxDelivery> deliveries) {
            appendCount++;
            this.deliveries = List.copyOf(deliveries);
            if (order != null) {
                order.add("append");
            }
        }
    }

    private static final class RecordingCommitter {
        private int signalCount;
        private Object source;
        private List<OutboxDeliveryKey> keys = List.of();
        private final List<String> order = new ArrayList<>();

        TransactionCommittedEventPublisher proxy() {
            return (TransactionCommittedEventPublisher) Proxy.newProxyInstance(
                    TransactionCommittedEventPublisher.class.getClassLoader(),
                    new Class<?>[]{TransactionCommittedEventPublisher.class},
                    (proxy, method, arguments) -> {
                        if (method.getDeclaringClass() == Object.class) {
                            return objectMethod(proxy, method.getName(), arguments);
                        }
                        if ("publishDeliveries".equals(method.getName())) {
                            signalCount++;
                            source = arguments[0];
                            @SuppressWarnings("unchecked")
                            List<OutboxDeliveryKey> publishedKeys = (List<OutboxDeliveryKey>) arguments[1];
                            keys = List.copyOf(publishedKeys);
                            order.add("signal");
                            return null;
                        }
                        throw new UnsupportedOperationException("Unexpected committed publisher call: " + method);
                    });
        }
    }

    private static Object objectMethod(Object proxy, String name, Object[] arguments) {
        return switch (name) {
            case "toString" -> "test proxy";
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == arguments[0];
            default -> null;
        };
    }

    private static Class<?> loadRequiredClass(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException exception) {
            throw new AssertionError("Required U2 durable publisher type is missing: " + name, exception);
        }
    }
}
