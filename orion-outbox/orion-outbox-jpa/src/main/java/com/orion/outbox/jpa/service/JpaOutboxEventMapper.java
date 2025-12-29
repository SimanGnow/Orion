package com.orion.outbox.jpa.service;

import com.orion.core.event.DomainEvent;
import com.orion.core.event.IntegrationEvent;
import com.orion.core.event.data.DomainEventData;
import com.orion.core.event.data.IntegrationEventData;
import com.orion.core.outbox.OutboxEventEntity;
import com.orion.core.util.JsonUtil;
import com.orion.outbox.core.service.OutboxEventMapper;
import com.orion.outbox.jpa.entity.OutboxEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * JPA 实现的 Outbox 事件映射器
 */
@Slf4j
public class JpaOutboxEventMapper implements OutboxEventMapper {

    @Override
    public Object mapToEventData(Object event) {
        if (!(event instanceof OutboxEvent outboxEvent)) {
            throw new IllegalArgumentException("事件类型必须是 OutboxEvent: " + event.getClass());
        }

        if (outboxEvent.getEventType() == null) {
            throw new IllegalArgumentException("事件类型不能为空");
        }

        try {
            if (outboxEvent.getEventType() == OutboxEventEntity.EventType.DOMAIN) {
                return mapToDomainEventData(outboxEvent);
            } else {
                return mapToIntegrationEventData(outboxEvent);
            }
        } catch (Exception e) {
            log.error("事件数据转换失败 eventId: {} eventType: {}",
                     outboxEvent.getEventId(), outboxEvent.getEventType(), e);
            throw new RuntimeException("事件数据转换失败", e);
        }
    }

    /**
     * 转换为领域事件数据
     */
    private DomainEventData<?> mapToDomainEventData(OutboxEvent event) throws ClassNotFoundException {
        Class<?> eventClass = Class.forName(event.getEventClass());
        DomainEvent payload = (DomainEvent) JsonUtil.parseObject(event.getEventData(), eventClass);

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
        Class<?> eventClass = Class.forName(event.getEventClass());
        IntegrationEvent payload = (IntegrationEvent) JsonUtil.parseObject(event.getEventData(), eventClass);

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
