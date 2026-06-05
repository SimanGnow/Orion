package com.orion.example.domain.event;

import com.orion.core.event.DomainEvent;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.math.BigDecimal;

/**
 * 订单创建事件
 */
@Getter
@AllArgsConstructor
public class OrderCreatedEvent extends DomainEvent {
    /** 订单ID */
    private final String orderId;

    /** 客户ID */
    private final String customerId;

    /** 订单金额 */
    private final BigDecimal totalAmount;
}
