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
 * 订单取消命令处理器
 */
@CommandHandler
@RequiredArgsConstructor
public class OrderCancelCmdHandler
        implements RequestHandler<OrderCancelCmdHandler.OrderCancelCmd, Void> {

    private final OrderRepository orderRepository;

    /**
     * 订单取消命令
     *
     * @param orderId 订单ID
     * @param reason  取消原因
     */
    @Validated
    public record OrderCancelCmd(
            @NotBlank(message = "订单ID不能为空")
            String orderId,

            @NotBlank(message = "取消原因不能为空")
            String reason
    ) implements Command<Void> {
    }

    @Override
    public Void exec(OrderCancelCmd request) {
        // 加载订单聚合根
        Order order = orderRepository.findById(new OrderId(request.orderId()))
                .orElseThrow(() -> new IllegalArgumentException("订单不存在: " + request.orderId()));

        // 执行取消业务逻辑
        order.cancel(request.reason());

        // 保存订单（会自动发布领域事件）
        orderRepository.save(order);

        return null;
    }
}
