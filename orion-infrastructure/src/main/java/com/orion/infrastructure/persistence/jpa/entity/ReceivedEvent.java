package com.orion.infrastructure.persistence.jpa.entity;

import com.orion.core.event.data.IntegrationEventData;
import com.orion.core.util.JsonUtil;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "received_event", indexes = {
        @Index(name = "idx_event_id", columnList = "event_id", unique = true)
})
@Getter
@NoArgsConstructor
public class ReceivedEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 事件ID */
    private String eventId;

    /** 事件完整类名 */
    private String eventClass;

    /** 事件数据（JSON格式） */
    @Column(columnDefinition = "JSON")
    private String eventData;

    /** 创建时间 */
    @CreationTimestamp
    private Instant timestamp;

    /** 版本号（乐观锁） */
    @Version
    private Long version;

    public ReceivedEvent(IntegrationEventData<?> eventData) {
        this.eventData = JsonUtil.toJSONString(eventData.getPayload());
        this.eventClass = eventData.getPayload().getClass().getName();
        this.eventId = eventData.getPayload().getId();
    }
}
