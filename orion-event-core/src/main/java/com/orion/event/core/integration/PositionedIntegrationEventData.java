package com.orion.event.core.integration;

import com.orion.api.event.IntegrationEvent;
import com.orion.api.event.data.IntegrationEventData;

/**
 * 携带 broker 位点的集成事件数据（接收侧 wrapper）。
 *
 * <p>C3a（ADR-0006 §2.7）：扩展 {@link IntegrationEventData} 增 {@link BrokerPosition}，由 Kafka/Redis
 * 接收侧 adapter 构造。{@link IntegrationEventHandlerInvoker} 的幂等（{@code received_event}）仍基于
 * {@link IntegrationEventData}（不变）；C3a 异步投影绑定层从本接口取 {@code BrokerPosition}
 * 构造 {@code ProjectionCheckpoint}。</p>
 *
 * <p>依赖方向：event-core 定义本接口（非 orion-api，非 projection-core）。broker adapter（kafka/redis）
 * 依赖 event-core 构造；projection-core 依赖 event-core 消费。投影 SPI（{@code Projection.on(E)}）
 * 不感知 broker。</p>
 *
 * @param <T> 集成事件类型
 * @since 2.1-C3a
 */
public interface PositionedIntegrationEventData<T extends IntegrationEvent> extends IntegrationEventData<T> {

    /** Broker 位点（分片 + 位置 + 类型）。 */
    BrokerPosition getBrokerPosition();
}
