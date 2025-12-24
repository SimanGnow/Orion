package com.orion.infrastructure.event.process;

import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 单分片任务执行器，顺序执行提交的任务。
 */
@Slf4j
final class ShardWorker {
    private final BlockingQueue<Runnable> queue;
    private final ExecutorService executor;
    private final int shardIndex;

    ShardWorker(int shardIndex, int queueCapacity, String threadNamePrefix) {
        this.shardIndex = shardIndex;
        this.queue = queueCapacity > 0 ? new LinkedBlockingQueue<>(queueCapacity) : new LinkedBlockingQueue<>();
        this.executor = Executors.newSingleThreadExecutor(new NamedThreadFactory(threadNamePrefix + shardIndex + "-"));
    }

    void start() {
        executor.submit(() -> {
            try {
                while (!Thread.currentThread().isInterrupted()) {
                    Runnable task = queue.take();
                    try {
                        task.run();
                    } catch (Throwable ex) {
                        log.error("分片 {} 执行任务异常", shardIndex, ex);
                    }
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });
    }

    public void submit(Runnable task) {
        Objects.requireNonNull(task, "task must not be null");
        boolean accepted = queue.offer(task);
        if (!accepted) {
            try {
                queue.put(task);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new RejectedExecutionException("任务入队被中断", e);
            }
        }
    }

    public void shutdown(Duration await) {
        executor.shutdownNow();
        if (await == null || await.isZero() || await.isNegative()) {
            return;
        }
        try {
            if (!executor.awaitTermination(await.toMillis(), TimeUnit.MILLISECONDS)) {
                log.warn("分片 {} 关闭超时", shardIndex);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static final class NamedThreadFactory implements ThreadFactory {
        private final AtomicInteger counter = new AtomicInteger();
        private final String prefix;

        private NamedThreadFactory(String prefix) {
            this.prefix = prefix;
        }

        @Override
        public Thread newThread(Runnable r) {
            Thread thread = new Thread(r);
            thread.setName(prefix + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        }
    }
}
