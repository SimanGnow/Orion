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
 * <p><b>事务边界（C3a / C3b）</b>：
 * <ul>
 *   <li><b>JPA 读模型路径（C3a 强一致）</b>：若 {@link Projection#on} 写的是同一 JPA 数据源上的读模型，
 *       则 received_event + read model + checkpoint 在 invoker {@code @Transactional} 内同事务闭合；
 *       本 handler 异常传播 → 三写一起回滚。</li>
 *   <li><b>Mongo（或其它异构存储）路径（C3b 最终一致）</b>：{@link Projection#on} 若写 Mongo 等非 JPA 资源，
 *       该写操作<b>不</b>参与 invoker JPA 事务。checkpoint 失败时 received_event/checkpoint 回滚，
 *       Mongo 文档可能已落库；须由投影实现幂等 upsert（如按 arId）+ 重投收敛。不得声称 Mongo 与
 *       received_event「同事务闭合」。</li>
 * </ul>
 * </p>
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

        // 2. 执行投影（写读模型；JPA 路径参与 invoker 事务，Mongo 等异构写不参与——见类 Javadoc）
        projection.on(eventData.getPayload());

        // 3. 构造 + 提交 checkpoint（JPA 路径：invoker @Transactional 与 received_event 同事务；单调推进守卫由实现承载）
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
