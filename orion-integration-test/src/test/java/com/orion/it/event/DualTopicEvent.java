package com.orion.it.event;

import com.orion.api.annotation.Published;
import com.orion.api.annotation.Subscribe;
import com.orion.api.event.Delivery;
import com.orion.core.event.integration.IntegrationEvent;

/**
 * P3-2a fixture：同时标注 {@code @Published(topic="published.first")} + {@code @Subscribe("subscribe.second")}。
 *
 * <p>验证 {@code @Published.topic} 优先级最高（验收③——同时存在 @Subscribe/类名时 @Published.topic 优先）。
 */
@Published(delivery = Delivery.DISTRIBUTED, topic = "published.first")
@Subscribe("subscribe.second")
public class DualTopicEvent extends IntegrationEvent {

    public DualTopicEvent() {
        super();
    }
}