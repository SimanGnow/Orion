package com.orion.event.core.integration;

import com.orion.api.event.IntegrationEvent;
import com.orion.api.event.data.IntegrationEventData;

/**
 * envelope-aware 集成事件处理器（C3a，ADR-0006 §2.3/§2.7）。
 *
 * <p>与 {@link IntegrationHandler}（payload-only {@code handle(E)}）并行的新 handler 类型，
 * 接收完整 {@link IntegrationEventData} envelope（含 broker 位点，若为 {@link PositionedIntegrationEventData}）。
 * 由 {@code IntegrationEventHandlerInvoker} 在同一幂等 JPA 事务内调用：
 * deserialize -> invoker 幂等 save(received_event) -> envelope-aware handler 执行投影 + checkpoint
 * -> JPA 资源提交 -> listener ACK / commit broker offset。</p>
 *
 * <p><b>事务边界（C3a / C3b）</b>：
 * <ul>
 *   <li><b>同一 JPA 资源路径（C3a 强一致）</b>：若 handler 写的读模型与 {@code received_event} / checkpoint
 *       同属 invoker {@code @Transactional} 的 JPA 数据源，则三写同事务闭合。
 *       不能让 received_event 先于 checkpoint 单独成功——否则重投时 invoker 幂等 skip，
 *       投影 handler 不再跑，checkpoint 不会被修复。</li>
 *   <li><b>Mongo（或其它异构存储）路径（C3b 最终一致）</b>：handler 内非 JPA 写不参与该事务；
 *       checkpoint 失败时 JPA 侧回滚，异构写可能已落库，须幂等 upsert + 重投收敛。
 *       不得无条件宣称「received_event + 异构读模型 + checkpoint 三写同事务」。</li>
 * </ul>
 * </p>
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
