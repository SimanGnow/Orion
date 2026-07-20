package com.orion.it.event;

import com.orion.api.event.Event;
import com.orion.api.event.data.DomainEventData;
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
import java.time.Instant;
import java.util.List;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

/**
 * {@link DomainProjectionRegistrar} <b>gate 1</b>（原子 + 幂等 + 并发）+ <b>IntegrationEvent 守卫</b>单测（C2#4/#5）。
 *
 * <p>gate 1（ADR-0006 §2.6）：同 (eventType, projectionName) 不允许双 phase（原子 putIfAbsent fail-fast）；
 * 同 key 同 phase 幂等（不重复追加）；并发相反 phase 恰好一个成功、一个 fail-fast、一次下游注册。</p>
 *
 * <p>IntegrationEvent 守卫（站点 #1，ADR-0004 §2.4）：register() 统一入口覆盖两 phase，
 * 编程式注册 IntegrationEvent 子类型 -> fail-fast。</p>
 */
@DisplayName("DomainProjectionRegistrar gate 1（原子+幂等+并发）+ IntegrationEvent 守卫")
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
        holder.registrar.register(OrderCreatedEvent.class, countingProjection("P", invokeCount), ProjectionDispatchPhase.IN_TRANSACTION);
        holder.registrar.register(OrderCreatedEvent.class, countingProjection("P", invokeCount), ProjectionDispatchPhase.IN_TRANSACTION);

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
        assertDoesNotThrow(() ->
                holder.registrar.register(DistributedProjectionEvent.class, namedProjection("P"), ProjectionDispatchPhase.AFTER_COMMIT));
    }

    @Test
    @DisplayName("IntegrationEvent 守卫：编程式注册 IntegrationEvent 子类型 -> fail-fast（覆盖两 phase）")
    void integrationEventGuard_programmaticRegistration_throws() {
        RegistrarHolder holder = newRegistrar();
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> holder.registrar.register(PublishedDistributedEvent.class, namedProjection("P"), ProjectionDispatchPhase.IN_TRANSACTION));
        assertTrue(ex.getMessage().contains("IntegrationEvent"), "应 IntegrationEvent 守卫 fail-fast：" + ex.getMessage());
    }

    @Test
    @DisplayName("gate 1 并发多轮（mutation killer）：100 轮同 key 异 phase -> 每轮恰好一个成功、一个 fail-fast")
    void concurrentMultiRound_mutationKillsNonAtomic() throws Exception {
        // 多轮竞争 + 超时：旧 HashMap.get/put 非原子实现必有一轮双成功（race）或挂起（HashMap 并发损坏），
        // 本测试（putIfAbsent 原子）每轮恰好一个成功、一个 fail-fast。mutation 证据：回注 HashMap.get/put
        // -> 至少一轮 successCount=2 或超时 -> 失败。
        RegistrarHolder holder = newRegistrar();
        int rounds = 100;
        for (int i = 0; i < rounds; i++) {
            AtomicInteger successCount = new AtomicInteger();
            AtomicInteger failFastCount = new AtomicInteger();
            String name = "P" + i;  // fresh key per round
            CyclicBarrier barrier = new CyclicBarrier(2);
            Thread t1 = new Thread(() -> tryRegister(barrier, holder.registrar, OrderCreatedEvent.class,
                    namedProjection(name), ProjectionDispatchPhase.AFTER_COMMIT, successCount, failFastCount));
            Thread t2 = new Thread(() -> tryRegister(barrier, holder.registrar, OrderCreatedEvent.class,
                    namedProjection(name), ProjectionDispatchPhase.IN_TRANSACTION, successCount, failFastCount));
            t1.start();
            t2.start();
            t1.join(2000);
            t2.join(2000);
            if (t1.isAlive() || t2.isAlive()) {
                org.junit.jupiter.api.Assertions.fail("round " + i + ": 线程超时（可能 HashMap 并发损坏挂起）");
            }
            assertEquals(1, successCount.get(), "round " + i + ": 恰好一个成功（旧非原子实现会双成功）");
            assertEquals(1, failFastCount.get(), "round " + i + ": 恰好一个 fail-fast");
        }
    }

    @Test
    @DisplayName("gate 1 并发同 phase（deterministic mutation killer）：2 线程同 key 同 phase -> 恰好一次下游注册（幂等）")
    void concurrentSamePhase_deterministicMutationKiller() throws Exception {
        // DETERMINISTIC：旧 get/put + 无幂等 -> 两线程都 append（invoker 2 handler -> 派发 2 次）；
        // 新 putIfAbsent + 幂等 -> 恰好一个 append（invoker 1 handler -> 派发 1 次）。不依赖 race 时序。
        RegistrarHolder holder = newRegistrar();
        AtomicInteger invokeCount = new AtomicInteger();
        Projection<OrderCreatedEvent> sharedProjection = countingProjection("P", invokeCount);
        CyclicBarrier barrier = new CyclicBarrier(2);
        Thread t1 = new Thread(() -> {
            tryBarrier(barrier);
            holder.registrar.register(OrderCreatedEvent.class, sharedProjection, ProjectionDispatchPhase.AFTER_COMMIT);
        });
        Thread t2 = new Thread(() -> {
            tryBarrier(barrier);
            holder.registrar.register(OrderCreatedEvent.class, sharedProjection, ProjectionDispatchPhase.AFTER_COMMIT);
        });
        t1.start();
        t2.start();
        t1.join(2000);
        t2.join(2000);
        if (t1.isAlive() || t2.isAlive()) {
            org.junit.jupiter.api.Assertions.fail("线程超时");
        }
        // 派发经 invoker（AFTER_COMMIT -> EventHandlerInvoker）-> 计数投影触发次数
        holder.invoker.handle(domainEventDataOf(new OrderCreatedEvent("o-1", "c-1", BigDecimal.TEN)));
        assertEquals(1, invokeCount.get(), "同 key 同 phase 并发：恰好一次下游注册（幂等），旧无幂等实现会两次");
    }

    // --- helpers ---

    private static void tryBarrier(CyclicBarrier barrier) {
        try {
            barrier.await();
        } catch (InterruptedException | BrokenBarrierException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static <E extends Event> void tryRegister(CyclicBarrier barrier,
                                                     DomainProjectionRegistrar registrar,
                                                     Class<E> eventType,
                                                     Projection<E> projection,
                                                     ProjectionDispatchPhase phase,
                                                     AtomicInteger successCount,
                                                     AtomicInteger failFastCount) {
        try {
            barrier.await();
        } catch (InterruptedException | BrokenBarrierException e) {
            return;
        }
        try {
            registrar.register(eventType, projection, phase);
            successCount.incrementAndGet();
        } catch (IllegalStateException e) {
            if (e.getMessage().contains("gate 1")) {
                failFastCount.incrementAndGet();
            } else {
                throw e;
            }
        }
    }

    private static RegistrarHolder newRegistrar() {
        EventHandlerInvoker invoker = new EventHandlerInvoker();
        InTransactionProjectionDispatcher dispatcher = new InTransactionProjectionDispatcher();
        DomainProjectionRegistrar registrar = new DomainProjectionRegistrar(invoker, dispatcher);
        return new RegistrarHolder(registrar, dispatcher, invoker);
    }

    private record RegistrarHolder(DomainProjectionRegistrar registrar,
                                   InTransactionProjectionDispatcher dispatcher,
                                   EventHandlerInvoker invoker) {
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

    private static <T extends DomainEvent> DomainEventData<T> domainEventDataOf(T payload) {
        return new DomainEventData<>() {
            @Override
            public String getEventId() {
                return "evt-1";
            }

            @Override
            public T getPayload() {
                return payload;
            }

            @Override
            public Instant getTimestamp() {
                return Instant.now();
            }

            @Override
            public String getArId() {
                return "ar-1";
            }
        };
    }

    /** 不同 eventType 测试用（extends DomainEvent，非 IntegrationEvent；不加 @Published 以免污染 com.orion.it.event 包扫描）。 */
    static class DistributedProjectionEvent extends DomainEvent {
    }
}
