package com.orion.jpa;

import com.orion.core.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.outbox.jpa.kit.GsonKit;
import com.orion.jpa.entity.DomainEventRecord;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.time.Instant;

@Getter
@Slf4j
public class GenericDomainEventData<T extends DomainEvent> implements DomainEventEnvelope<T> {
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

    /** 无 registry 的兼容入口：按 {@code event_class} 直接反射（历史行 / 事件溯源未装配 registry）。 */
    public static <T extends DomainEvent> GenericDomainEventData<T> fromRecord(DomainEventRecord record) {
        return fromRecord(record, null);
    }

    /**
     * P2-10 upgrade-on-read：registry 在场且 {@code event_type} 有值时，经
     * {@link EventTypeRegistry#resolveForRead}（P2-5 升级链 + P2-4 类型路由）把存储版本的事件升级到最新版本再反序列化；
     * 否则回退 {@code event_class} 直接反射（历史行 / 无 registry，向后兼容）。
     */
    @SuppressWarnings("unchecked")
    public static <T extends DomainEvent> GenericDomainEventData<T> fromRecord(DomainEventRecord record,
                                                                              EventTypeRegistry registry) {
        try {
            String eventType = record.getEventType();
            T payload;
            if (registry != null && eventType != null && !eventType.isBlank()) {
                EventTypeRegistry.ResolvedRead resolved = registry.resolveForRead(
                        eventType, record.getSchemaVersion(), record.getEventData());
                payload = (T) GsonKit.fromJson(resolved.json(), resolved.type());
            } else {
                Class<T> clazz = (Class<T>) Class.forName(record.getEventClass());
                payload = GsonKit.fromJson(record.getEventData(), clazz);
            }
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
