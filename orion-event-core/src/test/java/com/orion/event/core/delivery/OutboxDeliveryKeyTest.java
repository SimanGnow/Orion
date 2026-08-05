package com.orion.event.core.delivery;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.time.Instant;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OutboxDeliveryKeyTest {

    private static final String KEY_TYPE = "com.orion.event.core.delivery.OutboxDeliveryKey";

    @Test
    void declaresTheExactPerChannelIdentityAndSnapshotFactory() throws Exception {
        Class<?> keyType = requiredKeyType();

        assertThat(keyType.isRecord()).isTrue();
        assertThat(Arrays.stream(keyType.getRecordComponents())
                .map(RecordComponent::getName))
                .containsExactly("eventId", "channel");
        assertThat(Arrays.stream(keyType.getRecordComponents())
                .map(RecordComponent::getType))
                .containsExactly(String.class, Channel.class);

        Method from = keyType.getMethod("from", OutboxDelivery.class);
        assertThat(from.getReturnType()).isEqualTo(keyType);

        Object key = from.invoke(null, distributedDelivery("event-42"));
        assertThat(keyType.getMethod("eventId").invoke(key)).isEqualTo("event-42");
        assertThat(keyType.getMethod("channel").invoke(key)).isEqualTo(Channel.DISTRIBUTED);
    }

    @Test
    void rejectsNullOrBlankEventIdAndNullChannel() throws Exception {
        Constructor<?> constructor = requiredKeyType().getConstructor(String.class, Channel.class);

        assertInvalid(constructor, null, Channel.LOCAL);
        assertInvalid(constructor, "", Channel.LOCAL);
        assertInvalid(constructor, " \t", Channel.LOCAL);
        assertInvalid(constructor, "event-42", null);
    }

    private static Class<?> requiredKeyType() {
        try {
            return Class.forName(KEY_TYPE);
        } catch (ClassNotFoundException exception) {
            throw new AssertionError("U2 delivery key is missing: " + KEY_TYPE, exception);
        }
    }

    private static void assertInvalid(Constructor<?> constructor, String eventId, Channel channel) {
        assertThatThrownBy(() -> constructor.newInstance(eventId, channel))
                .isInstanceOf(InvocationTargetException.class)
                .hasCauseInstanceOf(IllegalArgumentException.class);
    }

    private static OutboxDelivery distributedDelivery(String eventId) {
        DomainEvent event = new DomainEvent() {
            @Override
            public String getId() {
                return eventId;
            }

            @Override
            public Instant getRaisedAt() {
                return Instant.parse("2026-08-01T00:00:00Z");
            }
        };
        DomainEventEnvelope<DomainEvent> eventData = new DomainEventEnvelope<>() {
            @Override
            public String getEventId() {
                return eventId;
            }

            @Override
            public DomainEvent getPayload() {
                return event;
            }

            @Override
            public Instant getTimestamp() {
                return Instant.parse("2026-08-01T00:00:00Z");
            }

            @Override
            public String getArId() {
                return event.getArId();
            }
        };
        return new OutboxDelivery(eventData, Channel.DISTRIBUTED, "redis", "orders.events", "order-42",
                "order.created", 1, null);
    }
}
