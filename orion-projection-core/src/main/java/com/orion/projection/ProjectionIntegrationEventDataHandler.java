package com.orion.projection;

import com.orion.api.event.IntegrationEvent;
import com.orion.api.event.data.IntegrationEventData;
import com.orion.event.core.integration.BrokerPosition;
import com.orion.event.core.integration.IntegrationEventDataHandler;
import com.orion.event.core.integration.PositionedIntegrationEventData;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * C3a 异步投影绑定层：从 {@link PositionedIntegrationEventData} 取 {@link BrokerPosition}，
 * 构造 {@link ProjectionCheckpoint}，调 {@link ProjectionCheckpointStore#checkpoint}。
 *
 * <p>注册为 {@link IntegrationEventDataHandler} 经 {@code IntegrationEventHandlerInvoker} 在同一幂等事务内调用
 *（received_event save 之后）。投影 SPI（{@link Projection#on}）不感知 broker；本绑定层从 envelope 取位点。</p>
 *
 * <p><b>同事务硬约束</b>（C3a design baseline）：received_event + read model + checkpoint 必须同事务闭合。
 * 本 handler 异常传播 -> invoker @Transactional 回滚 -> received_event + read model + checkpoint 一起回滚。</p>
 *
 * <p><b>缺位点 fail-fast（先验证再投影）</b>：先检查 eventData 是否为 {@link PositionedIntegrationEventData}
 * 且 BrokerPosition 字段非空，再执行 {@code projection.on()}。确保非 positioned envelope 不会触发投影副作用。</p>
 *
 * @param <E> 集成事件类型
 * @since 2.1-C3a
 */
@Slf4j
@RequiredArgsConstructor
public class ProjectionIntegrationEventDataHandler<E extends IntegrationEvent>
        implements IntegrationEventDataHandler<E> {

    private final Projection<E> projection;
    private final ProjectionCheckpointStore checkpointStore;

    @Override
    @SuppressWarnings("unchecked")
    public void handle(IntegrationEventData<E> eventData) {
        // 1. 缺位点 fail-fast（先验证，再执行投影 -- 真正 fail-fast，防投影副作用泄漏）
        if (!(eventData instanceof PositionedIntegrationEventData<E> positioned)) {
            throw new IllegalStateException(
                    "异步投影要求 PositionedIntegrationEventData（含 BrokerPosition），但收到 "
                            + eventData.getClass().getName() + " -- 缺位点 fail-fast（projectionName="
                            + projection.projectionName() + "）");
        }
        BrokerPosition brokerPosition = positioned.getBrokerPosition();
        if (brokerPosition == null || brokerPosition.getShard() == null || brokerPosition.getPosition() == null) {
            throw new IllegalStateException(
                    "BrokerPosition 字段为空（shard/position null）-- 缺位点 fail-fast（projectionName="
                            + projection.projectionName() + "）");
        }

        // 2. 执行投影（写读模型，经投影自持 store；同事务）
        projection.on(eventData.getPayload());

        // 3. 构造 + 提交 checkpoint（同事务，由 invoker @Transactional 保证；单调推进守卫由实现承载）
        ProjectionCheckpoint checkpoint = SimpleProjectionCheckpoint.of(
                projection.projectionName(),
                brokerPosition.getShard(),
                brokerPosition.getPosition()
        );
        checkpointStore.checkpoint(checkpoint);
        log.debug("checkpoint 提交: projection={} shard={} position={}",
                checkpoint.getProjectionName(), checkpoint.getShard(), checkpoint.getLastProcessedPosition());
    }

    /** 简单 ProjectionCheckpoint 值对象。 */
    private record SimpleProjectionCheckpoint(
            String projectionName,
            String shard,
            String lastProcessedPosition
    ) implements ProjectionCheckpoint {
        static ProjectionCheckpoint of(String name, String shard, String position) {
            return new SimpleProjectionCheckpoint(name, shard, position);
        }

        @Override
        public String getProjectionName() { return projectionName; }

        @Override
        public String getShard() { return shard; }

        @Override
        public String getLastProcessedPosition() { return lastProcessedPosition; }
    }
}
