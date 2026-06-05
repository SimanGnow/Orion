package com.orion.example.domain;

import com.orion.core.constans.Ids;
import com.orion.core.domain.AggregateRoot;
import com.orion.core.uid.IdGenerateService;
import com.orion.example.domain.event.OrderCancelledEvent;
import com.orion.example.domain.event.OrderCompletedEvent;
import com.orion.example.domain.event.OrderCreatedEvent;
import com.orion.example.domain.event.OrderPaidEvent;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

import static lombok.AccessLevel.PRIVATE;
import static lombok.AccessLevel.PROTECTED;

/**
 * 订单聚合根
 */
@Entity
@Table(name = "orders")
@Getter
@Setter(PRIVATE)
@NoArgsConstructor(access = PROTECTED)
public class Order extends AggregateRoot<OrderId> {

    /** 客户ID */
    @Column(name = "customer_id", nullable = false)
    private String customerId;

    /** 客户名称 */
    @Column(name = "customer_name", nullable = false)
    private String customerName;

    /** 订单总金额 */
    @Column(name = "total_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal totalAmount;

    /** 订单状态 */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private OrderStatus status;

    /** 订单备注 */
    @Column(name = "remark", length = 500)
    private String remark;

    /**
     * 私有构造函数，用于创建新订单
     */
    private Order(String customerId, String customerName, BigDecimal totalAmount, String remark) {
        super(new OrderId(IdGenerateService.generateAsString(Ids.SnowFlake)));
        this.customerId = customerId;
        this.customerName = customerName;
        this.totalAmount = totalAmount;
        this.status = OrderStatus.PENDING;
        this.remark = remark;
    }

    /**
     * 创建订单（工厂方法）
     *
     * @param customerId   客户ID
     * @param customerName 客户名称
     * @param totalAmount  订单总金额
     * @param remark       订单备注
     * @return 订单实例
     */
    public static Order create(String customerId, String customerName, BigDecimal totalAmount, String remark) {
        // 业务规则验证
        if (customerId == null || customerId.isBlank()) {
            throw new IllegalArgumentException("客户ID不能为空");
        }
        if (customerName == null || customerName.isBlank()) {
            throw new IllegalArgumentException("客户名称不能为空");
        }
        if (totalAmount == null || totalAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("订单金额必须大于0");
        }

        Order order = new Order(customerId, customerName, totalAmount, remark);
        // 发布订单创建事件
        order.raiseEvent(new OrderCreatedEvent(order.getId().getValue(), customerId, totalAmount));
        return order;
    }

    /**
     * 支付订单
     */
    public void pay() {
        if (this.status != OrderStatus.PENDING) {
            throw new IllegalStateException("只有待支付状态的订单才能支付");
        }
        this.status = OrderStatus.PAID;
        // 发布订单支付事件
        this.raiseEvent(new OrderPaidEvent(this.getId().getValue(), this.customerId, this.totalAmount));
    }

    /**
     * 取消订单
     *
     * @param reason 取消原因
     */
    public void cancel(String reason) {
        if (this.status == OrderStatus.COMPLETED) {
            throw new IllegalStateException("已完成的订单不能取消");
        }
        if (this.status == OrderStatus.CANCELLED) {
            throw new IllegalStateException("订单已经取消");
        }
        this.status = OrderStatus.CANCELLED;
        // 发布订单取消事件
        this.raiseEvent(new OrderCancelledEvent(this.getId().getValue(), this.customerId, reason));
    }

    /**
     * 完成订单
     */
    public void complete() {
        if (this.status != OrderStatus.PAID) {
            throw new IllegalStateException("只有已支付的订单才能完成");
        }
        this.status = OrderStatus.COMPLETED;
        // 发布订单完成事件
        this.raiseEvent(new OrderCompletedEvent(this.getId().getValue(), this.customerId));
    }
}
