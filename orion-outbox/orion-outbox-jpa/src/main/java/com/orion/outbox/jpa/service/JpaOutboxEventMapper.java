package com.orion.outbox.jpa.service;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.IntegrationEvent;
import com.orion.api.event.data.DomainEventData;
import com.orion.api.event.data.EventData;
import com.orion.api.event.data.IntegrationEventData;
import com.orion.outbox.jpa.kit.GsonKit;
import com.orion.core.outbox.OutboxEventEntity;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.outbox.core.service.OutboxEventMapper;
import com.orion.outbox.jpa.entity.OutboxEvent;
import lombok.extern.slf4j.Slf4j;

import java.time.Instant;

/**
 * JPA 实现的 Outbox 事件映射器
 */
@Slf4j
public class JpaOutboxEventMapper implements OutboxEventMapper {

    /**
     * P2-4：反序列化时读优先 {@code event_type} 经 registry 解析（含 allowed-packages 白名单约束）；
     * {@code event_type} 为空（历史行）或 registry 缺席时回退 {@code event_class} 直接反射加载。
     * 允许为 {@code null}（无 registry 装配的纯回退场景，如独立单测）。
     */
    private final EventTypeRegistry eventTypeRegistry;

    public JpaOutboxEventMapper() {
        this(null);
    }

    public JpaOutboxEventMapper(EventTypeRegistry eventTypeRegistry) {
        this.eventTypeRegistry = eventTypeRegistry;
    }

    @Override
    public Object mapToEventData(Object event) {
        if (!(event instanceof OutboxEvent outboxEvent)) {
            throw new IllegalArgumentException("事件类型必须是 OutboxEvent: " + event.getClass());
        }

        if (outboxEvent.getEventKind() == null) {
            throw new IllegalArgumentException("事件种类不能为空");
        }

        try {
            if (outboxEvent.getEventKind() == OutboxEventEntity.EventType.DOMAIN) {
                return mapToDomainEventData(outboxEvent);
            } else {
                return mapToIntegrationEventData(outboxEvent);
            }
        } catch (Exception e) {
            log.error("事件数据转换失败 eventId: {} eventKind: {}",
                     outboxEvent.getEventId(), outboxEvent.getEventKind(), e);
            throw new RuntimeException("事件数据转换失败", e);
        }
    }

    /**
     * Restores the immutable delivery snapshot from the persisted row. {@code eventKind} is used only by
     * {@link #mapToEventData(Object)} to decode historic payload envelopes; routing always comes from the row.
     */
    @Override
    @SuppressWarnings("unchecked")
    public OutboxDelivery mapToDelivery(Object event) {
        if (!(event instanceof OutboxEvent outboxEvent)) {
            throw new IllegalArgumentException("事件类型必须是 OutboxEvent: " + event.getClass());
        }

        Object mappedEventData = mapToEventData(outboxEvent);
        if (!(mappedEventData instanceof EventData<?> eventData)
                || !(eventData.getPayload() instanceof com.orion.api.event.DomainEvent)) {
            throw new IllegalStateException("Outbox row did not decode to DomainEvent data: " + outboxEvent.getEventId());
        }
        EventData<? extends com.orion.api.event.DomainEvent> neutralEventData =
                (EventData<? extends com.orion.api.event.DomainEvent>) eventData;
        return new OutboxDelivery(
                neutralEventData,
                outboxEvent.getChannel(),
                outboxEvent.getTransportTarget(),
                outboxEvent.getTopic(),
                outboxEvent.getStreamId(),
                outboxEvent.getEventTypeName(),
                outboxEvent.getSchemaVersion(),
                outboxEvent.getOriginConsumerId());
    }

    /**
     * P2-10 upgrade-on-read：读优先经 {@code event_type} + {@code schema_version} 走
     * {@link EventTypeRegistry#resolveForRead}（P2-5 升级链 + P2-4 类型路由），再用 {@link GsonKit} 反序列化；
     * {@code event_type} 空或无 registry 时回退 {@code event_class} 直接反射（历史行兼容路径）。
     * <p>opt-in：仅已注册多版本逻辑类型升级；未注册 FQCN 事件 {@code latestVersion} 空 → 不升级、按原版本解析。
     */
    private Object deserializePayload(OutboxEvent event) throws ClassNotFoundException {
        String eventTypeName = event.getEventTypeName();
        if (eventTypeRegistry != null && eventTypeName != null && !eventTypeName.isBlank()) {
            EventTypeRegistry.ResolvedRead resolved = eventTypeRegistry.resolveForRead(
                    eventTypeName, event.getSchemaVersion(), event.getEventData());
            return GsonKit.fromJson(resolved.json(), resolved.type());
        }
        return GsonKit.fromJson(event.getEventData(), Class.forName(event.getEventClass()));
    }

    /**
     * 转换为领域事件数据
     */
    private DomainEventData<?> mapToDomainEventData(OutboxEvent event) throws ClassNotFoundException {
        DomainEvent payload = (DomainEvent) deserializePayload(event);

        return new DomainEventData<>() {
            @Override
            public String getEventId() {
                return event.getEventId();
            }

            @Override
            public DomainEvent getPayload() {
                return payload;
            }

            @Override
            public String getArId() {
                return "";
            }

            @Override
            public Instant getTimestamp() {
                return event.getRaisedAt() != null ? event.getRaisedAt() : event.getTimestamp();
            }
        };
    }

    /**
     * 转换为集成事件数据
     */
    private IntegrationEventData<?> mapToIntegrationEventData(OutboxEvent event) throws ClassNotFoundException {
        IntegrationEvent payload = (IntegrationEvent) deserializePayload(event);

        return new IntegrationEventData<IntegrationEvent>() {
            @Override
            public String getEventId() {
                return event.getEventId();
            }

            @Override
            public IntegrationEvent getPayload() {
                return payload;
            }

            @Override
            public Instant getTimestamp() {
                return event.getRaisedAt() != null ? event.getRaisedAt() : event.getTimestamp();
            }

            @Override
            public String getTopic() {
                return payload.getTopic();
            }

            @Override
            @SuppressWarnings("unchecked")
            public Class<IntegrationEvent> getType() {
                return (Class<IntegrationEvent>) (Class<?>) payload.getClass();
            }
        };
    }
}
