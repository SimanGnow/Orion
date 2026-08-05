package com.orion.it.event;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.event.core.domain.DomainEventHandler;
import com.orion.event.core.domain.EventHandlerInvoker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P2-3 行为回归：默认 invoker 必须支持只实现 API 契约的领域事件。
 *
 * <p>本测试刻意不引用 {@code com.orion.core.event} 的兼容类型，避免 SR-3a 删除 shim 时
 * 丢失真正的派发能力覆盖。</p>
 */
@DisplayName("P2-3 默认 invoker 派发")
class DefaultInvokerDispatchIT {

    @Test
    @DisplayName("纯 api.DomainEvent 可经默认 invoker 派发")
    void pureApiDomainEventIsDispatchedByDefaultInvoker() {
        DomainEvent pureApiEvent = new DomainEvent() {
            @Override
            public String getId() {
                return "evt-x";
            }

            @Override
            public Instant getRaisedAt() {
                return Instant.EPOCH;
            }

            @Override
            public String getArId() {
                return "ar-x";
            }

            @Override
            public Long getVersion() {
                return 0L;
            }
        };
        DomainEventEnvelope<DomainEvent> data = new DomainEventEnvelope<>() {
            @Override
            public String getEventId() {
                return "evt-x";
            }

            @Override
            public DomainEvent getPayload() {
                return pureApiEvent;
            }

            @Override
            public Instant getTimestamp() {
                return Instant.EPOCH;
            }

            @Override
            public String getArId() {
                return "ar-x";
            }
        };

        EventHandlerInvoker invoker = new EventHandlerInvoker();
        AtomicReference<DomainEvent> handled = new AtomicReference<>();
        DomainEventHandler<DomainEvent> handler = handled::set;

        invoker.registerHandler(pureApiEvent.getClass(), handler);
        invoker.handle(data);

        assertThat(handled.get()).isSameAs(pureApiEvent);
    }
}
