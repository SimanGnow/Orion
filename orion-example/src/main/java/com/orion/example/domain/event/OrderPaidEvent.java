package com.orion.example.domain.event;

import com.orion.core.event.DomainEvent;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.math.BigDecimal;

/**
 * 订单支付事件
 */
@Getter
@AllArgsConstructor
public class OrderPaidEvent extends DomainEvent {
    /** 订单ID */
    private final String orderId;

    /** 客户ID */
    private final String customerId;

    /** 支付金额 */
    private final BigDecimal paidAmount;
}
