package com.orion.spring.event.projection;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.projection.Projection;
import com.orion.projection.ProjectionCheckpointStore;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AsyncProjectionRegistrarNeutralTest {

    @Test
    void registrarDependsOnNeutralReceivedEventInvoker() {
        assertThat(Arrays.stream(AsyncProjectionRegistrar.class.getConstructors())
                .map(java.lang.reflect.Constructor::getParameterTypes))
                .singleElement()
                .satisfies(parameters -> assertThat(parameters[0])
                        .isEqualTo(ReceivedEventHandlerInvoker.class));
    }

    @Test
    void registersDistributedAndRejectsLocalFirstBrokerOnlyBindings() {
        ReceivedEventHandlerInvoker invoker = invoker();

        register(invoker, List.of(new DistributedProjection()));

        assertThat(invoker.getEnvelopeHandlerEventTypes())
                .containsExactly(DistributedEvent.class);
        assertThatThrownBy(() -> register(invoker, List.of(new LocalFirstProjection())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("异步投影")
                .hasMessageContaining("LOCAL_FIRST")
                .hasMessageContaining("broker-only");
    }

    @Test
    void rejectsLocalUnannotatedInterfaceAbstractAndRawBindings() {
        List<Projection<?>> invalid = List.of(
                new LocalProjection(),
                new UnannotatedProjection(),
                new InterfaceProjection(),
                new AbstractProjection(),
                new RawProjection());

        invalid.forEach(projection -> assertThatThrownBy(() -> register(invoker(), List.of(projection)))
                .isInstanceOf(IllegalStateException.class));
    }

    private static void register(
            ReceivedEventHandlerInvoker invoker,
            List<? extends Projection<?>> projections) {
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            for (int index = 0; index < projections.size(); index++) {
                Projection<?> projection = projections.get(index);
                context.registerBean("projection-" + index, Projection.class, () -> projection);
            }
            context.refresh();
            new AsyncProjectionRegistrar(invoker, checkpointStore(), context)
                    .afterSingletonsInstantiated();
        }
    }

    private static ReceivedEventHandlerInvoker invoker() {
        return new ReceivedEventHandlerInvoker(new NoOpRepository(), new EventHandlerRegistry(), "projection-test");
    }

    private static ProjectionCheckpointStore checkpointStore() {
        return checkpoint -> { };
    }

    @Published(delivery = Delivery.DISTRIBUTED, topic = "orders.distributed")
    record DistributedEvent(String id) implements DomainEvent {
        @Override public String getId() { return id; }
        @Override public Instant getRaisedAt() { return Instant.EPOCH; }
    }

    @Published(delivery = Delivery.LOCAL_FIRST, topic = "orders.local-first")
    record LocalFirstEvent(String id) implements DomainEvent {
        @Override public String getId() { return id; }
        @Override public Instant getRaisedAt() { return Instant.EPOCH; }
    }

    @Published(delivery = Delivery.LOCAL, topic = "orders.local")
    record LocalEvent(String id) implements DomainEvent {
        @Override public String getId() { return id; }
        @Override public Instant getRaisedAt() { return Instant.EPOCH; }
    }

    record UnannotatedEvent(String id) implements DomainEvent {
        @Override public String getId() { return id; }
        @Override public Instant getRaisedAt() { return Instant.EPOCH; }
    }

    @Published(delivery = Delivery.DISTRIBUTED, topic = "orders.abstract")
    abstract static class AbstractEvent implements DomainEvent { }

    static final class DistributedProjection implements Projection<DistributedEvent> {
        @Override public void on(DistributedEvent event) { }
    }

    static final class LocalFirstProjection implements Projection<LocalFirstEvent> {
        @Override public void on(LocalFirstEvent event) { }
    }

    static final class LocalProjection implements Projection<LocalEvent> {
        @Override public void on(LocalEvent event) { }
    }

    static final class UnannotatedProjection implements Projection<UnannotatedEvent> {
        @Override public void on(UnannotatedEvent event) { }
    }

    static final class InterfaceProjection implements Projection<DomainEvent> {
        @Override public void on(DomainEvent event) { }
    }

    static final class AbstractProjection implements Projection<AbstractEvent> {
        @Override public void on(AbstractEvent event) { }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    static final class RawProjection implements Projection {
        @Override public void on(DomainEvent event) { }
    }

    static final class NoOpRepository implements ReceivedEventRepository {
        @Override public void save(
                com.orion.api.event.data.DomainEventEnvelope<? extends DomainEvent> eventData,
                String consumerId) { }
        @Override public boolean exists(String consumerId, String eventId) { return false; }
    }
}
