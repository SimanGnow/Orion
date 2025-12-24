package com.orion.infrastructure.event.process;

import com.orion.core.event.EventProcessingStrategy;
import com.orion.core.event.data.DomainEventData;
import com.orion.core.event.data.EventData;
import com.orion.infrastructure.event.bus.AsyncEventBusProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.IntStream;

/**
 * 异步事件处理策略：将事件按聚合 ID 分片后并发执行处理链。
 */
@Slf4j
public class AsyncEventProcessingStrategy implements EventProcessingStrategy, DisposableBean {
    private final AggregateShardScheduler shardScheduler;
    private final List<ShardWorker> shardWorkers;
    private final AsyncEventBusProperties properties;
    private final AtomicBoolean started = new AtomicBoolean(false);

    public AsyncEventProcessingStrategy(AsyncEventBusProperties properties) {
        this.properties = Objects.requireNonNull(properties, "properties");
        int shardCount = Math.max(1, properties.getShardCount());
        this.shardScheduler = new AggregateShardScheduler(shardCount);
        this.shardWorkers = IntStream.range(0, shardCount)
                .mapToObj(i -> new ShardWorker(i, properties.getQueueCapacity(), properties.getThreadNamePrefix()))
                .toList();
    }

    @Override
    public void handle(List<? extends EventData<?>> events, Consumer<List<? extends EventData<?>>> processorChain) {
        if (events == null || events.isEmpty()) {
            return;
        }
        startIfNeeded();
        Map<String, List<EventData<?>>> grouped = new LinkedHashMap<>();
        for (EventData<?> event : events) {
            String shardKey = resolveShardKey(event);
            grouped.computeIfAbsent(shardKey, k -> new ArrayList<>()).add(event);
        }

        grouped.forEach((shardKey, eventList) -> {
            int shardIndex = shardScheduler.shardOf(shardKey);
            List<EventData<?>> immutable = List.copyOf(eventList);
            shardWorkers.get(shardIndex).submit(() -> processorChain.accept(immutable));
        });
    }

    private String resolveShardKey(EventData<?> event) {
        if (event instanceof DomainEventData<?> domainEvent) {
            return domainEvent.getArId();
        }
        return event.getEventId();
    }

    @Override
    public void destroy() {
        shardWorkers.forEach(worker -> worker.shutdown(properties.getShutdownAwait()));
        log.info("AsyncEventProcessingStrategy 已停止");
    }

    private void startIfNeeded() {
        if (started.compareAndSet(false, true)) {
            shardWorkers.forEach(ShardWorker::start);
            log.info("AsyncEventProcessingStrategy 启动，分片数量:{}", shardWorkers.size());
        }
    }
}
