package com.orion.example.application.handler;

import com.orion.event.core.domain.DomainEventHandler;
import com.orion.example.domain.event.OrderCancelledEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 订单取消事件处理器
 */
@Slf4j
@Component
public class OrderCancelledEventHandler implements DomainEventHandler<OrderCancelledEvent> {

    @Override
    public void handle(OrderCancelledEvent event) {
        log.info("订单已取消 - 订单ID: {}, 客户ID: {}, 取消原因: {}",
                event.getOrderId(),
                event.getCustomerId(),
                event.getReason());

        // 1. 触发库存恢复命令...
        // 2. 触发退款命令...
    }
}
