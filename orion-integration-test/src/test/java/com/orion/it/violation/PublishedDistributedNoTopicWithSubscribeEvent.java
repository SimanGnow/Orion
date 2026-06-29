package com.orion.it.violation;

import com.orion.api.annotation.Published;
import com.orion.api.annotation.Subscribe;
import com.orion.api.event.Delivery;
import com.orion.core.event.integration.IntegrationEvent;

/**
 * P3-2a review followup fixture：{@code @Published(delivery=DISTRIBUTED)} 缺 topic + {@code @Subscribe("subscribe.fallback")}。
 *
 * <p>验证 {@code @Published} 事件 topic 缺失时不回退 {@code @Subscribe}（10 §7.4.2 红线）——
 * {@link com.orion.event.core.integration.DefaultTopicResolver} 返回 {@code null}（非 "subscribe.fallback"），
 * {@code RedisEventBus} 对 {@code delivery≠LOCAL} 抛 fail-fast 异常。
 *
 * <p><b>GA-0a</b>：从 {@code com.orion.it.event} 迁到 {@code com.orion.it.violation} 兄弟包，
 * 避免污染同包 IT 扫描（详见 {@link DistributedNoTopicEvent} 迁包理由）。
 */
@Published(delivery = Delivery.DISTRIBUTED)
@Subscribe("subscribe.fallback")
public class PublishedDistributedNoTopicWithSubscribeEvent extends IntegrationEvent {

    public PublishedDistributedNoTopicWithSubscribeEvent() {
        super();
    }
}
