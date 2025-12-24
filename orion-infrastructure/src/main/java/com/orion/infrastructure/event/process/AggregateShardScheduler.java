package com.orion.infrastructure.event.process;

import org.apache.commons.lang3.StringUtils;

/**
 * 负责将聚合 ID 映射到固定分片，保证同一聚合在同一线程上顺序处理。
 */
final class AggregateShardScheduler {
    private final int shardCount;

    AggregateShardScheduler(int shardCount) {
        if (shardCount <= 0) {
            throw new IllegalArgumentException("shardCount must be positive");
        }
        this.shardCount = shardCount;
    }

    int shardOf(String aggregateId) {
        if (StringUtils.isBlank(aggregateId)) {
            return 0;
        }
        return Math.floorMod(aggregateId.hashCode(), shardCount);
    }
}
