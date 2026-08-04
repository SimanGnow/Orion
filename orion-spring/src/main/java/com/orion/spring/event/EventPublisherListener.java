package com.orion.spring.event;

import com.orion.event.bus.EventBus;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.event.transport.TransportTargetMismatchException;
import com.orion.outbox.core.port.OutboxChannelPublisher;
import com.orion.outbox.core.port.OutboxDeliveryReader;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.service.OutboxEventService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.Objects;

/**
 * 通过 AFTER_COMMIT 状态机推进一条持久化 Outbox 投递。
 *
 * <p>U2 生产处理只接受 {@link OutboxDeliveryTransactionCommittedEvent}：抢占精确键对应的租约，重新加载不可变快照，
 * 派发记录的通道，然后推进同一键的状态。旧重载仅为 U5 源码兼容而保留，并拒绝直接调用；它们不是 Spring listener。</p>
 */
@Slf4j
public class EventPublisherListener {

    private final OutboxEventService outboxEventService;
    private final WorkerIdGenerator workerIdGenerator;
    private final OutboxDeliveryReader outboxDeliveryReader;
    private final OutboxChannelPublisher outboxChannelPublisher;

    /** 保留 U2 之前的构造形状以兼容源码；旧派发路径已在 U2 中禁用。 */
    @Deprecated(forRemoval = true)
    public EventPublisherListener(
            EventBus eventBus,
            OutboxEventService outboxEventService,
            WorkerIdGenerator workerIdGenerator) {
        this(outboxEventService, workerIdGenerator, null, null);
    }

    /** 创建仅使用 U2 快照的 listener，不启用任何旧 EventBus 路由。 */
    public EventPublisherListener(
            OutboxEventService outboxEventService,
            WorkerIdGenerator workerIdGenerator,
            OutboxDeliveryReader outboxDeliveryReader,
            OutboxChannelPublisher outboxChannelPublisher) {
        this(null, outboxEventService, workerIdGenerator, outboxDeliveryReader, outboxChannelPublisher);
    }

    /** 保留 U2 之前的构造形状以兼容源码；EventBus 有意不再使用。 */
    @Deprecated(forRemoval = true)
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
