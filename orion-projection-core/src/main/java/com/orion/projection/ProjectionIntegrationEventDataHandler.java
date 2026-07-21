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
 * 构造 {@link ProjectionCheckpoint}，调 {@link CheckpointedProjectionStore#storeAndCheckpoint}。
 *
 * <p>注册为 {@link IntegrationEventDataHandler} 经 {@code IntegrationEventHandlerInvoker} 在同一幂等事务内调用
 *（received_event save 之后）。投影 SPI（{@link Projection#on}）不感知 broker；本绑定层从 envelope 取位点。</p>
 *
 * <p><b>同事务硬约束</b>（C3a design baseline）：received_event + read model + checkpoint 必须同事务闭合。
 * 本 handler 异常传播 -> invoker @Transactional 回滚 -> received_event + read model + checkpoint 一起回滚。</p>
 *
 * <p><b>shard scheme 前缀硬约束</b>（裁决 A）：从 {@link BrokerPosition#getShard()} 取 shard（已含 scheme 前缀
 * {@code kafka:<topic>:<partition>} / {@code redis:<streamKey>}）；从 {@link BrokerPosition#getPosition()} 取 position。
 * 若 eventData 非 {@link PositionedIntegrationEventData}（无 broker 位点），checkpoint 不提交（仅写读模型）。</p>
 *
 * @param <E> 集成事件类型
 * @param <T> 读模型变更载体
 * @since 2.1-C3a
 */
@Slf4j
@RequiredArgsConstructor
public class ProjectionIntegrationEventDataHandler<E extends IntegrationEvent, T>
        implements IntegrationEventDataHandler<E> {

    private final Projection<E> projection;
    private final CheckpointedProjectionStore<T> checkpointedStore;

    @Override
    @SuppressWarnings("unchecked")
    public void handle(IntegrationEventData<E> eventData) {
        // 1. 执行投影（写读模型）
        // projection.on(event) -- SPI 不感知 broker
        projection.on(eventData.getPayload());

        // 2. 构造 + 提交 checkpoint（若 envelope 携带 broker 位点）
        if (eventData instanceof PositionedIntegrationEventData<E> positioned) {
            BrokerPosition brokerPosition = positioned.getBrokerPosition();
            ProjectionCheckpoint checkpoint = SimpleProjectionCheckpoint.of(
                    projection.projectionName(),
                    brokerPosition.getShard(),
                    brokerPosition.getPosition()
            );
            // storeAndCheckpoint 写读模型变更 + checkpoint（同事务，由 invoker @Transactional 保证）
            // 但 read model 已在 step 1 经 projection.on 写入（projection 自持 store）；
            // 此处 checkpoint 提交若失败 -> 异常传播 -> 事务回滚 -> received_event + read model 回滚
            checkpointedStore.storeAndCheckpoint(null, checkpoint);
            log.debug("checkpoint 提交: projection={} shard={} position={}",
                    checkpoint.getProjectionName(), checkpoint.getShard(), checkpoint.getLastProcessedPosition());
        } else {
            log.debug("eventData 非 PositionedIntegrationEventData，跳过 checkpoint（projectionName={}）",
                    projection.projectionName());
        }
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
