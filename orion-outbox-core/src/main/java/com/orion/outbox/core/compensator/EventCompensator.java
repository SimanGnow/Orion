package com.orion.outbox.core.compensator;

/**
 * 事件补偿器接口
 * <p>
 * 定义 Outbox 模式的补偿行为，支持不同的存储实现（JPA、Redis、MongoDB 等）
 * </p>
 */
public interface EventCompensator {

    /**
     * 执行事件补偿
     *
     * @param batchSize 批次大小，每次处理的事件数量
     * @param lookBackSeconds 查询时间窗口（秒），INIT 状态事件超过该时间才会被查询
     * @return 成功补偿的事件数量
     */
    int compensate(int batchSize, int lookBackSeconds);
}
