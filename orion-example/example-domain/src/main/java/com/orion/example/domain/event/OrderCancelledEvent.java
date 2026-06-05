package com.orion.example.domain.event;

import com.orion.core.event.DomainEvent;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 订单取消事件
 */
@Getter
@AllArgsConstructor
public class OrderCancelledEvent extends DomainEvent {
    /** 订单ID */
    private final String orderId;

    /** 客户ID */
    private final String customerId;

    /** 取消原因 */
    private final String reason;
}
