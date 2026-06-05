package com.orion.example.api;

import com.orion.core.application.mediator.IMediator;
import com.orion.example.application.command.OrderCancelCmdHandler;
import com.orion.example.application.command.OrderCompleteCmdHandler;
import com.orion.example.application.command.OrderCreateCmdHandler;
import com.orion.example.application.command.OrderPayCmdHandler;
import com.orion.example.domain.OrderId;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    @Resource
    private IMediator mediator;

    /**
     * 创建订单
     *
     * @param cmd 创建订单命令
     * @return 订单ID
     */
    @PostMapping
    public ResponseEntity<String> createOrder(@Valid @RequestBody OrderCreateCmdHandler.OrderCreateCmd cmd) {
        OrderId orderId = mediator.send(cmd);
        return ResponseEntity.ok(orderId.getValue());
    }

    /**
     * 支付订单
     *
     * @param orderId 订单ID
     * @return 成功响应
     */
    @PostMapping("/{orderId}/pay")
    public ResponseEntity<Void> payOrder(@PathVariable("orderId") String orderId) {
        OrderPayCmdHandler.OrderPayCmd cmd = new OrderPayCmdHandler.OrderPayCmd(orderId);
        mediator.send(cmd);
        return ResponseEntity.ok().build();
    }

    /**
     * 完成订单
     *
     * @param orderId 订单ID
     * @return 成功响应
     */
    @PostMapping("/{orderId}/complete")
    public ResponseEntity<Void> completeOrder(@PathVariable("orderId") String orderId) {
        OrderCompleteCmdHandler.OrderCompleteCmd cmd = new OrderCompleteCmdHandler.OrderCompleteCmd(orderId);
        mediator.send(cmd);
        return ResponseEntity.ok().build();
    }

    /**
     * 取消订单
     *
     * @param cmd     取消订单命令
     * @return 成功响应
     */
    @PostMapping("/cancel")
    public ResponseEntity<Void> cancelOrder(@Valid @RequestBody OrderCancelCmdHandler.OrderCancelCmd cmd) {
        mediator.send(cmd);
        return ResponseEntity.ok().build();
    }
}
