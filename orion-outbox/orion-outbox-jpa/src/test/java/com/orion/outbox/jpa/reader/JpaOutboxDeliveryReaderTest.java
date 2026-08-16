package com.orion.outbox.jpa.reader;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.outbox.core.service.OutboxEventMapper;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class JpaOutboxDeliveryReaderTest {

    private static final String READER_PORT = "com.orion.outbox.core.port.OutboxDeliveryReader";
    private static final String JPA_READER = "com.orion.outbox.jpa.reader.JpaOutboxDeliveryReader";

    @Test
    void exposesCompositeKeySnapshotReaderAndNeutralMapperShapes() throws Exception {
        Class<?> readerPort = loadRequiredClass(READER_PORT);
        Class<?> reader = loadRequiredClass(JPA_READER);

        Method require = readerPort.getMethod("require", OutboxDeliveryKey.class);
        assertThat(require.getReturnType()).isEqualTo(OutboxDelivery.class);
        assertThat(readerPort).isAssignableFrom(reader);
        assertThat(reader.getConstructor(OutboxEventRepository.class, OutboxEventMapper.class)).isNotNull();

        Method mapToDelivery = OutboxEventMapper.class.getMethod("mapToDelivery", Object.class);
        assertThat(mapToDelivery.getReturnType()).isEqualTo(OutboxDelivery.class);
    }

    @Test
    void requiresTheExactPersistedChannelSnapshot() throws Exception {
        OutboxDeliveryKey expectedKey = new OutboxDeliveryKey("event-1", Channel.DISTRIBUTED);
        OutboxEvent storedRow = new OutboxEvent();
        storedRow.setEventId("event-1");
        storedRow.setChannel(Channel.DISTRIBUTED);
        List<OutboxDeliveryKey> reads = new ArrayList<>();
        OutboxDelivery expectedDelivery = delivery("event-1", Channel.DISTRIBUTED);

        Object reader = newReader(
                repositoryReturning(expectedKey, storedRow, reads),
                mapperReturning(storedRow, expectedDelivery));

        assertThat(require(reader, expectedKey)).isSameAs(expectedDelivery);
        assertThat(reads).containsExactly(expectedKey);
    }

    @Test
    void missingPersistedSnapshotFailsLoudly() throws Exception {
        Object reader = newReader(
                repositoryReturning(null, null, new ArrayList<>()),
                mapperReturning(null, null));

        assertThatIllegalStateException()
                .isThrownBy(() -> require(reader, new OutboxDeliveryKey("missing", Channel.LOCAL)))
                .withMessageContaining("snapshot")
                .withMessageContaining("missing");
    }

    private static Object newReader(OutboxEventRepository repository, OutboxEventMapper mapper) throws Exception {
        Class<?> reader = loadRequiredClass(JPA_READER);
        return reader.getConstructor(OutboxEventRepository.class, OutboxEventMapper.class)
                .newInstance(repository, mapper);
    }

    private static OutboxDelivery require(Object reader, OutboxDeliveryKey key) {
        try {
            Method require = reader.getClass().getMethod("require", OutboxDeliveryKey.class);
            return (OutboxDelivery) require.invoke(reader, key);
        } catch (NoSuchMethodException | IllegalAccessException exception) {
            throw new AssertionError(exception);
        } catch (InvocationTargetException exception) {
            if (exception.getCause() instanceof IllegalStateException illegalStateException) {
                throw illegalStateException;
            }
            if (exception.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new AssertionError(exception.getCause());
        }
    }

    private static OutboxEventRepository repositoryReturning(
            OutboxDeliveryKey expectedKey,
            OutboxEvent storedRow,
            List<OutboxDeliveryKey> reads) {
        return (OutboxEventRepository) Proxy.newProxyInstance(
                OutboxEventRepository.class.getClassLoader(),
                new Class<?>[]{OutboxEventRepository.class},
                (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return objectMethod(proxy, method.getName(), args);
                    }
                    if ("findByEventIdAndChannel".equals(method.getName())) {
                        OutboxDeliveryKey actualKey = new OutboxDeliveryKey((String) args[0], (Channel) args[1]);
                        reads.add(actualKey);
                        return actualKey.equals(expectedKey) ? storedRow : null;
                    }
                    throw new UnsupportedOperationException("Unexpected repository call: " + method);
                });
    }

    private static OutboxEventMapper mapperReturning(OutboxEvent expectedRow, OutboxDelivery delivery) {
        return (OutboxEventMapper) Proxy.newProxyInstance(
                OutboxEventMapper.class.getClassLoader(),
                new Class<?>[]{OutboxEventMapper.class},
                (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return objectMethod(proxy, method.getName(), args);
                    }
                    if ("mapToDelivery".equals(method.getName()) && args[0] == expectedRow) {
                        return delivery;
                    }
                    throw new UnsupportedOperationException("Unexpected mapper call: " + method);
                });
    }

    private static Object objectMethod(Object proxy, String name, Object[] args) {
        return switch (name) {
            case "toString" -> "test proxy";
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == args[0];
            default -> null;
        };
    }

    private static OutboxDelivery delivery(String eventId, Channel channel) {
        TestEvent event = new TestEvent(eventId);
        return new OutboxDelivery(
                new TestEventEnvelope(eventId, event),
                channel,
                channel == Channel.DISTRIBUTED ? "kafka" : null,
                channel == Channel.DISTRIBUTED ? "stored.topic" : null,
                "partition-key",
                "stored.type",
                2,
                null);
    }

    private record TestEvent(String id) implements DomainEvent {
        @Override
        public String getId() {
            return id;
        }

        @Override
        public Instant getRaisedAt() {
            return Instant.parse("2026-08-02T09:00:00Z");
        }
    }

    private record TestEventEnvelope(String eventId, DomainEvent payload) implements DomainEventEnvelope<DomainEvent> {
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
            return Instant.parse("2026-08-02T09:00:00Z");
        }

        @Override
        public String getArId() {
            return payload.getArId();
        }
    }

    private static Class<?> loadRequiredClass(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException exception) {
            throw new AssertionError("Required U2 snapshot reader type is missing: " + name, exception);
        }
    }
}
