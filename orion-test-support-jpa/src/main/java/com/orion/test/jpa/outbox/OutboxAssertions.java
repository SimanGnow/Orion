package com.orion.test.jpa.outbox;

import com.orion.core.outbox.OutboxEventEntity;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.test.wait.OrionAwaitility;
import org.assertj.core.api.Assertions;

import java.time.Duration;

/**
 * Outbox 状态断言 DSL：
 * <pre>{@code
 * OutboxAssertions.against(repository)
 *     .assertEventually(eventId)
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

    public EventualOutboxAssertion assertEventually(String eventId) {
        return new EventualOutboxAssertion(repository, eventId);
    }

    /** 语法糖：保留 within(duration) 写法。 */
    public static Duration within(Duration timeout) {
        return timeout;
    }

    public static final class EventualOutboxAssertion {

        private final OutboxEventRepository repository;
        private final String eventId;

        EventualOutboxAssertion(OutboxEventRepository repository, String eventId) {
            this.repository = repository;
            this.eventId = eventId;
        }

        public void reachesState(OutboxEventEntity.EventState target, Duration timeout) {
            OrionAwaitility.awaitAtMost(timeout).untilAsserted(() -> {
                OutboxEvent row = repository.findByEventId(eventId);
                Assertions.assertThat(row)
                        .as("outbox row for eventId %s should exist", eventId)
                        .isNotNull();
                Assertions.assertThat(row.getState())
                        .as("outbox state for eventId %s", eventId)
                        .isEqualTo(target);
            });
        }
    }
}
