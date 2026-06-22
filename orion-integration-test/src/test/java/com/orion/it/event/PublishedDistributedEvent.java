package com.orion.it.event;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.EventProcessingMode;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.event.core.registry.RegisteredEvent;

/**
 * P3-2a fixture：{@code @Published(delivery=DISTRIBUTED, topic="order.published")} + {@code @RegisteredEvent}。
 *
 * <p>验证 {@code @Published.topic} 最高优先级 + {@code schemaVersion} 来自 {@code @RegisteredEvent.version()}。
 */
@Published(delivery = Delivery.DISTRIBUTED, topic = "order.published", mode = EventProcessingMode.SYNC)
@RegisteredEvent(type = "order.published", version = 2)
public class PublishedDistributedEvent extends IntegrationEvent {

    public PublishedDistributedEvent() {
        super();
    }
}