package com.orion.example.application.command;

import com.orion.core.application.Command;
import com.orion.core.application.RequestHandler;
import com.orion.core.application.annotation.CommandHandler;
import com.orion.example.domain.Order;
import com.orion.example.domain.OrderId;
import com.orion.example.domain.OrderRepository;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;

/**
 * 订单创建命令处理器
 */
@CommandHandler
@RequiredArgsConstructor
public class OrderCreateCmdHandler
        implements RequestHandler<OrderCreateCmdHandler.OrderCreateCmd, OrderId> {

    private final OrderRepository orderRepository;

    /**
     * 订单创建命令
     *
     * @param customerId   客户ID
     * @param customerName 客户名称
     * @param totalAmount  订单总金额
     * @param remark       订单备注
     */
    @Validated
    public record OrderCreateCmd(
            @NotBlank(message = "客户ID不能为空")
            String customerId,

            @NotBlank(message = "客户名称不能为空")
            String customerName,

            @NotNull(message = "订单金额不能为空")
            @DecimalMin(value = "0.01", message = "订单金额必须大于0")
            BigDecimal totalAmount,

            String remark
    ) implements Command<OrderId> {
    }

    @Override
    public OrderId exec(OrderCreateCmd request) {
        // 使用领域模型的工厂方法创建订单
        Order order = Order.create(
                request.customerId(),
                request.customerName(),
                request.totalAmount(),
                request.remark()
        );

        // 保存订单（会自动发布领域事件）
        orderRepository.save(order);

        return order.getId();
    }
}