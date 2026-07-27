package com.orion.core.event.process;

import com.orion.api.event.data.DomainEventData;
import com.orion.api.event.data.EventData;
import com.orion.event.core.EventProcessingStrategy;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.IntStream;

/**
 * 异步事件处理策略：将事件按聚合 ID 分片后并发执行处理链。
 * <p>
 * 不实现 Spring {@code DisposableBean}——生命周期关闭由
 * {@link #close()} 暴露，orion-spring 适配层负责在 Spring 容器关闭时调用。
 */
@Slf4j
public class AsyncEventProcessingStrategy implements EventProcessingStrategy, AutoCloseable {
    private final AggregateShardScheduler shardScheduler;
    private final List<ShardWorker> shardWorkers;
    private final int shardCount;
    private final int queueCapacity;
    private final String threadNamePrefix;
    private final Duration shutdownAwait;
    private final AtomicBoolean started = new AtomicBoolean(false);

    /**
     * 完整构造器——允许无 Spring 依赖的场景直接使用。
     */
    public AsyncEventProcessingStrategy(int shardCount, int queueCapacity,
                                        String threadNamePrefix, Duration shutdownAwait) {
        this.shardCount = Math.max(1, shardCount);
        this.queueCapacity = queueCapacity;
        this.threadNamePrefix = Objects.requireNonNull(threadNamePrefix);
        this.shutdownAwait = shutdownAwait;
        this.shardScheduler = new AggregateShardScheduler(this.shardCount);
        this.shardWorkers = IntStream.range(0, this.shardCount)
                .mapToObj(i -> new ShardWorker(i, this.queueCapacity, this.threadNamePrefix))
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
    public void close() {
        shardWorkers.forEach(worker -> worker.shutdown(shutdownAwait));
        log.info("AsyncEventProcessingStrategy 已停止");
    }

    private void startIfNeeded() {
        if (started.compareAndSet(false, true)) {
            shardWorkers.forEach(ShardWorker::start);
            log.info("AsyncEventProcessingStrategy 启动，分片数量:{}", shardWorkers.size());
        }
    }
}
