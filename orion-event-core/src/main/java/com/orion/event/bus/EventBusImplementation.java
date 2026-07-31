package com.orion.event.bus;

import com.orion.event.core.delivery.OutboxDelivery;

/**
 * 分布式事件传输适配器的中性同步发布端口。
 */
public interface EventBusImplementation {

    /** 适配器的 canonical transport target。 */
    String type();

    /** 同步发布不可变快照；成功返回，失败抛出。 */
    void publish(OutboxDelivery delivery);
}
