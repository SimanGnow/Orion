package com.orion.spring.event;

import com.orion.api.event.EventProcessingMode;
import com.orion.event.bus.EventBus;
import com.orion.event.bus.TransportTargetMismatchException;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.outbox.core.port.OutboxChannelPublisher;
import com.orion.outbox.core.port.OutboxDeliveryReader;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.spring.event.domain.DomainEventTransactionCommittedEvent;
import com.orion.spring.event.integration.IntegrationEventTransactionCommittedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Advances one persisted Outbox delivery through the AFTER_COMMIT state machine.
 *
 * <p>U2 production handling accepts only {@link OutboxDeliveryTransactionCommittedEvent}: it claims the exact
 * key, reloads its immutable snapshot, dispatches the recorded channel, then transitions the same key. Legacy
 * overloads remain only for U5 compilation compatibility and likewise use per-channel keys for state changes.</p>
 */
@Slf4j
public class EventPublisherListener {

    private final EventBus eventBus;
    private final OutboxEventService outboxEventService;
    private final WorkerIdGenerator workerIdGenerator;
    private final OutboxDeliveryReader outboxDeliveryReader;
    private final OutboxChannelPublisher outboxChannelPublisher;

    /** Retains the pre-U2 construction shape for legacy committed-event listeners. */
    public EventPublisherListener(
            EventBus eventBus,
            OutboxEventService outboxEventService,
            WorkerIdGenerator workerIdGenerator) {
        this(eventBus, outboxEventService, workerIdGenerator, null, null);
    }

    /** Creates the U2 snapshot-only listener without enabling any legacy EventBus route. */
    public EventPublisherListener(
            OutboxEventService outboxEventService,
            WorkerIdGenerator workerIdGenerator,
            OutboxDeliveryReader outboxDeliveryReader,
            OutboxChannelPublisher outboxChannelPublisher) {
        this(null, outboxEventService, workerIdGenerator, outboxDeliveryReader, outboxChannelPublisher);
    }

    /** Full compatibility constructor used while both the legacy and U2 listeners coexist. */
    public EventPublisherListener(
            EventBus eventBus,
            OutboxEventService outboxEventService,
            WorkerIdGenerator workerIdGenerator,
            OutboxDeliveryReader outboxDeliveryReader,
            OutboxChannelPublisher outboxChannelPublisher) {
        this.eventBus = eventBus;
        this.outboxEventService = Objects.requireNonNull(outboxEventService, "outboxEventService must not be null");
        this.workerIdGenerator = Objects.requireNonNull(workerIdGenerator, "workerIdGenerator must not be null");
        this.outboxDeliveryReader = outboxDeliveryReader;
        this.outboxChannelPublisher = outboxChannelPublisher;
    }

    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void handle(OutboxDeliveryTransactionCommittedEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        OutboxDeliveryReader reader = requireSnapshotReader();
        OutboxChannelPublisher publisher = requireChannelPublisher();
        String workerId = workerIdGenerator.currentWorkerId();

        for (OutboxDeliveryKey key : event.getKeys()) {
            if (!outboxEventService.claim(key, workerId)) {
                log.warn("跳过 delivery {}：claim 失败（可能不在 INIT/FAILED 状态或已被其他 worker 持有）", key);
                continue;
            }

            try {
                OutboxDelivery delivery = reader.require(key);
                publisher.publish(delivery);
                if (!outboxEventService.markSucceed(key, workerId)) {
                    log.warn("delivery {} 已发布但 markSucceed 失败：worker={}，存在重复发布风险", key, workerId);
                }
            } catch (TransportTargetMismatchException mismatch) {
                markParked(key, workerId, mismatch);
            } catch (Exception exception) {
                markFailed(key, workerId, exception);
            }
        }
    }

    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void handle(IntegrationEventTransactionCommittedEvent event) {
        requireLegacyEventBus();
        processLegacyEvents(
                event.getEvents(),
                eventData -> new OutboxDeliveryKey(eventData.getEventId(), Channel.DISTRIBUTED),
                eventData -> eventBus.integration().publish(eventData).join());
    }

    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void handle(DomainEventTransactionCommittedEvent event) {
        requireLegacyEventBus();
        processLegacyEvents(
                event.getEvents(),
                eventData -> new OutboxDeliveryKey(eventData.getEventId(), Channel.LOCAL),
                eventData -> eventBus.domain().publish(EventProcessingMode.SYNC, eventData));
    }

    private <T> void processLegacyEvents(
            List<T> events,
            Function<T, OutboxDeliveryKey> keyExtractor,
            Consumer<T> publisher) {
        String workerId = workerIdGenerator.currentWorkerId();
        for (T eventData : events) {
            OutboxDeliveryKey key = keyExtractor.apply(eventData);
            if (!outboxEventService.claim(key, workerId)) {
                log.warn("跳过 legacy delivery {}：claim 失败（可能不在 INIT/FAILED 状态或已被其他 worker 持有）", key);
                continue;
            }

            try {
                publisher.accept(eventData);
                if (!outboxEventService.markSucceed(key, workerId)) {
                    log.warn("legacy delivery {} 已发布但 markSucceed 失败：worker={}，存在重复发布风险",
                            key, workerId);
                }
            } catch (Exception exception) {
                markFailed(key, workerId, exception);
            }
        }
    }

    private OutboxDeliveryReader requireSnapshotReader() {
        if (outboxDeliveryReader == null) {
            throw new IllegalStateException("OutboxDeliveryReader is required for snapshot delivery dispatch");
        }
        return outboxDeliveryReader;
    }

    private OutboxChannelPublisher requireChannelPublisher() {
        if (outboxChannelPublisher == null) {
            throw new IllegalStateException("OutboxChannelPublisher is required for snapshot delivery dispatch");
        }
        return outboxChannelPublisher;
    }

    private void requireLegacyEventBus() {
        if (eventBus == null) {
            throw new IllegalStateException("EventBus is required for legacy committed-event dispatch");
        }
    }

    private void markFailed(OutboxDeliveryKey key, String workerId, Exception exception) {
        boolean marked = outboxEventService.markFailed(key, workerId, exception.getMessage());
        if (marked) {
            log.warn("delivery {} 发布失败已标记 FAILED：worker={}", key, workerId, exception);
        } else {
            log.warn("delivery {} 发布失败但 markFailed 也失败：worker={}，行可能已被其他 worker 抢回",
                    key, workerId, exception);
        }
    }

    private void markParked(OutboxDeliveryKey key, String workerId, TransportTargetMismatchException mismatch) {
        boolean marked = outboxEventService.markParked(key, workerId, mismatch.getMessage());
        if (marked) {
            log.warn("delivery {} 的 transport target 不匹配，已标记 PARKED：worker={}", key, workerId, mismatch);
        } else {
            log.warn("delivery {} 的 transport target 不匹配但 markParked 失败：worker={}",
                    key, workerId, mismatch);
        }
    }
}
