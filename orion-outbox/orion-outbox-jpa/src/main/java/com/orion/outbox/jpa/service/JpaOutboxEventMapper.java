package com.orion.outbox.jpa.service;

import com.orion.core.event.DomainEvent;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.core.event.data.DomainEventData;
import com.orion.core.event.data.IntegrationEventData;
import com.orion.outbox.jpa.kit.GsonKit;
import com.orion.core.outbox.OutboxEventEntity;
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
     * 解析反序列化目标类：读优先 {@code event_type} 经 registry 解析（含白名单）；
     * 为空或无 registry 时回退 {@code event_class}（历史行兼容路径）。
     */
    private Class<?> resolveEventClass(OutboxEvent event) throws ClassNotFoundException {
        String eventTypeName = event.getEventTypeName();
        if (eventTypeRegistry != null && eventTypeName != null && !eventTypeName.isBlank()) {
            return eventTypeRegistry.resolve(eventTypeName, event.getSchemaVersion());
        }
        return Class.forName(event.getEventClass());
    }

    /**
     * 转换为领域事件数据
     */
    private DomainEventData<?> mapToDomainEventData(OutboxEvent event) throws ClassNotFoundException {
        Class<?> eventClass = resolveEventClass(event);
        DomainEvent payload = (DomainEvent) GsonKit.fromJson(event.getEventData(), eventClass);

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
        Class<?> eventClass = resolveEventClass(event);
        IntegrationEvent payload = (IntegrationEvent) GsonKit.fromJson(event.getEventData(), eventClass);

        return new IntegrationEventData<>() {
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
            public Class<IntegrationEvent> getType() {
                return (Class<IntegrationEvent>) eventClass;
            }
        };
    }
}
