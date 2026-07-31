package com.orion.outbox.jpa.entity;

import com.orion.api.event.data.DomainEventData;
import com.orion.core.event.DomainEvent;
import com.orion.core.event.data.GenericIntegrationEventData;
import com.orion.event.core.delivery.Channel;
import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** U1 compatible Java/JPA contract for nullable Outbox delivery snapshots. */
class OutboxSnapshotContractTest {

    @Test
    void bothPublishedOutboxContractsProvideCompatibleSnapshotDefaults() throws Exception {
        LegacyCoreEntity coreDomain = new LegacyCoreEntity(
                com.orion.core.outbox.OutboxEventEntity.EventType.DOMAIN);
        LegacyCoreEntity coreIntegration = new LegacyCoreEntity(
                com.orion.core.outbox.OutboxEventEntity.EventType.INTEGRATION);
        assertCompatibleDefaults(com.orion.core.outbox.OutboxEventEntity.class, coreDomain, Channel.LOCAL);
        assertCompatibleDefaults(com.orion.core.outbox.OutboxEventEntity.class, coreIntegration, Channel.DISTRIBUTED);

        LegacyPortEntity portDomain = new LegacyPortEntity(
                com.orion.outbox.core.port.OutboxEventEntity.EventType.DOMAIN);
        LegacyPortEntity portIntegration = new LegacyPortEntity(
                com.orion.outbox.core.port.OutboxEventEntity.EventType.INTEGRATION);
        assertCompatibleDefaults(com.orion.outbox.core.port.OutboxEventEntity.class, portDomain, Channel.LOCAL);
        assertCompatibleDefaults(
                com.orion.outbox.core.port.OutboxEventEntity.class,
                portIntegration,
                Channel.DISTRIBUTED);
    }

    @Test
    void entityMapsExactlyFourNullableSnapshotColumns() {
        assertColumn("channel", "channel", 16);
        Field channel = requiredField("channel");
        assertThat(channel.getType()).isEqualTo(Channel.class);
        assertThat(channel.getAnnotation(Enumerated.class).value()).isEqualTo(EnumType.STRING);

        assertColumn("transportTarget", "transport_target", 16);
        assertColumn("topic", "topic", 255);
        assertColumn("originConsumerId", "origin_consumer_id", 255);
    }

    @Test
    void constructorWritesOnlyTheLegacySingleChannelTopology() throws Exception {
        SampleDomainEvent domainEvent = new SampleDomainEvent();
        OutboxEvent domainRow = new OutboxEvent(wrap(domainEvent));
        assertThat(invoke(domainRow, "getChannel")).isEqualTo(Channel.LOCAL);
        assertReservedSnapshotIsNull(domainRow);

        SampleIntegrationEvent integrationEvent = new SampleIntegrationEvent();
        OutboxEvent distributedRow = new OutboxEvent(GenericIntegrationEventData.fromEvent(integrationEvent));
        assertThat(invoke(distributedRow, "getChannel")).isEqualTo(Channel.DISTRIBUTED);
        assertReservedSnapshotIsNull(distributedRow);
    }

    @Test
    void nullPersistedChannelFallsBackToLegacyEventKind() throws Exception {
        OutboxEvent row = new OutboxEvent();
        row.setEventKind(com.orion.core.outbox.OutboxEventEntity.EventType.INTEGRATION);

        assertThat(requiredField("channel").get(row)).isNull();
        assertThat(invoke(row, "getChannel")).isEqualTo(Channel.DISTRIBUTED);
    }

    private static void assertCompatibleDefaults(Class<?> contract, Object entity, Channel expected) throws Exception {
        Method getChannel = requiredMethod(contract, "getChannel");
        assertThat(getChannel.isDefault()).isTrue();
        assertThat(getChannel.invoke(entity)).isEqualTo(expected);
        for (String name : new String[]{"getTransportTarget", "getTopic", "getOriginConsumerId"}) {
            Method getter = requiredMethod(contract, name);
            assertThat(getter.isDefault()).isTrue();
            assertThat(getter.invoke(entity)).isNull();
        }
    }

    private static void assertColumn(String fieldName, String columnName, int length) {
        Field field = requiredField(fieldName);
        Column column = field.getAnnotation(Column.class);
        assertThat(column).as(fieldName + " must be a JPA column").isNotNull();
        assertThat(column.name()).isEqualTo(columnName);
        assertThat(column.length()).isEqualTo(length);
        assertThat(column.nullable()).isTrue();
    }

    private static void assertReservedSnapshotIsNull(OutboxEvent row) throws Exception {
        assertThat(invoke(row, "getTransportTarget")).isNull();
        assertThat(invoke(row, "getTopic")).isNull();
        assertThat(invoke(row, "getOriginConsumerId")).isNull();
    }

    private static Object invoke(Object target, String methodName) throws Exception {
        return requiredMethod(target.getClass(), methodName).invoke(target);
    }

    private static Method requiredMethod(Class<?> type, String methodName) {
        try {
            return type.getMethod(methodName);
        } catch (NoSuchMethodException exception) {
            throw new AssertionError("Required U1 snapshot getter is missing: " + type.getName() + "#" + methodName, exception);
        }
    }

    private static Field requiredField(String fieldName) {
        try {
            Field field = OutboxEvent.class.getDeclaredField(fieldName);
            field.setAccessible(true);
            return field;
        } catch (NoSuchFieldException exception) {
            throw new AssertionError("Required U1 snapshot field is missing: OutboxEvent#" + fieldName, exception);
        }
    }

    private static DomainEventData<SampleDomainEvent> wrap(SampleDomainEvent event) {
        return new DomainEventData<>() {
            @Override
            public String getEventId() {
                return event.getId();
            }

            @Override
            public SampleDomainEvent getPayload() {
                return event;
            }

            @Override
            public String getArId() {
                return event.getArId();
            }

            @Override
            public Instant getTimestamp() {
                return event.getRaisedAt();
            }
        };
    }

    private static final class SampleDomainEvent extends DomainEvent {
    }

    private static final class SampleIntegrationEvent extends com.orion.core.event.integration.IntegrationEvent {
    }

    private abstract static class LegacyEntitySupport {
        public String getEventId() {
            return "legacy-event";
        }

        public String getEventClass() {
            return "legacy.Event";
        }

        public String getEventData() {
            return "{}";
        }

        public Integer getRetryCount() {
            return 0;
        }

        public boolean prepareForRetry() {
            return false;
        }

        public void setErrorMessage(String errorMessage) {
            // No-op legacy fixture.
        }
    }

    private static final class LegacyCoreEntity extends LegacyEntitySupport
            implements com.orion.core.outbox.OutboxEventEntity {
        private final EventType eventKind;
        private EventState state = EventState.INIT;

        private LegacyCoreEntity(EventType eventKind) {
            this.eventKind = eventKind;
        }

        @Override
        public EventType getEventKind() {
            return eventKind;
        }

        @Override
        public EventState getState() {
            return state;
        }

        @Override
        public void setState(EventState state) {
            this.state = state;
        }
    }

    private static final class LegacyPortEntity extends LegacyEntitySupport
            implements com.orion.outbox.core.port.OutboxEventEntity {
        private final EventType eventKind;
        private EventState state = EventState.INIT;

        private LegacyPortEntity(EventType eventKind) {
            this.eventKind = eventKind;
        }

        @Override
        public EventType getEventKind() {
            return eventKind;
        }

        @Override
        public EventState getState() {
            return state;
        }

        @Override
        public void setState(EventState state) {
            this.state = state;
        }
    }
}
