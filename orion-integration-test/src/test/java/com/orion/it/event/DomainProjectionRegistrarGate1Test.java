package com.orion.it.event;

import com.orion.api.event.Event;
import com.orion.event.core.domain.EventHandlerInvoker;
import com.orion.example.domain.event.OrderCreatedEvent;
import com.orion.projection.Projection;
import com.orion.projection.ProjectionDispatchPhase;
import com.orion.spring.event.domain.DomainProjectionRegistrar;
import com.orion.spring.event.projection.InTransactionProjectionDispatcher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@link DomainProjectionRegistrar} <b>gate 1</b> 单测（C2，RED->GREEN）。
 *
 * <p>gate 1（ADR-0006 §2.6）：同 (eventType, projectionName) 不允许同时绑定两个
 * {@link ProjectionDispatchPhase}（IN_TRANSACTION / AFTER_COMMIT），注册期 fail-fast。
 * 防止同一投影被声明既同事务又提交后派发（语义矛盾）。</p>
 *
 * <p>用 {@link #namedProjection(String)} 显式覆写 {@code projectionName()}（避免 lambda
 * {@code getClass().getSimpleName()} 不确定性）。</p>
 */
@DisplayName("DomainProjectionRegistrar gate 1（同 eventType+projectionName 双 phase fail-fast）")
class DomainProjectionRegistrarGate1Test {

    @Test
    @DisplayName("gate 1: 同 (eventType, projectionName) 先 AFTER_COMMIT 后 IN_TRANSACTION -> fail-fast")
    void sameBindingTwoPhases_failsFast() {
        DomainProjectionRegistrar registrar = newRegistrar();
        registrar.register(OrderCreatedEvent.class, namedProjection("P"), ProjectionDispatchPhase.AFTER_COMMIT);

        // 同 (OrderCreatedEvent, "P") 再注册 IN_TRANSACTION -> gate 1 fail-fast
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> registrar.register(OrderCreatedEvent.class, namedProjection("P"), ProjectionDispatchPhase.IN_TRANSACTION));
        if (!ex.getMessage().contains("gate 1")) {
            throw new AssertionError("应 gate 1 fail-fast，实际消息：" + ex.getMessage());
        }
    }

    @Test
    @DisplayName("gate 1: 同 (eventType, projectionName) 同 phase 重复注册 -> 允许（非冲突，多投影）")
    void sameBindingSamePhase_allowed() {
        DomainProjectionRegistrar registrar = newRegistrar();
        registrar.register(OrderCreatedEvent.class, namedProjection("P"), ProjectionDispatchPhase.AFTER_COMMIT);
        // 同 phase 重复注册 -> 允许（多投影订阅同事件）
        assertDoesNotThrow(() ->
                registrar.register(OrderCreatedEvent.class, namedProjection("P"), ProjectionDispatchPhase.AFTER_COMMIT));
    }

    @Test
    @DisplayName("gate 1: 不同 eventType 同 projectionName -> 允许（key 含 eventType，不冲突）")
    void differentEventTypeSameProjectionName_allowed() {
        DomainProjectionRegistrar registrar = newRegistrar();
        registrar.register(OrderCreatedEvent.class, namedProjection("P"), ProjectionDispatchPhase.IN_TRANSACTION);
        // 不同 eventType（不同 key），即使 projectionName 同 -> 不冲突
        assertDoesNotThrow(() ->
                registrar.register(DistributedProjectionEvent.class, namedProjection("P"), ProjectionDispatchPhase.AFTER_COMMIT));
    }

    private static DomainProjectionRegistrar newRegistrar() {
        return new DomainProjectionRegistrar(new EventHandlerInvoker(), new InTransactionProjectionDispatcher());
    }

    /** 显式 projectionName 的空投影（避免 lambda getClass().getSimpleName() 不确定性）。 */
    private static <E extends Event> Projection<E> namedProjection(String name) {
        return new Projection<>() {
            @Override
            public void on(E event) {
                // no-op
            }

            @Override
            public String projectionName() {
                return name;
            }
        };
    }

    /** 第二个测试用事件类型（区别于 OrderCreatedEvent，测不同 eventType 不冲突）。 */
    @com.orion.api.annotation.Published(delivery = com.orion.api.event.Delivery.DISTRIBUTED, topic = "gate1-test")
    static class DistributedProjectionEvent extends com.orion.core.event.DomainEvent {}
}
