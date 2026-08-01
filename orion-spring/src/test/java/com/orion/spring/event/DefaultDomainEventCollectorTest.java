package com.orion.spring.event;

import com.orion.api.domain.EntityId;
import com.orion.core.domain.AggregateRoot;
import com.orion.core.event.DomainEvent;
import com.orion.core.event.domain.DomainEventBatchPublisher;
import com.orion.spring.event.projection.InTransactionProjectionDispatcher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class DefaultDomainEventCollectorTest {

    @AfterEach
    void clearTransactionState() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.getSynchronizations()
                    .forEach(synchronization -> synchronization.afterCompletion(TransactionSynchronization.STATUS_UNKNOWN));
        }
        TransactionSynchronizationManager.unbindResourceIfPossible(DefaultDomainEventCollector.class.getName());
        TransactionSynchronizationManager.clear();
    }

    @Test
    void noTransactionFailsBeforeClearingEventsOrInvokingProjectionAndOutbox() {
        DomainEventBatchPublisher batchPublisher = mock(DomainEventBatchPublisher.class);
        InTransactionProjectionDispatcher projectionDispatcher = mock(InTransactionProjectionDispatcher.class);
        DefaultDomainEventCollector collector = new DefaultDomainEventCollector(batchPublisher, projectionDispatcher);
        TestAggregate aggregate = aggregateWithEvent();

        assertThatIllegalStateException()
                .isThrownBy(() -> collector.collectFrom(aggregate))
                .withMessageContaining("active caller transaction");

        assertThat(aggregate.hasEvents()).isTrue();
        verifyNoInteractions(batchPublisher, projectionDispatcher);
    }

    @Test
    void beforeCommitPlansDurableSnapshotsBeforeInTransactionProjection() {
        DomainEventBatchPublisher batchPublisher = mock(DomainEventBatchPublisher.class);
        InTransactionProjectionDispatcher projectionDispatcher = mock(InTransactionProjectionDispatcher.class);
        DefaultDomainEventCollector collector = new DefaultDomainEventCollector(batchPublisher, projectionDispatcher);
        TestAggregate aggregate = aggregateWithEvent();
        beginTransactionSynchronization();

        collector.collectFrom(aggregate);
        beforeCommitSynchronizations();

        var order = inOrder(batchPublisher, projectionDispatcher);
        order.verify(batchPublisher).persistAndPublish(org.mockito.ArgumentMatchers.anyList());
        order.verify(projectionDispatcher).dispatch(org.mockito.ArgumentMatchers.anyList());
        assertThat(aggregate.hasEvents()).isFalse();
    }

    @Test
    void durablePlanningFailurePreventsInTransactionProjection() {
        DomainEventBatchPublisher batchPublisher = mock(DomainEventBatchPublisher.class);
        InTransactionProjectionDispatcher projectionDispatcher = mock(InTransactionProjectionDispatcher.class);
        DefaultDomainEventCollector collector = new DefaultDomainEventCollector(batchPublisher, projectionDispatcher);
        TestAggregate aggregate = aggregateWithEvent();
        beginTransactionSynchronization();
        doThrow(new IllegalStateException("durable append failure"))
                .when(batchPublisher).persistAndPublish(org.mockito.ArgumentMatchers.anyList());
        collector.collectFrom(aggregate);

        assertThatIllegalStateException()
                .isThrownBy(() -> beforeCommitSynchronizations())
                .withMessageContaining("durable append failure");

        verifyNoInteractions(projectionDispatcher);
    }

    private static void beginTransactionSynchronization() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
    }

    private static void beforeCommitSynchronizations() {
        List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
        assertThat(synchronizations).hasSize(1);
        synchronizations.forEach(synchronization -> synchronization.beforeCommit(false));
    }

    private static TestAggregate aggregateWithEvent() {
        TestAggregate aggregate = new TestAggregate();
        aggregate.raise();
        return aggregate;
    }

    private static final class TestAggregate extends AggregateRoot<TestId> {
        private TestAggregate() {
            super(new TestId("aggregate-1"));
        }

        private void raise() {
            raiseEvent(new TestEvent());
        }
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
