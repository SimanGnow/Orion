package com.orion.it.arch;

import com.orion.api.event.IntegrationEvent;
import com.orion.event.core.domain.DomainEventHandler;
import com.orion.event.core.domain.EventHandlerInvoker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * U4 unified handler boundary: historical IntegrationEvent subtypes remain valid DomainEvent payloads.
 */
@DisplayName("U4 unified DomainEventHandler type boundary")
class DomainEventHandlerTypeGuardTest {

    @Test
    @DisplayName("DomainEventHandler<IntegrationEvent subtype> registers through generic resolution")
    void integrationSubtypeRegistersThroughGenericResolution() {
        EventHandlerInvoker invoker = new EventHandlerInvoker();
        DomainEventHandler<LegacyIntegrationEvent> handler = new LegacyIntegrationHandler();

        assertThatCode(() -> invoker.registerHandler(handler))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("IntegrationEvent subtype registers through explicit event type")
    void integrationSubtypeRegistersThroughExplicitType() {
        EventHandlerInvoker invoker = new EventHandlerInvoker();
        DomainEventHandler<LegacyIntegrationEvent> handler = new LegacyIntegrationHandler();

        assertThatCode(() -> invoker.registerHandler(LegacyIntegrationEvent.class, handler))
                .doesNotThrowAnyException();
    }

    private static final class LegacyIntegrationHandler
            implements DomainEventHandler<LegacyIntegrationEvent> {

        @Override
        public void handle(LegacyIntegrationEvent domainEvent) {
            // no-op
        }
    }

    private static final class LegacyIntegrationEvent implements IntegrationEvent {

        @Override
        public String getTopic() {
            return "legacy.integration";
        }

        @Override
        public String getId() {
            return "evt-legacy";
        }

        @Override
        public Instant getRaisedAt() {
            return Instant.parse("2026-08-01T00:00:00Z");
        }
    }
}
