package com.orion.it.event;

import com.orion.api.event.Event;
import com.orion.core.event.DomainEvent;
import com.orion.core.event.domain.DomainEventEnvelope;
import com.orion.event.core.domain.EventHandlerInvoker;
import com.orion.example.domain.event.OrderCreatedEvent;
import com.orion.projection.Projection;
import com.orion.projection.ProjectionDispatchPhase;
import com.orion.spring.event.domain.DomainProjectionRegistrar;
import com.orion.spring.event.projection.InTransactionProjectionDispatcher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

/**
 * {@link DomainProjectionRegistrar} <b>gate 1</b>（原子 + 幂等）+ <b>IntegrationEvent 守卫</b>单测（C2#4）。
 *
 * <p>gate 1（ADR-0006 §2.6）：同 (eventType, projectionName) 不允许双 phase（原子 putIfAbsent fail-fast）；
 * 同 key 同 phase 幂等（不重复追加，派发一次）。</p>
 *
 * <p>IntegrationEvent 守卫（站点 #1，ADR-0004 §2.4）：register() 统一入口覆盖两 phase，
 * 编程式注册 IntegrationEvent 子类型 -> fail-fast（同步投影仅注册领域事件）。</p>
 */
@DisplayName("DomainProjectionRegistrar gate 1（原子+幂等）+ IntegrationEvent 守卫")
class DomainProjectionRegistrarGate1Test {

    @Test
    @DisplayName("gate 1: 同 (eventType, projectionName) 先 AFTER_COMMIT 后 IN_TRANSACTION -> fail-fast")
    void sameBindingTwoPhases_failsFast() {
        RegistrarHolder holder = newRegistrar();
        holder.registrar.register(OrderCreatedEvent.class, namedProjection("P"), ProjectionDispatchPhase.AFTER_COMMIT);

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> holder.registrar.register(OrderCreatedEvent.class, namedProjection("P"), ProjectionDispatchPhase.IN_TRANSACTION));
        assertTrue(ex.getMessage().contains("gate 1"), "应 gate 1 fail-fast：" + ex.getMessage());
    }

    @Test
    @DisplayName("gate 1: 同 (eventType, projectionName) 同 phase 重复注册 -> 幂等（不重复追加，派发一次非两次）")
    void sameBindingSamePhase_idempotent_noDuplicate() {
        RegistrarHolder holder = newRegistrar();
        AtomicInteger invokeCount = new AtomicInteger();
        // 同 key+phase 注册两次（IN_TRANSACTION）--第二次应幂等不追加
        holder.registrar.register(OrderCreatedEvent.class, countingProjection("P", invokeCount), ProjectionDispatchPhase.IN_TRANSACTION);
        holder.registrar.register(OrderCreatedEvent.class, countingProjection("P", invokeCount), ProjectionDispatchPhase.IN_TRANSACTION);

        // dispatch -> 投影只派发一次（幂等：第二次注册未追加）
        try (MockedStatic<TransactionSynchronizationManager> mocked = mockStatic(TransactionSynchronizationManager.class)) {
            mocked.when(TransactionSynchronizationManager::isActualTransactionActive).thenReturn(true);
            holder.dispatcher.dispatch(List.of(envelopeOf(new OrderCreatedEvent("o-1", "c-1", BigDecimal.TEN))));
        }
        assertEquals(1, invokeCount.get(), "同 key+phase 重复注册幂等，派发一次（非两次）");
    }

    @Test
    @DisplayName("gate 1: 不同 eventType 同 projectionName -> 允许（key 含 eventType，不冲突）")
    void differentEventTypeSameProjectionName_allowed() {
        RegistrarHolder holder = newRegistrar();
        holder.registrar.register(OrderCreatedEvent.class, namedProjection("P"), ProjectionDispatchPhase.IN_TRANSACTION);
        // 不同 eventType（不同 key），即使 projectionName 同 -> 不冲突
        assertDoesNotThrow(() ->
                holder.registrar.register(DistributedProjectionEvent.class, namedProjection("P"), ProjectionDispatchPhase.AFTER_COMMIT));
    }

    @Test
    @DisplayName("IntegrationEvent 守卫：编程式注册 IntegrationEvent 子类型 -> fail-fast（覆盖两 phase）")
    void integrationEventGuard_programmaticRegistration_throws() {
        RegistrarHolder holder = newRegistrar();
        // PublishedDistributedEvent IS-A IntegrationEvent（com.orion.it.event 同包）
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> holder.registrar.register(PublishedDistributedEvent.class, namedProjection("P"), ProjectionDispatchPhase.IN_TRANSACTION));
        assertTrue(ex.getMessage().contains("IntegrationEvent"), "应 IntegrationEvent 守卫 fail-fast：" + ex.getMessage());
    }

    // --- helpers ---

    private static RegistrarHolder newRegistrar() {
        InTransactionProjectionDispatcher dispatcher = new InTransactionProjectionDispatcher();
        DomainProjectionRegistrar registrar = new DomainProjectionRegistrar(new EventHandlerInvoker(), dispatcher);
        return new RegistrarHolder(registrar, dispatcher);
    }

    private record RegistrarHolder(DomainProjectionRegistrar registrar, InTransactionProjectionDispatcher dispatcher) {
    }

    /** 显式 projectionName 的空投影。 */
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

    /** 计数投影（验证派发次数）。 */
    private static <E extends Event> Projection<E> countingProjection(String name, AtomicInteger count) {
        return new Projection<>() {
            @Override
            public void on(E event) {
                count.incrementAndGet();
            }

            @Override
            public String projectionName() {
                return name;
            }
        };
    }

    private static DomainEventEnvelope envelopeOf(DomainEvent event) {
        return new DomainEventEnvelope(Object.class, null, List.of(event));
    }

    /** 不同 eventType 测试用（@Published DISTRIBUTED，extends DomainEvent，非 IntegrationEvent）。 */
    @com.orion.api.annotation.Published(delivery = com.orion.api.event.Delivery.DISTRIBUTED, topic = "gate1-test")
    static class DistributedProjectionEvent extends DomainEvent {
    }
}
