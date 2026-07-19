package com.orion.spring.event.projection;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.core.event.DomainEvent;
import com.orion.core.event.domain.DomainEventEnvelope;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

/**
 * {@link InTransactionProjectionDispatcher} 单测（C2，RED->GREEN）。
 *
 * <p>覆盖：LOCAL 事件派发、gate 3（DISTRIBUTED 跳过 / LOCAL_FIRST local 腿派发一次）、
 * gate 2（有 IN_TRANSACTION 投影但无活动事务 fail-fast）、投影异常原样抛（命令事务回滚）。</p>
 */
@DisplayName("InTransactionProjectionDispatcher（同事务派发 + gate 2/3）")
class InTransactionProjectionDispatcherTest {

    @Test
    @DisplayName("LOCAL 事件派发给 IN_TRANSACTION 投影（命令事务内，派发一次）")
    void dispatch_invokesProjectionForLocalEvent() {
        InTransactionProjectionDispatcher dispatcher = new InTransactionProjectionDispatcher();
        AtomicInteger invokeCount = new AtomicInteger();
        dispatcher.register(LocalTestEvent.class, event -> invokeCount.incrementAndGet());

        withActiveTx(true, () -> dispatcher.dispatch(List.of(envelopeOf(new LocalTestEvent()))));

        assertEquals(1, invokeCount.get(), "LOCAL 事件应派发给 IN_TRANSACTION 投影一次");
    }

    @Test
    @DisplayName("gate 3: DISTRIBUTED 事件不触发本地事务投影")
    void dispatch_skipsDistributedEvents() {
        InTransactionProjectionDispatcher dispatcher = new InTransactionProjectionDispatcher();
        AtomicInteger invokeCount = new AtomicInteger();
        dispatcher.register(DistributedTestEvent.class, event -> invokeCount.incrementAndGet());

        withActiveTx(true, () -> dispatcher.dispatch(List.of(envelopeOf(new DistributedTestEvent()))));

        assertEquals(0, invokeCount.get(), "DISTRIBUTED 事件不应触发本地事务投影（gate 3）");
    }

    @Test
    @DisplayName("gate 3: LOCAL_FIRST local 腿派发一次（不整体跳过；Redis 腿由 C3a）")
    void dispatch_localFirstLocalLegDispatchedOnce() {
        InTransactionProjectionDispatcher dispatcher = new InTransactionProjectionDispatcher();
        AtomicInteger invokeCount = new AtomicInteger();
        dispatcher.register(LocalFirstTestEvent.class, event -> invokeCount.incrementAndGet());

        withActiveTx(true, () -> dispatcher.dispatch(List.of(envelopeOf(new LocalFirstTestEvent()))));

        assertEquals(1, invokeCount.get(), "LOCAL_FIRST local 腿应派发一次");
    }

    @Test
    @DisplayName("gate 2: 有 IN_TRANSACTION 投影但无活动事务 -> fail-fast（不退化另开事务）")
    void dispatch_failsFastWhenNoActiveTransaction() {
        InTransactionProjectionDispatcher dispatcher = new InTransactionProjectionDispatcher();
        dispatcher.register(LocalTestEvent.class, event -> {});

        try (MockedStatic<TransactionSynchronizationManager> mocked = mockStatic(TransactionSynchronizationManager.class)) {
            mocked.when(TransactionSynchronizationManager::isActualTransactionActive).thenReturn(false);
            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    () -> dispatcher.dispatch(List.of(envelopeOf(new LocalTestEvent()))));
            assertTrue(ex.getMessage().contains("gate 2"), "应 gate 2 fail-fast：" + ex.getMessage());
        }
    }

    @Test
    @DisplayName("投影异常原样抛出（命令事务回滚：写模型+读模型+Outbox）")
    void dispatch_propagatesProjectionException() {
        InTransactionProjectionDispatcher dispatcher = new InTransactionProjectionDispatcher();
        dispatcher.register(LocalTestEvent.class, event -> {
            throw new RuntimeException("projection boom");
        });

        try (MockedStatic<TransactionSynchronizationManager> mocked = mockStatic(TransactionSynchronizationManager.class)) {
            mocked.when(TransactionSynchronizationManager::isActualTransactionActive).thenReturn(true);
            RuntimeException ex = assertThrows(RuntimeException.class,
                    () -> dispatcher.dispatch(List.of(envelopeOf(new LocalTestEvent()))));
            assertTrue(ex.getMessage().contains("projection boom"), "投影异常应原样抛出");
        }
    }

    @Test
    @DisplayName("gate 3 先于 gate 2：DISTRIBUTED + 无活动事务 -> 跳过（不抛 gate 2）")
    void distributedWithoutTx_skipsWithoutGate2Failure() {
        InTransactionProjectionDispatcher dispatcher = new InTransactionProjectionDispatcher();
        AtomicInteger invokeCount = new AtomicInteger();
        dispatcher.register(DistributedTestEvent.class, event -> invokeCount.incrementAndGet());

        // DISTRIBUTED + 无活动事务：gate 3 先跳过，不进 gate 2 -> 不抛、不派发
        withActiveTx(false, () -> dispatcher.dispatch(List.of(envelopeOf(new DistributedTestEvent()))));

        assertEquals(0, invokeCount.get(), "DISTRIBUTED 跳过本地事务投影（gate 3 先于 gate 2，无事务不抛）");
    }

    @Test
    @DisplayName("无投影注册时 dispatch 为 no-op（不 fail-fast gate 2）")
    void dispatch_noOpWhenNoProjectionsAndNoActiveTx() {
        InTransactionProjectionDispatcher dispatcher = new InTransactionProjectionDispatcher();
        // 无投影注册 + 无活动事务 -> no-op（gate 2 仅当有待派发投影时 fail-fast）
        withActiveTx(false, () -> dispatcher.dispatch(List.of(envelopeOf(new LocalTestEvent()))));
        // 不抛即证
    }

    // --- 合成测试事件（@Published 声明 delivery；extends core.DomainEvent 用 protected 无参构造）---

    @Published(delivery = Delivery.LOCAL)
    static class LocalTestEvent extends DomainEvent {}

    @Published(delivery = Delivery.DISTRIBUTED, topic = "test-distributed")
    static class DistributedTestEvent extends DomainEvent {}

    @Published(delivery = Delivery.LOCAL_FIRST, topic = "test-local-first")
    static class LocalFirstTestEvent extends DomainEvent {}

    private static DomainEventEnvelope envelopeOf(DomainEvent event) {
        return new DomainEventEnvelope(Object.class, null, List.of(event));
    }

    /** 用 mockStatic 模拟活动事务状态，执行动作。 */
    private static void withActiveTx(boolean active, Runnable action) {
        try (MockedStatic<TransactionSynchronizationManager> mocked = mockStatic(TransactionSynchronizationManager.class)) {
            mocked.when(TransactionSynchronizationManager::isActualTransactionActive).thenReturn(active);
            action.run();
        }
    }
}
