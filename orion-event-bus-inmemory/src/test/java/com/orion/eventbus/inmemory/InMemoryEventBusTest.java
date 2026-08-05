package com.orion.eventbus.inmemory;

import com.orion.api.event.EventProcessingMode;
import com.orion.api.filter.Exchange;
import com.orion.api.filter.ExchangeType;
import com.orion.api.filter.Filter;
import com.orion.api.filter.FilterChain;
import com.orion.api.filter.FilterType;
import com.orion.event.core.EventProcessingStrategy;
import com.orion.event.core.domain.DomainEventHandler;
import com.orion.event.core.domain.EventExchange;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.domain.EventHandlerInvoker;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InMemoryEventBusTest {

    private ExecutorService executor;

    @AfterEach
    void tearDown() {
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    @Test
    void syncModeRunsHandlerOnCallerThread() {
        CapturingHandler handler = new CapturingHandler();
        EventHandlerInvoker invoker = new EventHandlerInvoker();
        invoker.registerHandler(handler);

        InMemoryEventBus bus = new InMemoryEventBus(invoker, strategiesWithDirectAutoAnd(directStrategy()));

        Thread caller = Thread.currentThread();
        bus.publish(EventProcessingMode.SYNC, eventData("evt-sync", new SampleEvent("a")));

        assertThat(handler.handledOn.get())
                .as("SYNC must run handler on caller thread")
                .isSameAs(caller);
        assertThat(handler.invokedCount.get()).isEqualTo(1);
    }

    @Test
    void invokersShareOnePayloadHandlerRegistration() {
        EventHandlerRegistry registry = new EventHandlerRegistry();
        EventHandlerInvoker registrationSide = new EventHandlerInvoker(registry);
        EventHandlerInvoker dispatchSide = new EventHandlerInvoker(registry);
        CapturingHandler handler = new CapturingHandler();
        registrationSide.registerHandler(handler);
        InMemoryEventBus bus = new InMemoryEventBus(
                dispatchSide,
                strategiesWithDirectAutoAnd(directStrategy()));

        bus.publish(EventProcessingMode.SYNC, eventData("evt-shared", new SampleEvent("shared")));

        assertThat(handler.invokedCount.get()).isEqualTo(1);
    }

    @Test
    void asyncModeRunsHandlerOnExecutorThreadAndPublishReturnsImmediately() {
        BlockingHandler handler = new BlockingHandler();
        EventHandlerInvoker invoker = new EventHandlerInvoker();
        invoker.registerHandler(handler);

        executor = Executors.newSingleThreadExecutor(runnable -> new Thread(runnable, "p0-8-test-async-1"));

        EnumMap<EventProcessingMode, EventProcessingStrategy> strategies = new EnumMap<>(EventProcessingMode.class);
        strategies.put(EventProcessingMode.SYNC, directStrategy());
        strategies.put(EventProcessingMode.ASYNC, asyncStrategy(executor));
        strategies.put(EventProcessingMode.AUTO, directStrategy());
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
        strategies.put(EventProcessingMode.SYNC, directStrategy());
        strategies.put(EventProcessingMode.ASYNC, directStrategy());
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
        partial.put(EventProcessingMode.SYNC, directStrategy());
        partial.put(EventProcessingMode.AUTO, directStrategy());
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
        bad.put(EventProcessingMode.SYNC, directStrategy());
        bad.put(EventProcessingMode.ASYNC, directStrategy());
        bad.put(EventProcessingMode.AUTO, null);

        assertThatThrownBy(() -> new InMemoryEventBus(invoker, bad))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void eventFiltersRunAroundDispatcher() {
        List<String> trace = new ArrayList<>();
        CapturingHandler handler = new CapturingHandler(trace);
        EventHandlerInvoker invoker = new EventHandlerInvoker();
        invoker.registerHandler(handler);

        InMemoryEventBus bus = new InMemoryEventBus(
                invoker,
                strategiesWithDirectAutoAnd(directStrategy()),
                List.of(new EventTraceFilter(trace), new CommandOnlyFilter())
        );

        bus.publish(EventProcessingMode.SYNC, eventData("evt-filter", new SampleEvent("d")));

        assertThat(trace).containsExactly("filter-before", "handler:d", "filter-after");
        assertThat(handler.invokedCount.get()).isEqualTo(1);
    }

    @Test
    void eventFilterCanShortCircuitDispatcher() {
        CapturingHandler handler = new CapturingHandler();
        EventHandlerInvoker invoker = new EventHandlerInvoker();
        invoker.registerHandler(handler);
        List<String> trace = new ArrayList<>();

        InMemoryEventBus bus = new InMemoryEventBus(
                invoker,
                strategiesWithDirectAutoAnd(directStrategy()),
                List.of(new ShortCircuitEventFilter(trace))
        );

        bus.publish(EventProcessingMode.SYNC, eventData("evt-short", new SampleEvent("e")));

        assertThat(trace).containsExactly("short-circuit");
        assertThat(handler.invokedCount.get()).isZero();
    }

    private EnumMap<EventProcessingMode, EventProcessingStrategy> strategiesWithDirectAutoAnd(EventProcessingStrategy async) {
        EnumMap<EventProcessingMode, EventProcessingStrategy> map = new EnumMap<>(EventProcessingMode.class);
        map.put(EventProcessingMode.SYNC, directStrategy());
        map.put(EventProcessingMode.ASYNC, async);
        map.put(EventProcessingMode.AUTO, directStrategy());
        return map;
    }

    private EventProcessingStrategy directStrategy() {
        return (events, processorChain) -> processorChain.accept(events);
    }

    private EventProcessingStrategy asyncStrategy(ExecutorService executorService) {
        return (events, processorChain) -> executorService.submit(() -> processorChain.accept(events));
    }

    private static com.orion.api.event.data.DomainEventEnvelope<SampleEvent> eventData(String id, SampleEvent payload) {
        return new com.orion.api.event.data.DomainEventEnvelope<>() {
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

    static final class SampleEvent implements com.orion.api.event.DomainEvent {
        private final String value;
        private final Instant raisedAt = Instant.now();

        SampleEvent(String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }

        @Override
        public String getId() {
            return "sample-" + value;
        }

        @Override
        public Instant getRaisedAt() {
            return raisedAt;
        }

        @Override
        public String getArId() {
            return "ar-" + value;
        }

        @Override
        public Long getVersion() {
            return 1L;
        }
    }

    static final class CapturingHandler implements DomainEventHandler<SampleEvent> {
        final AtomicReference<Thread> handledOn = new AtomicReference<>();
        final java.util.concurrent.atomic.AtomicInteger invokedCount = new java.util.concurrent.atomic.AtomicInteger();
        private final List<String> trace;

        CapturingHandler() {
            this(null);
        }

        CapturingHandler(List<String> trace) {
            this.trace = trace;
        }

        @Override
        public void handle(SampleEvent event) {
            handledOn.set(Thread.currentThread());
            invokedCount.incrementAndGet();
            if (trace != null) {
                trace.add("handler:" + event.getValue());
            }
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
        public void handle(java.util.List<? extends com.orion.api.event.data.DomainEventEnvelope<?>> events,
                           java.util.function.Consumer<java.util.List<? extends com.orion.api.event.data.DomainEventEnvelope<?>>> processorChain) {
            invocationCount++;
            processorChain.accept(events);
        }
    }

    @FilterType(ExchangeType.EVENT)
    static final class EventTraceFilter implements Filter<EventExchange> {
        private final List<String> trace;

        EventTraceFilter(List<String> trace) {
            this.trace = trace;
        }

        @Override
        public void filter(EventExchange exchange, FilterChain<EventExchange> next) throws Exception {
            trace.add("filter-before");
            exchange.setAttribute("trace", trace);
            next.next(exchange);
            trace.add("filter-after");
        }

        @Override
        public int order() {
            return 100;
        }
    }

    @FilterType(ExchangeType.EVENT)
    static final class ShortCircuitEventFilter implements Filter<EventExchange> {
        private final List<String> trace;

        ShortCircuitEventFilter(List<String> trace) {
            this.trace = trace;
        }

        @Override
        public void filter(EventExchange exchange, FilterChain<EventExchange> next) {
            trace.add("short-circuit");
            exchange.setResult(null);
        }
    }

    @FilterType(ExchangeType.COMMAND)
    static final class CommandOnlyFilter implements Filter<Exchange<?>> {
        @Override
        public void filter(Exchange<?> exchange, FilterChain<Exchange<?>> next) {
            throw new AssertionError("Command-only filter must not run for event exchanges");
        }
    }
}
