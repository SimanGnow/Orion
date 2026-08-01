package com.orion.outbox.jpa.service;

import com.orion.core.event.DomainEvent;
import com.orion.api.event.data.DomainEventData;
import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.outbox.OutboxEventEntity;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.registry.DefaultEventTypeRegistry;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.event.core.registry.RegisteredEvent;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.kit.GsonKit;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link JpaOutboxEventMapper} P2-4 行为：构造期 event_type/schema_version 双写 +
 * 反序列化读优先 {@code event_type}（经 {@link EventTypeRegistry} 解析 + 白名单）、回退 {@code event_class}。
 */
class JpaOutboxEventMapperTest {

    private static final String REGISTERED_TYPE = "sample.domain.registered";

    /** 测试用领域事件：core 抽象基类自动生成 id/raisedAt，Gson 字段级反序列化。 */
    static class SampleDomainEvent extends DomainEvent {
        private String name;

        SampleDomainEvent() {
        }

        SampleDomainEvent(String name) {
            this.name = name;
        }

        String getName() {
            return name;
        }
    }

    @RegisteredEvent(type = REGISTERED_TYPE, version = 2)
    static class RegisteredSampleDomainEvent extends DomainEvent {
        private String name;

        RegisteredSampleDomainEvent() {
        }

        RegisteredSampleDomainEvent(String name) {
            this.name = name;
        }
    }

