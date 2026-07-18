package com.orion.example.application.handler;

import com.orion.event.core.domain.DomainEventHandler;
import com.orion.example.domain.event.OrderCompletedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 订单完成事件处理器
 */
@Slf4j
@Component
public class OrderCompletedEventHandler implements DomainEventHandler<OrderCompletedEvent> {

    @Override
    public void handle(OrderCompletedEvent event) {
        log.info("订单已完成 - 订单ID: {}, 客户ID: {}",
                event.getOrderId(),
                event.getCustomerId());
    }
}
