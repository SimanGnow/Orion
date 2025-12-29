package com.orion.outbox.core.service;

import java.util.List;

/**
 * Outbox 查询服务接口
 * <p>
 * 定义查找待重试事件的操作
 * </p>
 */
public interface OutboxFindNextRetry {

    /**
     * 查找下一批待重试的事件
     *
     * @param cursor 游标对象（用于分页），具体类型由实现类定义
     * @param batchSize 批次大小
     * @param lookBackSeconds 查询时间窗口（秒）
     * @return 待重试的事件列表
     */
    List<?> findNextRetry(Object cursor, int batchSize, int lookBackSeconds);
}
