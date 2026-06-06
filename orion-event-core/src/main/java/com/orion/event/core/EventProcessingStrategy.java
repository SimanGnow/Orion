package com.orion.event.core;

import com.orion.api.event.data.EventData;

import java.util.List;
import java.util.function.Consumer;

/**
 * 事件处理策略——给定一批事件，决定按何种方式（同步直派 / 异步分片 / ...）调用下游处理链。
 *
 * <p>P1-9 Step 3：从 {@code com.orion.core.event.EventProcessingStrategy} 迁入 orion-event-core；
 * 改用 {@code com.orion.api.event.data.EventData}（api 纯契约），切断对 orion-core 的依赖。
 * orion-core 中具体实现 {@code DirectEventProcessingStrategy} / {@code AsyncEventProcessingStrategy}
 * 仍保留在 core（默认策略实现，非端口）；event-bus-inmemory 通过本端口注入策略。
 * 旧位置保留 {@code @Deprecated extends} 兼容壳。</p>
 */
public interface EventProcessingStrategy {

    void handle(List<? extends EventData<?>> events, Consumer<List<? extends EventData<?>>> processorChain);
}
