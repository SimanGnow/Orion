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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * {@link DomainProjectionRegistrar} <b>gate 1</b>（原子 + 幂等 + 并发）+ <b>IntegrationEvent 守卫</b>单测。
 *
 * <p>并发测试用 {@link #runConcurrent(int, Runnable...)} 基于 ExecutorService/Future 的 runner：
 * Future.get(timeout) 传播工作线程异常（防假绿）；barrier 带超时 await；超时 cancel + shutdownNow。</p>
 *
 * <p><b>同 phase 测试</b>（确定性幂等证据）：2 线程同 key 同 phase -> 恰好一次下游注册（幂等）。
 * 旧无幂等实现 -> 两次（deterministic RED）。</p>
 *
 * <p><b>异 phase 100 轮测试</b>（原子性 stress/mutation 证据）：每轮 2 线程同 key 异 phase ->
 * 恰好一个成功、一个 gate1 fail-fast。旧非原子实现 -> 某轮双成功（probabilistic RED，mutation 已验证）。</p>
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
    @DisplayName("gate 1: 同 (eventType, projectionName) 同 phase 重复注册 -> 幂等（派发一次非两次）")
    void sameBindingSamePhase_idempotent_noDuplicate() {
        RegistrarHolder holder = newRegistrar();
        AtomicInteger invokeCount = new AtomicInteger();
        holder.registrar.register(OrderCreatedEvent.class, countingProjection("P", invokeCount), ProjectionDispatchPhase.IN_TRANSACTION);
        holder.registrar.register(OrderCreatedEvent.class, countingProjection("P", invokeCount), ProjectionDispatchPhase.IN_TRANSACTION);
        try (var mocked = org.mockito.Mockito.mockStatic(org.springframework.transaction.support.TransactionSynchronizationManager.class)) {
            mocked.when(org.springframework.transaction.support.TransactionSynchronizationManager::isActualTransactionActive).thenReturn(true);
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

    // ── 并发测试（ExecutorService/Future runner，异常传播 + 超时 + cancel）──

    @Test
    @DisplayName("gate 1 并发同 phase（确定性幂等证据）：2 线程同 key 同 phase -> 恰好一次下游注册")
    void concurrentSamePhase_deterministicIdempotent() throws Exception {
        // 确定性幂等证据（非原子性证据）：旧无幂等实现 -> invokeCount=2（deterministic RED）；
        // 新 putIfAbsent + 幂等 -> invokeCount=1。不依赖 race 时序。
        RegistrarHolder holder = newRegistrar();
        AtomicInteger invokeCount = new AtomicInteger();
        Projection<OrderCreatedEvent> sharedProjection = countingProjection("P", invokeCount);

        // 两线程同 key 同 phase，均应成功（无 gate1 异常）；异常经 Future.get 传播 -> 防假绿
        runConcurrent(2000,
                () -> holder.registrar.register(OrderCreatedEvent.class, sharedProjection, ProjectionDispatchPhase.AFTER_COMMIT),
                () -> holder.registrar.register(OrderCreatedEvent.class, sharedProjection, ProjectionDispatchPhase.AFTER_COMMIT));

        // 派发经 invoker -> 计数投影触发次数（幂等 = 1，无幂等 = 2）
        holder.invoker.handle(domainEventDataOf(new OrderCreatedEvent("o-1", "c-1", BigDecimal.TEN)));
        assertEquals(1, invokeCount.get(), "同 key 同 phase 并发：恰好一次下游注册（幂等），旧无幂等实现会两次");
    }

    @Test
    @DisplayName("gate 1 并发异 phase 100 轮（原子性 stress/mutation 证据）：每轮恰好一个成功、一个 gate1 fail-fast")
    void concurrentDifferentPhase_multiRound_atomicityStress() throws Exception {
        // 原子性 stress/mutation 证据（非幂等证据）：旧非原子 get/put -> 某轮双成功（probabilistic RED，
        // 轮次漂移非固定）；新 putIfAbsent -> 每轮恰好一个成功、一个 fail-fast。
        RegistrarHolder holder = newRegistrar();
        int rounds = 100;
        for (int i = 0; i < rounds; i++) {
            AtomicInteger successCount = new AtomicInteger();
            AtomicInteger failFastCount = new AtomicInteger();
            String name = "P" + i;

            // 两任务均 catch gate1（预期 fail-fast 的是 loser）；非 gate1 异常经 Future.get 传播 -> 直接失败
            runConcurrent(2000,
                    () -> {  // task1: AFTER_COMMIT（可能成功或 gate1 fail-fast）
                        try {
                            holder.registrar.register(OrderCreatedEvent.class, namedProjection(name), ProjectionDispatchPhase.AFTER_COMMIT);
                            successCount.incrementAndGet();
                        } catch (IllegalStateException e) {
                            if (e.getMessage().contains("gate 1")) failFastCount.incrementAndGet();
                            else throw e;
                        }
                    },
                    () -> {  // task2: IN_TRANSACTION（可能成功或 gate1 fail-fast）
                        try {
                            holder.registrar.register(OrderCreatedEvent.class, namedProjection(name), ProjectionDispatchPhase.IN_TRANSACTION);
                            successCount.incrementAndGet();
                        } catch (IllegalStateException e) {
                            if (e.getMessage().contains("gate 1")) failFastCount.incrementAndGet();
                            else throw e;
                        }
                    });

            assertEquals(1, successCount.get(), "round " + i + ": 恰好一个成功（旧非原子实现会双成功）");
            assertEquals(1, failFastCount.get(), "round " + i + ": 恰好一个 gate1 fail-fast");
        }
    }

    // ── ExecutorService/Future 并发 runner（异常传播 + 超时 + cancel）──

    /**
     * 并发执行多个任务（barrier 同步起跑），Future.get(timeout) 传播工作线程异常（防假绿）；
     * 超时/执行异常 -> cancel ALL futures；finally shutdownNow() + awaitTermination（无残留线程）。
     */
    private static void runConcurrent(int timeoutMs, Runnable... tasks) throws Exception {
        int n = tasks.length;
        ExecutorService executor = Executors.newFixedThreadPool(n);
        CyclicBarrier barrier = new CyclicBarrier(n);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (Runnable task : tasks) {
                futures.add(executor.submit(() -> {
                    try {
                        barrier.await(timeoutMs, TimeUnit.MILLISECONDS);
                    } catch (InterruptedException | BrokenBarrierException | TimeoutException e) {
                        Thread.currentThread().interrupt();
                        throw new RuntimeException("barrier await failed", e);
                    }
                    task.run();
                }));
            }
            for (Future<?> f : futures) {
                try {
                    f.get(timeoutMs, TimeUnit.MILLISECONDS);  // 传播工作线程异常
                } catch (TimeoutException e) {
                    futures.forEach(fut -> fut.cancel(true));  // cancel ALL
                    fail("task timed out after " + timeoutMs + "ms");
                } catch (ExecutionException e) {
                    futures.forEach(fut -> fut.cancel(true));  // cancel ALL
                    throw e;  // 传播工作线程异常
                }
            }
        } finally {
            executor.shutdownNow();
            if (!executor.awaitTermination(1000, TimeUnit.MILLISECONDS)) {
                fail("executor did not terminate after shutdownNow + 1s (residual threads)");
            }
        }
    }

    // ── helpers ---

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

    private static <E extends Event> Projection<E> namedProjection(String name) {
        return new Projection<>() {
            @Override public void on(E event) { }
            @Override public String projectionName() { return name; }
        };
    }

    private static <E extends Event> Projection<E> countingProjection(String name, AtomicInteger count) {
        return new Projection<>() {
            @Override public void on(E event) { count.incrementAndGet(); }
            @Override public String projectionName() { return name; }
        };
    }

    private static DomainEventEnvelope envelopeOf(DomainEvent event) {
        return new DomainEventEnvelope(Object.class, null, List.of(event));
    }

    private static <T extends DomainEvent> DomainEventData<T> domainEventDataOf(T payload) {
        return new DomainEventData<>() {
            @Override public String getEventId() { return "evt-1"; }
            @Override public T getPayload() { return payload; }
            @Override public Instant getTimestamp() { return Instant.now(); }
            @Override public String getArId() { return "ar-1"; }
        };
    }

    /** 不同 eventType 测试用（extends DomainEvent，非 IntegrationEvent；不加 @Published）。 */
    static class DistributedProjectionEvent extends DomainEvent {
    }
}
