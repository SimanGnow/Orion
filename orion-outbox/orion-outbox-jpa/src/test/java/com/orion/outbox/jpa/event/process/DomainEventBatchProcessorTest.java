package com.orion.outbox.jpa.event.process;

import com.orion.api.domain.EntityId;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.core.event.DomainEvent;
import com.orion.core.event.domain.DomainEventBatch;
import com.orion.event.core.delivery.DomainEventDataSnapshot;
import com.orion.event.core.delivery.DurableEventPublisher;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

class DomainEventBatchProcessorTest {

    @Test
    void convertsAggregateEventsToNeutralDataAndDelegatesTheWholeBatchToDurablePublisher() {
        DurableEventPublisher durablePublisher = mock(DurableEventPublisher.class);
        DomainEventBatchProcessor processor = new DomainEventBatchProcessor(durablePublisher);
        TestEvent first = new TestEvent();
        TestEvent second = new TestEvent();

        processor.persistAndPublish(List.of(new DomainEventBatch(
                TestAggregate.class,
                new TestId("aggregate-1"),
                List.of(first, second))));

        @SuppressWarnings("unchecked")
        var events = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(durablePublisher).publishAll(same(processor), events.capture());
        assertThat(events.getValue()).hasSize(2).allSatisfy(eventData -> {
            assertThat(eventData).isInstanceOf(DomainEventDataSnapshot.class);
            DomainEventEnvelope<?> neutralData = (DomainEventEnvelope<?>) eventData;
            assertThat(neutralData.getEventId()).isEqualTo(neutralData.getPayload().getId());
        });
        assertThat(((DomainEventEnvelope<?>) events.getValue().get(0)).getPayload()).isSameAs(first);
        assertThat(((DomainEventEnvelope<?>) events.getValue().get(1)).getPayload()).isSameAs(second);
        verifyNoMoreInteractions(durablePublisher);
    }

    @Test
    void ownsNoJpaCreationOrLegacyCommittedEventPath() throws Exception {
        assertThat(DomainEventBatchProcessor.class.getDeclaredConstructors())
                .anySatisfy(constructor -> assertThat(constructor.getParameterTypes())
                        .containsExactly(DurableEventPublisher.class));
        assertThat(DomainEventBatchProcessor.class.getDeclaredFields())
                .extracting(field -> field.getType().getName())
                .doesNotContain(
                        "com.orion.outbox.jpa.repository.OutboxEventRepository",
                        "com.orion.core.outbox.OutboxEventFactory",
                        "com.orion.core.event.domain.TransactionCommittedEventPublisher");
        assertThat(DomainEventBatchProcessor.class
                .getMethod("persistAndPublish", List.class)
                .getAnnotation(Transactional.class)).isNull();
    }

    private static final class TestAggregate {
    }

    private static final class TestEvent extends DomainEvent {
    }

    private record TestId(String value) implements EntityId {
        @Override
        public String getValue() {
            return value;
        }
    }
}
