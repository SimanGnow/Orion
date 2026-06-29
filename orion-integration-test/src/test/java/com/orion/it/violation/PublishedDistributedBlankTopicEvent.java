package com.orion.it.violation;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.core.event.integration.IntegrationEvent;

/**
 * P3-2a review followup fixture：{@code @Published(delivery=DISTRIBUTED, topic="   ")} 纯空白 topic。
 *
 * <p>验证 {@code @Published.topic} 空白值被视为缺失——{@link com.orion.event.core.integration.DefaultTopicResolver}
 * 返回 {@code null}（非空白字符串），{@code RedisEventBus} 对 {@code delivery≠LOCAL} 抛 fail-fast 异常，
 * 不生成空白 stream key。
 *
 * <p><b>GA-0a</b>：从 {@code com.orion.it.event} 迁到 {@code com.orion.it.violation} 兄弟包，
 * 避免污染同包 IT 扫描（详见 {@link DistributedNoTopicEvent} 迁包理由）。
 */
@Published(delivery = Delivery.DISTRIBUTED, topic = "   ")
public class PublishedDistributedBlankTopicEvent extends IntegrationEvent {

    public PublishedDistributedBlankTopicEvent() {
        super();
    }
}
