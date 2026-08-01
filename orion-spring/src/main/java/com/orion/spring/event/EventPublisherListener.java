package com.orion.spring.event;

import com.orion.event.bus.EventBus;
import com.orion.event.bus.TransportTargetMismatchException;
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

/**
 * Advances one persisted Outbox delivery through the AFTER_COMMIT state machine.
 *
 * <p>U2 production handling accepts only {@link OutboxDeliveryTransactionCommittedEvent}: it claims the exact
 * key, reloads its immutable snapshot, dispatches the recorded channel, then transitions the same key. Legacy
 * overloads remain only for U5 source compatibility and reject direct invocation; they are not Spring listeners.</p>
 */
@Slf4j
public class EventPublisherListener {

    private final OutboxEventService outboxEventService;
    private final WorkerIdGenerator workerIdGenerator;
    private final OutboxDeliveryReader outboxDeliveryReader;
    private final OutboxChannelPublisher outboxChannelPublisher;

    /** Retains the pre-U2 construction shape for source compatibility; legacy dispatch is disabled in U2. */
    public EventPublisherListener(
            EventBus eventBus,
            OutboxEventService outboxEventService,
            WorkerIdGenerator workerIdGenerator) {
        this(outboxEventService, workerIdGenerator, null, null);
    }

    /** Creates the U2 snapshot-only listener without enabling any legacy EventBus route. */
    public EventPublisherListener(
            OutboxEventService outboxEventService,
            WorkerIdGenerator workerIdGenerator,
            OutboxDeliveryReader outboxDeliveryReader,
            OutboxChannelPublisher outboxChannelPublisher) {
        this(null, outboxEventService, workerIdGenerator, outboxDeliveryReader, outboxChannelPublisher);
    }

    /** Retains the pre-U2 construction shape for source compatibility; the EventBus is deliberately unused. */
    public EventPublisherListener(
            EventBus eventBus,
            OutboxEventService outboxEventService,
            WorkerIdGenerator workerIdGenerator,
            OutboxDeliveryReader outboxDeliveryReader,
            OutboxChannelPublisher outboxChannelPublisher) {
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

    public void handle(IntegrationEventTransactionCommittedEvent event) {
        throw legacyCommittedEventDispatchDisabled();
    }

    public void handle(DomainEventTransactionCommittedEvent event) {
        throw legacyCommittedEventDispatchDisabled();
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

    private static UnsupportedOperationException legacyCommittedEventDispatchDisabled() {
        return new UnsupportedOperationException(
                "Legacy committed-event dispatch is disabled in U2; dispatch persisted delivery snapshots instead");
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
