package com.orion.spring.event.receive;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.event.core.receive.ReceivedEventRepository;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TransactionalReceiptAwareEventExecutorTest {

    private static final String EXECUTOR_CONTRACT =
            "com.orion.event.core.receive.ReceiptAwareEventExecutor";
    private static final String TRANSACTIONAL_EXECUTOR =
            "com.orion.spring.event.receive.TransactionalReceiptAwareEventExecutor";

    @Test
    void exposesOneSharedReceiptExecutionContract() {
        assertThatCode(() -> {
            Class<?> contract = Class.forName(EXECUTOR_CONTRACT);
            Class<?> implementation = Class.forName(TRANSACTIONAL_EXECUTOR);
            Method execute = contract.getMethod(
                    "execute", DomainEventEnvelope.class, String.class, Runnable.class);

            assertThat(contract.isInterface()).isTrue();
            assertThat(contract.getDeclaredMethods()).containsExactly(execute);
            assertThat(execute.getReturnType()).isEqualTo(void.class);
            assertThat(contract.isAssignableFrom(implementation)).isTrue();
        }).doesNotThrowAnyException();
    }

    @Test
    void checksReceiptThenSavesAndDispatches() {
        List<String> trace = new ArrayList<>();
        TrackingRepository repository = new TrackingRepository(trace);
        TransactionalReceiptAwareEventExecutor executor =
                new TransactionalReceiptAwareEventExecutor(repository);
        DomainEventEnvelope<SampleEvent> envelope = envelope("evt-1");

        executor.execute(envelope, "consumer-A", () -> trace.add("dispatch"));

        assertThat(trace).containsExactly("exists", "save", "dispatch");
        assertThat(repository.checkedConsumerId).isEqualTo("consumer-A");
        assertThat(repository.checkedEventId).isEqualTo("evt-1");
        assertThat(repository.savedEnvelope).isSameAs(envelope);
        assertThat(repository.savedConsumerId).isEqualTo("consumer-A");
    }

    @Test
    void existingReceiptSkipsSaveAndDispatch() {
        List<String> trace = new ArrayList<>();
        TrackingRepository repository = new TrackingRepository(trace);
        repository.alreadyExists = true;
        TransactionalReceiptAwareEventExecutor executor =
                new TransactionalReceiptAwareEventExecutor(repository);

        executor.execute(envelope("evt-1"), "consumer-A", () -> trace.add("dispatch"));

        assertThat(trace).containsExactly("exists");
    }

    @Test
    void usesThePersistedPayloadIdentityForALegacyEnvelopeMismatch() {
        TrackingRepository repository = new TrackingRepository(new ArrayList<>());
        TransactionalReceiptAwareEventExecutor executor =
                new TransactionalReceiptAwareEventExecutor(repository);
        DomainEventEnvelope<SampleEvent> legacyEnvelope =
                new TestEnvelope("legacy-envelope-id", new SampleEvent("payload-id"));

        executor.execute(legacyEnvelope, "consumer-A", () -> { });

        assertThat(repository.checkedEventId).isEqualTo("payload-id");
        assertThat(repository.savedEnvelope).isSameAs(legacyEnvelope);
    }

    @Test
    void rejectsMissingReceiptIdentityAndDispatchInputs() {
        TransactionalReceiptAwareEventExecutor executor =
                new TransactionalReceiptAwareEventExecutor(new TrackingRepository(new ArrayList<>()));

        assertThatThrownBy(() -> executor.execute(null, "consumer-A", () -> { }))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("envelope must not be null");
        assertThatThrownBy(() -> executor.execute(
                new TestEnvelope("evt-1", null), "consumer-A", () -> { }))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("payload must not be null");
        assertThatThrownBy(() -> executor.execute(
                new TestEnvelope("envelope-id", new SampleEvent(null)), "consumer-A", () -> { }))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("eventId must not be blank");
        assertThatThrownBy(() -> executor.execute(
                new TestEnvelope("envelope-id", new SampleEvent(" ")), "consumer-A", () -> { }))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("eventId must not be blank");
        assertThatThrownBy(() -> executor.execute(envelope("evt-1"), null, () -> { }))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("consumerId must not be blank");
        assertThatThrownBy(() -> executor.execute(envelope("evt-1"), " ", () -> { }))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("consumerId must not be blank");
        assertThatThrownBy(() -> executor.execute(envelope("evt-1"), "consumer-A", null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("dispatch must not be null");
    }

    @Test
    void propagatesSaveAndDispatchFailuresUnchanged() {
        TrackingRepository failingRepository = new TrackingRepository(new ArrayList<>());
        RuntimeException saveFailure = new IllegalStateException("receipt failed");
        failingRepository.saveFailure = saveFailure;
        TransactionalReceiptAwareEventExecutor receiptFailureExecutor =
                new TransactionalReceiptAwareEventExecutor(failingRepository);

        assertThatThrownBy(() -> receiptFailureExecutor.execute(
                envelope("evt-1"), "consumer-A", () -> { }))
                .isSameAs(saveFailure);

        RuntimeException dispatchFailure = new IllegalArgumentException("handler failed");
        TransactionalReceiptAwareEventExecutor dispatchFailureExecutor =
                new TransactionalReceiptAwareEventExecutor(
                        new TrackingRepository(new ArrayList<>()));

        assertThatThrownBy(() -> dispatchFailureExecutor.execute(
                envelope("evt-2"), "consumer-A", () -> {
                    throw dispatchFailure;
                }))
                .isSameAs(dispatchFailure);
    }

    private static DomainEventEnvelope<SampleEvent> envelope(String eventId) {
        return new TestEnvelope(eventId, new SampleEvent(eventId));
    }

    private static final class TrackingRepository implements ReceivedEventRepository {
        private final List<String> trace;
        private boolean alreadyExists;
        private RuntimeException saveFailure;
        private String checkedConsumerId;
        private String checkedEventId;
        private DomainEventEnvelope<? extends DomainEvent> savedEnvelope;
        private String savedConsumerId;

        private TrackingRepository(List<String> trace) {
            this.trace = trace;
        }

        @Override
        public void save(
                DomainEventEnvelope<? extends DomainEvent> eventData,
                String consumerId) {
            trace.add("save");
            savedEnvelope = eventData;
            savedConsumerId = consumerId;
            if (saveFailure != null) {
                throw saveFailure;
            }
        }

        @Override
        public boolean exists(String consumerId, String eventId) {
            trace.add("exists");
            checkedConsumerId = consumerId;
            checkedEventId = eventId;
            return alreadyExists;
        }
    }

    private record TestEnvelope(String eventId, SampleEvent payload)
            implements DomainEventEnvelope<SampleEvent> {

        @Override
        public String getEventId() {
            return eventId;
        }

        @Override
        public SampleEvent getPayload() {
            return payload;
        }

        @Override
        public Instant getTimestamp() {
            return Instant.parse("2026-08-01T00:00:00Z");
        }

        @Override
        public String getArId() {
            return "aggregate-1";
        }
    }

    private record SampleEvent(String id) implements DomainEvent {

        @Override
        public String getId() {
            return id;
        }

        @Override
        public Instant getRaisedAt() {
            return Instant.parse("2026-08-01T00:00:00Z");
        }
    }
}
