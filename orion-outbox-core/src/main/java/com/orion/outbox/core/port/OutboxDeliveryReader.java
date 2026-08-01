package com.orion.outbox.core.port;

import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.OutboxDeliveryKey;

/**
 * 按持久化 delivery identity 重载不可变 Outbox 快照。
 *
 * <p>实现不得接收运行时 target、topic 或 planner；返回的路由字段必须来自已写入的行。</p>
 */
@FunctionalInterface
public interface OutboxDeliveryReader {

    /**
     * 读取一条已持久化的投递快照。
     *
     * @throws IllegalStateException 当该 key 对应的快照不存在或不再匹配时
     */
    OutboxDelivery require(OutboxDeliveryKey key);
}
