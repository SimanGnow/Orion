package com.orion.outbox.core.service;

import java.time.Instant;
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
     * @param cursor             游标对象（用于分页），具体类型由实现类定义
     * @param batchSize          批次大小
     * @param lookBackSeconds    INIT 状态超过该秒数才进入补偿（避免 publisher 监听器尚未消费的新事件被重复处理）
     * @param leaseExpiredBefore PROCESSING 状态且 {@code claim_at < leaseExpiredBefore} 时进入补偿（P0-4 lease 过期回收）
     * @return 待重试的事件列表
     */
    List<?> findNextRetry(Object cursor, int batchSize, int lookBackSeconds, Instant leaseExpiredBefore);
}
