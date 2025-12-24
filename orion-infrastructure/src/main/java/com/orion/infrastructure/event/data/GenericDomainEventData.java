package com.orion.infrastructure.event.data;

import com.orion.core.event.DomainEvent;
import com.orion.core.event.data.DomainEventData;
import com.orion.core.util.JsonUtil;
import com.orion.infrastructure.persistence.jpa.entity.DomainEventRecord;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.time.Instant;

@Getter
@Slf4j
public class GenericDomainEventData<T extends DomainEvent> implements DomainEventData<T> {
    private final String arId;
    private final String eventId;
    private final T payload;
    private final Instant timestamp;

    // 私有构造函数
    private GenericDomainEventData(T payload) {
        this.arId = payload.getArId();
        this.eventId = payload.getId();
        this.payload = payload;
        this.timestamp = payload.getRaisedAt();
    }

    @SuppressWarnings("unchecked")
    public static <T extends DomainEvent> GenericDomainEventData<T> fromRecord(DomainEventRecord record) {
        try {
            Class<T> eventType = (Class<T>) Class.forName(record.getEventClass());
            T payload = JsonUtil.parseObject(record.getEventData(), eventType);
            return new GenericDomainEventData<>(payload);
        } catch (Exception e) {
            throw new RuntimeException("事件解析失败", e);
        }
    }

    @SuppressWarnings("unchecked")
    public static <T extends DomainEvent> GenericDomainEventData<T> fromEvent(T event) {
        return new GenericDomainEventData<>(event);
    }
}
