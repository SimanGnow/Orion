package com.orion.event.transport;

import com.orion.event.core.delivery.OutboxDelivery;

/**
 * 中性事件传输适配器的同步发送端口。
 *
 * <p>调用方只能发送已经规划并持久化的 {@link OutboxDelivery} 快照；传输适配器不得重新规划路由。</p>
 */
public interface EventTransport {

    /** 返回适配器处理的 canonical transport target。 */
    String transportTarget();

    /** 同步发送不可变快照；成功返回，失败抛出。 */
    void send(OutboxDelivery delivery);
}
