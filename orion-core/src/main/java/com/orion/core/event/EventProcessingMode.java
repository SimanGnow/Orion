package com.orion.core.event;

/**
 * 领域事件处理模式，用于指示总线选择串行或并行策略。
 *
 * @deprecated 迁移到 {@link com.orion.api.event.EventProcessingMode}（P1-3）。
 *             P1-9 删除。
 */
@Deprecated
public enum EventProcessingMode {
    /**
     * 自动选择（使用默认策略）
     */
    AUTO,
    /**
     * 强制串行处理
     */
    SYNC,
    /**
     * 强制异步/并行处理
     */
    ASYNC
}
