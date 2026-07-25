package com.orion.spring.event.projection;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.Event;
import com.orion.core.event.DomainEvent;
import com.orion.core.event.domain.DomainEventEnvelope;
import com.orion.projection.Projection;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 同事务投影派发器（C2，ADR-0006 §2.6 {@code IN_TRANSACTION}）。
 *
 * <p><b>独立注册表</b>（非 {@code EventHandlerInvoker}，否则会把普通领域事件处理器和 AFTER_COMMIT 投影
 * 也提前执行，造成重复派发）。在 {@code DefaultDomainEventCollector.beforeCommit} 内 {@code persistAndPublish}
 * 之后调用，跑在命令事务内；投影异常原样抛 -&gt; 命令事务回滚（写模型 + 读模型 + Outbox 一并回滚）。</p>
 *
 * <p><b>两道门禁</b>（gate 1 双 phase 在 {@code LocalProjectionRegistrar} 注册侧）：</p>
 * <ul>
 *   <li><b>gate 2</b>：有 IN_TRANSACTION 投影待派发但当前无活动事务 -&gt; {@link IllegalStateException} fail-fast
 *       （不退化另开事务；同事务强一致要求命令事务内派发，ADR-0006 §2.6）。</li>
 *   <li><b>gate 3</b>：{@code DISTRIBUTED} 事件跳过（不触发本地事务投影，跨进程归 C3a broker 消费）；
 *       {@code LOCAL}/{@code LOCAL_FIRST} 的 local 腿派发一次（{@code LOCAL_FIRST} 的 Redis 腿由 C3a 异步）。</li>
 * </ul>
 *
 * <p>{@code Delivery} 经 {@link Published#delivery()} 解析（无注解默认 {@code LOCAL}，对齐 {@code MetadataResolver}）。</p>
 *
 * <p><b>前向兼容（C4 / ADR-0006 §2.8）</b>：本派发器只消费今日 {@link Delivery} 轴 + 本地 phase；
 * 单总线（ADR-0002 <b>路径 B</b>，Proposed）落地后 delivery 元数据路由继承 §2.3/§7.4.2，
 * {@code ProjectionDispatchPhase} 与 {@link Projection} 实现不动。反向耦合风险：锚点引用仍为 Proposed 的
 * delivery 模型，其评审改动可能波及本解析——届时只改编排层，不改编投影 SPI。</p>
 *
 * @since 2.1-C2
 */
@Slf4j
public class InTransactionProjectionDispatcher {

    private final Map<Class<?>, List<Projection<?>>> registry = new ConcurrentHashMap<>();

    /**
     * 注册 IN_TRANSACTION 投影（由 {@code LocalProjectionRegistrar} 实现在 {@code phase=IN_TRANSACTION} 时调用）。
     *
     * @param eventType  事件类型
     * @param projection 投影
     * @param <E>        事件类型上界
     */
    public <E extends Event> void register(Class<E> eventType, Projection<E> projection) {
        registry.computeIfAbsent(eventType, k -> new CopyOnWriteArrayList<>()).add(projection);
    }

    /**
     * 派发 IN_TRANSACTION 投影（命令事务内、{@code persistAndPublish} 之后调用）。
     *
     * <p>gate 2 + gate 3 见类级 Javadoc。投影异常原样抛 -&gt; 命令事务回滚。</p>
     *
     * @param envelopes 命令事务收集的领域事件包裹
     */
    public void dispatch(List<DomainEventEnvelope> envelopes) {
        if (envelopes == null || envelopes.isEmpty()) {
            return;
        }
        boolean hasActiveTx = TransactionSynchronizationManager.isActualTransactionActive();
        for (DomainEventEnvelope envelope : envelopes) {
            for (DomainEvent event : envelope.events()) {
                List<Projection<?>> projections = registry.get(event.getClass());
                if (projections == null || projections.isEmpty()) {
                    continue;
                }
                // gate 3（先）: DISTRIBUTED 不触发本地事务投影（跨进程归 C3a broker 消费）；
                // LOCAL/LOCAL_FIRST local 腿才进 gate 2--避免 DISTRIBUTED + 无事务误抛 gate 2
                Delivery delivery = resolveDelivery(event.getClass());
                if (delivery == Delivery.DISTRIBUTED) {
                    continue;
                }
                // gate 2（后）: 本地腿有 IN_TRANSACTION 投影但无活动事务 -> fail-fast（不退化另开事务）
                if (!hasActiveTx) {
                    throw new IllegalStateException(
                            "IN_TRANSACTION 投影要求活动事务（ADR-0006 §2.6 同事务强一致），"
                                    + "但当前无活动事务；不退化另开事务（gate 2 fail-fast）。事件类型："
                                    + event.getClass().getName());
                }
                dispatchProjections(event, projections);
            }
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void dispatchProjections(DomainEvent event, List<Projection<?>> projections) {
        for (Projection projection : projections) {
            // 异常原样抛 -> 命令事务回滚（写模型 + 读模型 + Outbox）
            projection.on(event);
        }
    }

    private Delivery resolveDelivery(Class<?> eventClass) {
        Published published = eventClass.getAnnotation(Published.class);
        return (published != null) ? published.delivery() : Delivery.LOCAL;
    }
}
