package com.orion.it.event;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.core.event.integration.IntegrationEvent;

/**
 * P3-2a fixture：{@code @Published(delivery=LOCAL)}（默认值，无 topic，无 @RegisteredEvent）。
 *
 * <p>验证零元数据事件解析出 {@code delivery=LOCAL} / {@code mode=AUTO} / 无 topic / 无 schemaVersion
 * （默认值红线验收①）。
 */
@Published(delivery = Delivery.LOCAL)
public class PublishedLocalEvent extends IntegrationEvent {

    public PublishedLocalEvent() {
        super();
    }
}