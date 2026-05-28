package com.orion.test.wait;

import org.awaitility.core.ConditionTimeoutException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrionAwaitilityTest {

    @Test
    void awaitDefaultReturnsWhenConditionMet() {
        AtomicInteger counter = new AtomicInteger();

        OrionAwaitility.awaitDefault().until(() -> counter.incrementAndGet() >= 3);

        assertThat(counter.get()).isGreaterThanOrEqualTo(3);
    }

    @Test
    void awaitAtMostThrowsWhenConditionNeverMet() {
        assertThatThrownBy(() ->
                OrionAwaitility.awaitAtMost(Duration.ofMillis(300))
                        .until(() -> false)
        ).isInstanceOf(ConditionTimeoutException.class);
    }

    @Test
    void awaitDefaultUsesFiveSecondsTimeoutByDefault() {
        long start = System.nanoTime();
        assertThatThrownBy(() -> OrionAwaitility.awaitDefault().until(() -> false))
                .isInstanceOf(ConditionTimeoutException.class);
        long elapsedMs = Duration.ofNanos(System.nanoTime() - start).toMillis();

        assertThat(elapsedMs).isBetween(4_500L, 8_000L);
    }
}
