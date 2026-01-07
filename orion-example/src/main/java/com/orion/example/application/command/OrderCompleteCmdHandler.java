package com.orion.example.application.command;

import com.orion.core.application.Command;
import com.orion.core.application.RequestHandler;
import com.orion.core.application.annotation.CommandHandler;
import com.orion.example.domain.Order;
import com.orion.example.domain.OrderId;
import com.orion.example.domain.OrderRepository;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;

/**
 * 订单完成命令处理器
 */
@CommandHandler
@RequiredArgsConstructor
public class OrderCompleteCmdHandler
        implements RequestHandler<OrderCompleteCmdHandler.OrderCompleteCmd, Void> {

    private final OrderRepository orderRepository;

    /**
     * 订单完成命令
     *
     * @param orderId 订单ID
     */
    @Validated
    public record OrderCompleteCmd(
            @NotBlank(message = "订单ID不能为空")
            String orderId
    ) implements Command<Void> {
    }

    @Override
    public Void exec(OrderCompleteCmd request) {
        // 加载订单聚合根
        Order order = orderRepository.findById(new OrderId(request.orderId()))
                .orElseThrow(() -> new IllegalArgumentException("订单不存在: " + request.orderId()));

        // 执行完成业务逻辑
        order.complete();

        // 保存订单（会自动发布领域事件）
        orderRepository.save(order);

        return null;
    }
}
