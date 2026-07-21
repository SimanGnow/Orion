package com.orion.event.core.integration;

import com.orion.api.event.IntegrationEvent;
import com.orion.api.event.data.IntegrationEventData;

/**
 * envelope-aware 集成事件处理器（C3a，ADR-0006 §2.3/§2.7）。
 *
 * <p>与 {@link IntegrationHandler}（payload-only {@code handle(E)}）并行的新 handler 类型，
 * 接收完整 {@link IntegrationEventData} envelope（含 broker 位点，若为 {@link PositionedIntegrationEventData}）。
 * 由 {@code IntegrationEventHandlerInvoker} 在同一幂等事务内调用：
 * deserialize -> invoker 幂等 save(received_event) -> envelope-aware handler 执行投影 + checkpoint
 * -> 同一事务提交 received_event + read model + checkpoint -> listener ACK / commit broker offset。</p>
 *
 * <p><b>同事务硬约束</b>（C3a design baseline）：received_event、读模型写入、checkpoint 必须同事务闭合。
 * 不能让 received_event 先于 checkpoint 单独成功--否则重投时 invoker 幂等 skip，投影 handler 不再跑，
 * checkpoint 不会被修复。</p>
 *
 * @param <E> 集成事件类型
 * @since 2.1-C3a
 */
public interface IntegrationEventDataHandler<E extends IntegrationEvent> {

    /**
     * 处理集成事件 envelope（含 broker 位点，若 available）。
     *
     * @param eventData 集成事件数据（可能为 {@link PositionedIntegrationEventData}，含 {@link BrokerPosition}）
     * @throws RuntimeException 处理失败时抛出，触发重试
     */
    void handle(IntegrationEventData<E> eventData) throws RuntimeException;
}