    private static <T extends DomainEvent> DomainEventData<T> wrap(T event) {
        return new DomainEventData<>() {
            @Override
            public String getEventId() {
                return event.getId();
            }

            @Override
            public T getPayload() {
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

    /** 包装并指定聚合 ID（测试 P2-6 stream_id 派生）。 */
    private static <T extends DomainEvent> DomainEventData<T> wrap(T event, String arId) {
        return new DomainEventData<>() {
            @Override
            public String getEventId() {
                return event.getId();
            }

            @Override
            public T getPayload() {
                return event;
            }

            @Override
            public String getArId() {
                return arId;
            }

            @Override
            public Instant getTimestamp() {
                return event.getRaisedAt();
            }
        };
    }

    @Test
    void constructorDualWritesEventTypeNameAndSchemaVersion() {
        OutboxEvent row = new OutboxEvent(wrap(new SampleDomainEvent("x")));

        assertThat(row.getEventKind()).isEqualTo(OutboxEventEntity.EventType.DOMAIN);
        assertThat(row.getEventClass()).isEqualTo(SampleDomainEvent.class.getName());
        // 双写：业务事件类型默认 = FQCN，schema 版本默认 1
        assertThat(row.getEventTypeName()).isEqualTo(SampleDomainEvent.class.getName());
        assertThat(row.getSchemaVersion()).isEqualTo(1);
    }

    @Test
    void constructorUsesRegisteredEventMetadataWhenPresent() {
        OutboxEvent row = new OutboxEvent(wrap(new RegisteredSampleDomainEvent("x")));

        assertThat(row.getEventKind()).isEqualTo(OutboxEventEntity.EventType.DOMAIN);
        assertThat(row.getEventClass()).isEqualTo(RegisteredSampleDomainEvent.class.getName());
        assertThat(row.getEventTypeName()).isEqualTo(REGISTERED_TYPE);
        assertThat(row.getSchemaVersion()).isEqualTo(2);
    }

    @Test
    void constructorDerivesStreamIdFromAggregateId() {
        // P2-6：有聚合 ID 时 stream_id = arId；sequence_no 固定 0
        OutboxEvent row = new OutboxEvent(wrap(new SampleDomainEvent("x"), "order-agg-1"));

        assertThat(row.getStreamId()).isEqualTo("order-agg-1");
        assertThat(row.getSequenceNo()).isZero();
    }

    @Test
    void constructorFallsBackStreamIdToEventIdWhenNoAggregateId() {
        // P2-6：无聚合 ID（arId 为空）时 stream_id 回退 event_id
        SampleDomainEvent event = new SampleDomainEvent("x");
        OutboxEvent row = new OutboxEvent(wrap(event, null));

        assertThat(row.getStreamId()).isEqualTo(event.getId());
        assertThat(row.getStreamId()).isEqualTo(row.getEventId());
        assertThat(row.getSequenceNo()).isZero();
    }

    @Test
    void mapperPrefersRegistryResolutionWhenEventTypeNamePresent() {
        EventTypeRegistry registry = new DefaultEventTypeRegistry();
        registry.register("sample.created", 1, SampleDomainEvent.class);

        OutboxEvent row = new OutboxEvent(wrap(new SampleDomainEvent("hello")));
        // 模拟已用逻辑类型落库的行：event_type = 逻辑名（非 FQCN），event_class 仍为 FQCN
        row.setEventTypeName("sample.created");
        row.setSchemaVersion(1);

        Object data = new JpaOutboxEventMapper(registry).mapToEventData(row);

        assertThat(data).isInstanceOf(DomainEventData.class);
        Object payload = ((DomainEventData<?>) data).getPayload();
        assertThat(payload).isInstanceOf(SampleDomainEvent.class);
        assertThat(((SampleDomainEvent) payload).getName()).isEqualTo("hello");
    }

    @Test
    void mapperFallsBackToEventClassWhenEventTypeNameNull() {
        // 历史行：event_type 列为空 → 回退 event_class（acceptance #2）
        OutboxEvent row = new OutboxEvent(wrap(new SampleDomainEvent("world")));
        row.setEventTypeName(null);

        Object data = new JpaOutboxEventMapper(new DefaultEventTypeRegistry()).mapToEventData(row);

        assertThat(((DomainEventData<?>) data).getPayload()).isInstanceOf(SampleDomainEvent.class);
    }

    @Test
    void mapperRejectsNonWhitelistedClassOnRegistryPath() {
        // event_type = FQCN（默认双写），registry 白名单不含该包 → 拒绝加载（acceptance #4）
        EventTypeRegistry registry = new DefaultEventTypeRegistry(List.of("com.example.allowed"));
        OutboxEvent row = new OutboxEvent(wrap(new SampleDomainEvent("z")));

        assertThatThrownBy(() -> new JpaOutboxEventMapper(registry).mapToEventData(row))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void mapperWithoutRegistryUsesEventClass() {
        // 无 registry（旧装配/独立单测）→ 纯 Class.forName(event_class) 行为
        OutboxEvent row = new OutboxEvent(wrap(new SampleDomainEvent("legacy")));

        Object data = new JpaOutboxEventMapper().mapToEventData(row);

        assertThat(((DomainEventData<?>) data).getPayload()).isInstanceOf(SampleDomainEvent.class);
    }

    @Test
    void neutralDeliveryCopiesEveryPersistedSnapshotFieldRatherThanEventKindRoute() {
        Instant persistedRaisedAt = Instant.parse("2026-08-02T08:00:00Z");
        SampleDomainEvent payload = new SampleDomainEvent("snapshot");
        OutboxEvent row = new OutboxEvent(wrap(payload));
        row.setRaisedAt(persistedRaisedAt);
        row.setEventTypeName("stored.order.created");
        row.setSchemaVersion(7);
        row.setStreamId("stored-partition-key");
        row.setChannel(Channel.DISTRIBUTED);
        row.setTransportTarget("stored-kafka");
        row.setTopic("stored.orders.topic");
        row.setOriginConsumerId("stored-origin-consumer");

        OutboxDelivery delivery = mapToDelivery(new JpaOutboxEventMapper(), row);

        assertThat(delivery.eventData().getEventId()).isEqualTo(row.getEventId());
        assertThat(delivery.eventData().getTimestamp()).isEqualTo(persistedRaisedAt);
        assertThat(delivery.eventData().getPayload()).isInstanceOf(SampleDomainEvent.class);
        assertThat(delivery.channel()).isEqualTo(Channel.DISTRIBUTED);
        assertThat(delivery.transportTarget()).isEqualTo("stored-kafka");
        assertThat(delivery.topic()).isEqualTo("stored.orders.topic");
        assertThat(delivery.partitionKey()).isEqualTo("stored-partition-key");
        assertThat(delivery.eventType()).isEqualTo("stored.order.created");
        assertThat(delivery.schemaVersion()).isEqualTo(7);
        assertThat(delivery.originConsumerId()).isEqualTo("stored-origin-consumer");
    }

    @Test
    void neutralDeliveryKeepsHistoricalIntegrationPayloadButUsesPersistedChannel() {
        Instant persistedRaisedAt = Instant.parse("2026-08-02T08:05:00Z");
        LegacyIntegrationEvent payload = new LegacyIntegrationEvent();
        OutboxEvent row = new OutboxEvent();
        row.setEventId(payload.getId());
        row.setEventClass(LegacyIntegrationEvent.class.getName());
        row.setEventData(GsonKit.toJson(payload));
        row.setEventKind(OutboxEventEntity.EventType.INTEGRATION);
        row.setRaisedAt(persistedRaisedAt);
        row.setChannel(Channel.LOCAL);
        row.setTransportTarget(null);
        row.setTopic(null);
        row.setStreamId("legacy-partition-key");
        row.setEventTypeName(null);
        row.setSchemaVersion(1);

        OutboxDelivery delivery = mapToDelivery(new JpaOutboxEventMapper(), row);

        assertThat(delivery.eventData()).isInstanceOf(IntegrationEventData.class);
        assertThat(delivery.eventData().getPayload()).isInstanceOf(LegacyIntegrationEvent.class);
        assertThat(delivery.eventData().getTimestamp()).isEqualTo(persistedRaisedAt);
        assertThat(delivery.channel()).isEqualTo(Channel.LOCAL);
        assertThat(delivery.transportTarget()).isNull();
        assertThat(delivery.topic()).isNull();
        assertThat(delivery.partitionKey()).isEqualTo("legacy-partition-key");
    }

    private static OutboxDelivery mapToDelivery(JpaOutboxEventMapper mapper, OutboxEvent row) {
        try {
            Method method = JpaOutboxEventMapper.class.getMethod("mapToDelivery", Object.class);
            return (OutboxDelivery) method.invoke(mapper, row);
        } catch (NoSuchMethodException exception) {
            throw new AssertionError("JpaOutboxEventMapper must expose mapToDelivery(Object)", exception);
        } catch (IllegalAccessException exception) {
            throw new AssertionError(exception);
        } catch (InvocationTargetException exception) {
            if (exception.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new AssertionError(exception.getCause());
        }
    }

    static class LegacyIntegrationEvent extends com.orion.core.event.integration.IntegrationEvent {
        LegacyIntegrationEvent() {
            super();
        }
    }
}
