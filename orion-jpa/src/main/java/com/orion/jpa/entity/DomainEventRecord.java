package com.orion.jpa.entity;

import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.event.core.registry.RegisteredEvent;
import com.orion.outbox.jpa.kit.GsonKit;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 事件记录表
 */
@Entity
@Table(name = "event_record", indexes = {
    @Index(name = "idx_aggregate_id", columnList = "aggregate_id"),
    // P0-5: event_id 升级为唯一索引（防止重复持久化）
    @Index(name = "uk_event_id", columnList = "event_id", unique = true)
})
@Getter
@NoArgsConstructor
public class DomainEventRecord {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 事件ID */
    private String eventId;
    
    /** 聚合根ID */
    private String aggregateId;

    /** 事件完整类名 */
    private String eventClass;

    /**
     * 业务事件类型（列 event_type）：P2-4 替代 className 做反序列化路由；2.0 双写期默认 = eventClass（FQCN）。
     * 读路径接入 EventTypeRegistry/codec 由 P2-8 完成（本任务仅落库 + 双写）。
     */
    @Column(name = "event_type", length = 255)
    private String eventType;

    /** 事件 schema 版本（列 schema_version），默认 1。 */
    @Column(name = "schema_version", nullable = false)
    @org.hibernate.annotations.ColumnDefault("1")
    private int schemaVersion = 1;
    
    /** 事件数据（JSON格式） */
    @Column(columnDefinition = "JSON")
    private String eventData;
    
    /** 事件产生时间 */
    private Instant raisedAt;

    /** 事件对应的聚合版本（来自聚合的 @Version） */
    private Long eventVersion;

    
    /** 版本号（乐观锁） */
    @Version
    private Long version;

    public DomainEventRecord(DomainEventEnvelope<?> eventData) {
        var payload = eventData.getPayload();
        this.eventData = GsonKit.toJson(payload);
        this.eventClass = payload.getClass().getName();
        applyRegisteredEventMetadata(payload);
        this.aggregateId = eventData.getArId();
        this.eventId = eventData.getEventId();
        this.raisedAt = eventData.getTimestamp();
        // 从事件载荷读取版本与序号（若为空则保持null，便于兼容历史数据）
        try {
            java.lang.reflect.Method mv = payload.getClass().getMethod("getVersion");
            Object v = mv.invoke(payload);
            if (v instanceof Number n) this.eventVersion = n.longValue();
        } catch (Exception ignore) {}
        // 当前架构不需要同版本内事件序号（如需要可后续扩展）
    }

    public DomainEventRecord(String aggregateId, String eventId, String eventClass, String eventData, Instant raisedAt) {
        this.aggregateId = aggregateId;
        this.eventId = eventId;
        this.eventClass = eventClass;
        this.eventType = eventClass; // P2-4 双写：业务事件类型默认 = FQCN
        this.schemaVersion = 1;
        this.eventData = eventData;
        this.raisedAt = raisedAt;
    }

    private void applyRegisteredEventMetadata(Object payload) {
        RegisteredEvent registered = payload.getClass().getAnnotation(RegisteredEvent.class);
        if (registered != null) {
            this.eventType = registered.type();
            this.schemaVersion = registered.version();
            return;
        }
        // 未标注 @RegisteredEvent 的事件保持 P2-4 兼容双写：业务事件类型 = FQCN，schema 版本 = 1
        this.eventType = this.eventClass;
        this.schemaVersion = 1;
    }
}
