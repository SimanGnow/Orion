package com.orion.test.wait;

import org.awaitility.Awaitility;
import org.awaitility.core.ConditionFactory;

import java.time.Duration;

/**
 * Awaitility 默认配置封装：5s 上限、100ms 轮询。
 */
public final class OrionAwaitility {

    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration DEFAULT_POLL_INTERVAL = Duration.ofMillis(100);

    private OrionAwaitility() {
    }

    public static ConditionFactory awaitDefault() {
        return Awaitility.await()
                .atMost(DEFAULT_TIMEOUT)
                .pollInterval(DEFAULT_POLL_INTERVAL);
    }

    public static ConditionFactory awaitAtMost(Duration timeout) {
        return Awaitility.await()
                .atMost(timeout)
                .pollInterval(DEFAULT_POLL_INTERVAL);
    }
}
