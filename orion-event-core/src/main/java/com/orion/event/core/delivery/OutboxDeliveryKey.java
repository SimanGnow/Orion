package com.orion.event.core.delivery;

import java.util.Objects;

/**
 * 一条持久化 Outbox 投递行的不可变标识。
 *
 * <p>键中有意包含 {@link Channel}：U2 允许同一事件同时存在 LOCAL 和 DISTRIBUTED 投递，
 * 每次单行状态变更都必须精确指向其中一条。</p>
 */
public record OutboxDeliveryKey(String eventId, Channel channel) {

    public OutboxDeliveryKey {
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("eventId must not be null or blank");
        }
        if (channel == null) {
            throw new IllegalArgumentException("channel must not be null");
        }
    }

    public static OutboxDeliveryKey from(OutboxDelivery delivery) {
        Objects.requireNonNull(delivery, "delivery must not be null");
        return new OutboxDeliveryKey(delivery.eventData().getEventId(), delivery.channel());
    }
}
