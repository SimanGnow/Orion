package com.orion.it.event;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;
import com.orion.event.core.registry.RegisteredEvent;

import java.time.Instant;

/**
 * P3-2a fixture：纯 {@link DomainEvent}（非 IntegrationEvent）+ {@code @Published(delivery=LOCAL)}。
 *
 * <p>验证 {@code @Published} 也适用于 {@code DomainEvent}（{@code MetadataResolver} 接受任意事件类），
 * 零元数据事件行为等价今日纯 {@code DomainEvent}（{@code delivery=LOCAL}）。
 */
@Published(delivery = Delivery.LOCAL)
@RegisteredEvent(type = "domain.local", version = 1)
public class PublishedDomainEvent implements DomainEvent {

    @Override
    public String getId() {
        return "domain-evt-1";
    }

    @Override
    public Instant getRaisedAt() {
        return Instant.now();
    }

    @Override
    public String getArId() {
        return "ar-1";
    }

    @Override
    public Long getVersion() {
        return 1L;
    }
}