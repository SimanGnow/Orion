package com.orion.it.event;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.core.event.integration.IntegrationEvent;

/**
 * P3-2a review followup fixture：{@code @Published(delivery=DISTRIBUTED, topic="   ")} 纯空白 topic。
 *
 * <p>验证 {@code @Published.topic} 空白值被视为缺失——{@link com.orion.event.core.integration.DefaultTopicResolver}
 * 返回 {@code null}（非空白字符串），{@code RedisEventBus} 对 {@code delivery≠LOCAL} 抛 fail-fast 异常，
 * 不生成空白 stream key。
 */
@Published(delivery = Delivery.DISTRIBUTED, topic = "   ")
public class PublishedDistributedBlankTopicEvent extends IntegrationEvent {

    public PublishedDistributedBlankTopicEvent() {
        super();
    }
}