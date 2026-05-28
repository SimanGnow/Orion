package com.orion.infrastructure.event.bus;

import com.orion.core.event.DomainEvent;
import com.orion.core.event.DomainEventHandler;
import com.orion.core.event.EventProcessingMode;
import com.orion.core.event.EventProcessingStrategy;
import com.orion.core.event.data.DomainEventData;
import com.orion.infrastructure.event.domain.EventHandlerInvoker;
import com.orion.infrastructure.event.process.AsyncEventProcessingStrategy;
import com.orion.infrastructure.event.process.DirectEventProcessingStrategy;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InMemoryEventBusTest {

    private AsyncEventProcessingStrategy asyncStrategy;

    @AfterEach
    void tearDown() {
        if (asyncStrategy != null) {
            asyncStrategy.destroy();
            asyncStrategy = null;
        }
    }

    @Test
    void syncModeRunsHandlerOnCallerThread() {
        CapturingHandler handler = new CapturingHandler();
        EventHandlerInvoker invoker = new EventHandlerInvoker();
        invoker.registerHandler(handler);

        InMemoryEventBus bus = new InMemoryEventBus(invoker, strategiesWithDirectAutoAnd(directStrategyForAsync()));

        Thread caller = Thread.currentThread();
        bus.publish(EventProcessingMode.SYNC, eventData("evt-sync", new SampleEvent("a")));

        assertThat(handler.handledOn.get())
                .as("SYNC must run handler on caller thread")
                .isSameAs(caller);
        assertThat(handler.invokedCount.get()).isEqualTo(1);
    }

    @Test
    void asyncModeRunsHandlerOnExecutorThreadAndPublishReturnsImmediately() {
        BlockingHandler handler = new BlockingHandler();
        EventHandlerInvoker invoker = new EventHandlerInvoker();
        invoker.registerHandler(handler);

        AsyncEventBusProperties props = new AsyncEventBusProperties();
        props.setShardCount(2);
        props.setThreadNamePrefix("p0-8-test-async-");
        asyncStrategy = new AsyncEventProcessingStrategy(props);

        EnumMap<EventProcessingMode, EventProcessingStrategy> strategies = new EnumMap<>(EventProcessingMode.class);
        strategies.put(EventProcessingMode.SYNC, DirectEventProcessingStrategy.INSTANCE);
        strategies.put(EventProcessingMode.ASYNC, asyncStrategy);
        strategies.put(EventProcessingMode.AUTO, DirectEventProcessingStrategy.INSTANCE);
        InMemoryEventBus bus = new InMemoryEventBus(invoker, strategies);

        Thread caller = Thread.currentThread();
        long publishStart = System.nanoTime();
        bus.publish(EventProcessingMode.ASYNC, eventData("evt-async", new SampleEvent("b")));
        long publishElapsedMs = (System.nanoTime() - publishStart) / 1_000_000L;
        // publish 立即返回，handler 仍在阻塞——publish 用时应远小于 handler 阻塞时长
        assertThat(publishElapsedMs)
                .as("ASYNC publish should return immediately, not block on handler")
                .isLessThan(200);

        handler.release();
        Awaitility.await().atMost(Duration.ofSeconds(2)).until(() -> handler.handledOn.get() != null);
        assertThat(handler.handledOn.get())
                .as("ASYNC must run handler on executor thread, not caller")
                .isNotSameAs(caller);
        assertThat(handler.handledOn.get().getName()).startsWith("p0-8-test-async-");
    }

    @Test
    void autoModeDispatchesViaAutoStrategyEntry() {
        CapturingHandler handler = new CapturingHandler();
        EventHandlerInvoker invoker = new EventHandlerInvoker();
        invoker.registerHandler(handler);

        SpyStrategy autoSpy = new SpyStrategy();
        EnumMap<EventProcessingMode, EventProcessingStrategy> strategies = new EnumMap<>(EventProcessingMode.class);
        strategies.put(EventProcessingMode.SYNC, DirectEventProcessingStrategy.INSTANCE);
        strategies.put(EventProcessingMode.ASYNC, DirectEventProcessingStrategy.INSTANCE);
        strategies.put(EventProcessingMode.AUTO, autoSpy);
        InMemoryEventBus bus = new InMemoryEventBus(invoker, strategies);

        bus.publish(EventProcessingMode.AUTO, eventData("evt-auto", new SampleEvent("c")));

        assertThat(autoSpy.invocationCount).as("AUTO must dispatch through AUTO strategy entry").isEqualTo(1);
        assertThat(handler.invokedCount.get()).as("handler must still execute through processorChain").isEqualTo(1);
    }

    @Test
    void constructorRejectsMissingStrategyKey() {
        EventHandlerInvoker invoker = new EventHandlerInvoker();
        EnumMap<EventProcessingMode, EventProcessingStrategy> partial = new EnumMap<>(EventProcessingMode.class);
        partial.put(EventProcessingMode.SYNC, DirectEventProcessingStrategy.INSTANCE);
        partial.put(EventProcessingMode.AUTO, DirectEventProcessingStrategy.INSTANCE);
        // ASYNC 缺失

        assertThatThrownBy(() -> new InMemoryEventBus(invoker, partial))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ASYNC");
    }

    @Test
    void constructorRejectsNullStrategiesMap() {
        EventHandlerInvoker invoker = new EventHandlerInvoker();

        assertThatThrownBy(() -> new InMemoryEventBus(invoker, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void constructorRejectsNullValueInStrategiesMap() {
        EventHandlerInvoker invoker = new EventHandlerInvoker();
        EnumMap<EventProcessingMode, EventProcessingStrategy> bad = new EnumMap<>(EventProcessingMode.class);
        bad.put(EventProcessingMode.SYNC, DirectEventProcessingStrategy.INSTANCE);
        bad.put(EventProcessingMode.ASYNC, DirectEventProcessingStrategy.INSTANCE);
        bad.put(EventProcessingMode.AUTO, null);

        assertThatThrownBy(() -> new InMemoryEventBus(invoker, bad))
                .isInstanceOf(IllegalStateException.class);
    }

    private EnumMap<EventProcessingMode, EventProcessingStrategy> strategiesWithDirectAutoAnd(EventProcessingStrategy async) {
        EnumMap<EventProcessingMode, EventProcessingStrategy> map = new EnumMap<>(EventProcessingMode.class);
        map.put(EventProcessingMode.SYNC, DirectEventProcessingStrategy.INSTANCE);
        map.put(EventProcessingMode.ASYNC, async);
        map.put(EventProcessingMode.AUTO, DirectEventProcessingStrategy.INSTANCE);
        return map;
    }

    private EventProcessingStrategy directStrategyForAsync() {
        return DirectEventProcessingStrategy.INSTANCE;
    }

    private static DomainEventData<SampleEvent> eventData(String id, SampleEvent payload) {
        return new DomainEventData<>() {
            @Override
            public String getArId() {
                return id;
            }

            @Override
            public String getEventId() {
                return id;
            }

            @Override
            public SampleEvent getPayload() {
                return payload;
            }

            @Override
            public Instant getTimestamp() {
                return Instant.now();
            }
        };
    }

    static final class SampleEvent extends DomainEvent {
        private final String value;

        SampleEvent(String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    static final class CapturingHandler implements DomainEventHandler<SampleEvent> {
        final AtomicReference<Thread> handledOn = new AtomicReference<>();
        final java.util.concurrent.atomic.AtomicInteger invokedCount = new java.util.concurrent.atomic.AtomicInteger();

        @Override
        public void handle(SampleEvent event) {
            handledOn.set(Thread.currentThread());
            invokedCount.incrementAndGet();
        }
    }

    static final class BlockingHandler implements DomainEventHandler<SampleEvent> {
        final AtomicReference<Thread> handledOn = new AtomicReference<>();
        private final java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);

        void release() {
            release.countDown();
        }

        @Override
        public void handle(SampleEvent event) {
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            handledOn.set(Thread.currentThread());
        }
    }

    static final class SpyStrategy implements EventProcessingStrategy {
        int invocationCount = 0;

        @Override
        public void handle(java.util.List<? extends com.orion.core.event.data.EventData<?>> events,
                           java.util.function.Consumer<java.util.List<? extends com.orion.core.event.data.EventData<?>>> processorChain) {
            invocationCount++;
            processorChain.accept(events);
        }
    }
}
