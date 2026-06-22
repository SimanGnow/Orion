package com.orion.it.event;

import com.orion.api.annotation.Published;
import com.orion.api.annotation.Subscribe;
import com.orion.api.event.Delivery;
import com.orion.core.event.integration.IntegrationEvent;

/**
 * P3-2a review followup fixture：{@code @Published(delivery=DISTRIBUTED)} 缺 topic + {@code @Subscribe("subscribe.fallback")}。
 *
 * <p>验证 {@code @Published} 事件 topic 缺失时<b>不回退</b> {@code @Subscribe}（10 §7.4.2 红线）——
 * {@link com.orion.event.core.integration.DefaultTopicResolver} 返回 {@code null}（非 "subscribe.fallback"），
 * {@code RedisEventBus} 对 {@code delivery≠LOCAL} 抛 fail-fast 异常。
 */
@Published(delivery = Delivery.DISTRIBUTED)
@Subscribe("subscribe.fallback")
public class PublishedDistributedNoTopicWithSubscribeEvent extends IntegrationEvent {

    public PublishedDistributedNoTopicWithSubscribeEvent() {
        super();
    }
}