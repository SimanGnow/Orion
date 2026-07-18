package com.orion.example.application.handler;

import com.orion.event.core.domain.DomainEventHandler;
import com.orion.example.domain.event.OrderCreatedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 订单创建事件处理器
 */
@Slf4j
@Component
public class OrderCreatedEventHandler implements DomainEventHandler<OrderCreatedEvent> {

    @Override
    public void handle(OrderCreatedEvent event) {
        log.info("订单已创建 - 订单ID: {}, 客户ID: {}, 金额: {}",
                event.getOrderId(),
                event.getCustomerId(),
                event.getTotalAmount());

        // 触发库存更新命令...
    }
}
