package com.orion.it.violation;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;

import java.time.Instant;

/** 用于验证启动契约校验的测试专用非法 canonical 事件。 */
@Published(delivery = Delivery.DISTRIBUTED)
public final class PublishedDistributedMissingContractEvent implements DomainEvent {
    @Override
    public String getId() {
        return "invalid-contract-event";
    }

    @Override
    public Instant getRaisedAt() {
        return Instant.EPOCH;
    }
}
