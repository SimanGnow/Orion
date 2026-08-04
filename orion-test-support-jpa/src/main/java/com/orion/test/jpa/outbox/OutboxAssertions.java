package com.orion.test.jpa.outbox;

import com.orion.core.outbox.OutboxEventEntity;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.test.wait.OrionAwaitility;
import org.assertj.core.api.Assertions;

import java.time.Duration;

/**
 * Outbox 状态断言 DSL：
 * <pre>{@code
 * OutboxAssertions.against(repository)
 *     .assertEventually(key)
 *     .reachesState(EventState.SUCCEED, OutboxAssertions.within(Duration.ofSeconds(5)));
 * }</pre>
 */
public final class OutboxAssertions {

    private final OutboxEventRepository repository;

    public OutboxAssertions(OutboxEventRepository repository) {
        this.repository = repository;
    }

    public static OutboxAssertions against(OutboxEventRepository repository) {
        return new OutboxAssertions(repository);
    }

    public EventualOutboxAssertion assertEventually(OutboxDeliveryKey key) {
        return new EventualOutboxAssertion(repository, key);
    }

    /** 语法糖：保留 within(duration) 写法。 */
    public static Duration within(Duration timeout) {
        return timeout;
    }

    public static final class EventualOutboxAssertion {

        private final OutboxEventRepository repository;
        private final OutboxDeliveryKey key;

        EventualOutboxAssertion(OutboxEventRepository repository, OutboxDeliveryKey key) {
            this.repository = repository;
            this.key = key;
        }

        public void reachesState(OutboxEventEntity.EventState target, Duration timeout) {
            OrionAwaitility.awaitAtMost(timeout).untilAsserted(() -> {
                OutboxEvent row = repository.findByEventIdAndChannel(key.eventId(), key.channel());
                Assertions.assertThat(row)
                        .as("outbox row for eventId %s and channel %s should exist", key.eventId(), key.channel())
                        .isNotNull();
                Assertions.assertThat(row.getState())
                        .as("outbox state for eventId %s and channel %s", key.eventId(), key.channel())
                        .isEqualTo(target);
            });
        }
    }
}
