package com.orion.core.event;

/**
 * 领域事件处理模式，用于指示总线选择串行或并行策略。
 */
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
