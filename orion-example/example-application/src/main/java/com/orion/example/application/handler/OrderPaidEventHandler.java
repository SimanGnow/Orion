package com.orion.example.application.handler;

import com.orion.event.core.domain.DomainEventHandler;
import com.orion.example.domain.event.OrderPaidEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 订单支付事件处理器
 */
@Slf4j
@Component
public class OrderPaidEventHandler implements DomainEventHandler<OrderPaidEvent> {

    @Override
    public void handle(OrderPaidEvent event) {
        log.info("订单已支付 - 订单ID: {}, 客户ID: {}, 支付金额: {}",
                event.getOrderId(),
                event.getCustomerId(),
                event.getPaidAmount());

        // 1. 触发发货命令...
        // 2. 触发会员积分更新命令...
    }
}
