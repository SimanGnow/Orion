package com.orion.it.violation;

import com.orion.api.annotation.Published;
import com.orion.api.annotation.Subscribe;
import com.orion.api.event.Delivery;
import com.orion.core.event.integration.IntegrationEvent;

/**
 * P3-2a fixture：同时标注 {@code @Published(topic="published.first")} + {@code @Subscribe("subscribe.second")}。
 *
 * <p>验证 {@code @Published.topic} 优先级最高（验收③——同时存在 @Subscribe/类名时 @Published.topic 优先）。
 *
 * <p><b>GA-0a</b>：从 {@code com.orion.it.event} 迁到 {@code com.orion.it.violation} 兄弟包，
 * 避免污染同包 IT 扫描（详见 {@link DistributedNoTopicEvent} 迁包理由）。本 fixture 带
 * {@code @Published(DISTRIBUTED)} 但缺 {@code @RegisteredEvent}，会被 {@code PublishedEventContractValidator}
 * 判违例，故不能留在 {@code com.orion.it.event} 包。
 */
@Published(delivery = Delivery.DISTRIBUTED, topic = "published.first")
@Subscribe("subscribe.second")
public class DualTopicEvent extends IntegrationEvent {

    public DualTopicEvent() {
        super();
    }
}
