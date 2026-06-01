package com.orion.core.event;

import com.orion.core.constans.Ids;
import com.orion.core.domain.AggregateRoot;
import com.orion.core.uid.IdGenerateService;
import com.orion.core.uid.policy.UuidGenerator;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

import static java.time.Instant.now;

@Getter
public abstract class DomainEvent implements com.orion.api.event.DomainEvent, Event {
    /** 事件ID，不能为空 */
    private final String id;

    /** 事件对应的聚合根ID，不能为空 */
    private String arId;

    /** 事件产生时间 */
    private final Instant raisedAt;

    /**
     * 聚合版本号（用于幂等与顺序判定）
     */
    @Setter
    private Long version;


    protected DomainEvent() {
        this.raisedAt = now();
        this.id = "event-" + IdGenerateService.generateAsString(Ids.Uuid);
    }

    public void setArInfo(AggregateRoot<?> ar) {
        this.arId = ar.getId().getValue();
    }

}
