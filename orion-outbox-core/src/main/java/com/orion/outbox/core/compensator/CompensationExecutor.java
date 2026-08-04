package com.orion.outbox.core.compensator;

import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.event.transport.TransportTargetMismatchException;
import com.orion.outbox.core.port.OutboxChannelPublisher;
import com.orion.outbox.core.port.OutboxDeliveryReader;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.core.service.OutboxFindNextRetry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * 仅基于快照的 Outbox 补偿模板。
 *
 * <p>候选数据的查询仍由存储实现负责，但每条选中的记录都遵循与 AFTER_COMMIT listener 相同的投递状态机：
 * 计算持久化键、抢占租约、重新加载持久化快照、派发记录的通道，然后变更该精确键对应的状态。
 * 本模板不依赖 EventBus、事件类型或运行时路由。</p>
 */
@Slf4j
@RequiredArgsConstructor
public abstract class CompensationExecutor implements EventCompensator {

    protected final OutboxFindNextRetry findNextRetry;
    protected final OutboxEventService eventService;
    protected final OutboxDeliveryReader deliveryReader;
    protected final OutboxChannelPublisher channelPublisher;
    protected final WorkerIdGenerator workerIdGenerator;
    protected final long leaseMs;

    @Override
    public int compensate(int batchSize, int lookBackSeconds) {
        int totalCompensated = 0;
        Object lastCursor = null;
        // 同一轮 compensate 使用同一 leaseExpiredBefore，保证 findNextRetry 与 claim 判定同步。
        Instant leaseExpiredBefore = Instant.now().minus(Duration.ofMillis(leaseMs));

        while (true) {
            // 1. 查询待重试事件（INIT/FAILED + lease 过期的 PROCESSING），由子类实现。
            List<?> nextBatch = findNextRetryBatch(lastCursor, batchSize, lookBackSeconds, leaseExpiredBefore);

            if (nextBatch.isEmpty()) {
                break;
            }

            // 2. 通过与 AFTER_COMMIT 相同的 snapshot-only 路径补偿。
            int compensated = compensateEvents(nextBatch, leaseExpiredBefore);
            totalCompensated += compensated;

            // 3. 更新游标（子类实现）。
            lastCursor = extractCursor(nextBatch);

            // 4. 批次间休眠，避免数据库压力。
            sleepBetweenBatches();
        }

        log.info("补偿完成，成功处理 {} 个 delivery", totalCompensated);
        return totalCompensated;
    }

    /**
     * 通过持久化投递快照抢占租约并派发一个批次。
     *
     * @param events             存储实现提供的候选记录
     * @param leaseExpiredBefore 与候选查询共享的租约回收阈值
     * @return 已通过精确键推进到 SUCCEED 的数量
     */
    protected int compensateEvents(List<?> events, Instant leaseExpiredBefore) {
        int successCount = 0;
        String workerId = workerIdGenerator.currentWorkerId();

        for (Object event : events) {
            OutboxDeliveryKey key = extractDeliveryKey(event);
            if (!eventService.claim(key, workerId, leaseExpiredBefore)) {
                log.warn("跳过 delivery {}：claim 失败（不在 INIT/FAILED/lease 过期 PROCESSING 或已被其他 worker 持有）", key);
                continue;
            }

            try {
                OutboxDelivery delivery = deliveryReader.require(key);
                channelPublisher.publish(delivery);
                if (eventService.markSucceed(key, workerId)) {
                    successCount++;
                } else {
                    log.warn("delivery {} 已发布但 markSucceed 失败：可能已被 lease 过期回收", key);
                }
            } catch (TransportTargetMismatchException mismatch) {
                markParked(key, workerId, mismatch);
            } catch (Exception exception) {
                markFailed(key, workerId, exception);
            }
        }

        return successCount;
    }

    private void markParked(OutboxDeliveryKey key, String workerId, TransportTargetMismatchException mismatch) {
        boolean marked = eventService.markParked(key, workerId, truncateErrorMessage(mismatch.getMessage(), 500));
        if (marked) {
            log.warn("delivery {} 的 transport target 不匹配，已标记 PARKED：worker={}", key, workerId, mismatch);
        } else {
            log.warn("delivery {} 的 transport target 不匹配但 markParked 失败：worker={}", key, workerId, mismatch);
        }
    }

    private void markFailed(OutboxDeliveryKey key, String workerId, Exception exception) {
        String errorMsg = truncateErrorMessage(exception.getMessage(), 500);
        boolean marked = eventService.markFailed(key, workerId, errorMsg);
        if (marked) {
            log.error("delivery {} 补偿失败，已标记 FAILED：worker={}", key, workerId, exception);
        } else {
            log.warn("delivery {} 补偿异常后 markFailed 失败：worker={}，行可能已被其他 worker 抢回或不在 PROCESSING",
                    key, workerId, exception);
        }
    }

    /** 批次间休眠。 */
    protected void sleepBetweenBatches() {
        try {
            Thread.sleep(100);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private static String truncateErrorMessage(String message, int maxLength) {
        if (message == null) {
            return null;
        }
        return message.length() > maxLength
                ? message.substring(0, maxLength) + "..."
                : message;
    }

    // ========== 子类需实现的存储适配方法 ==========

    /** 查询下一批待重试事件。 */
    protected abstract List<?> findNextRetryBatch(
            Object cursor, int batchSize, int lookBackSeconds, Instant leaseExpiredBefore);

    /** 从一条选中的存储记录计算精确的持久化投递标识。 */
    protected abstract OutboxDeliveryKey extractDeliveryKey(Object event);

    /** 从批次中提取游标。 */
    protected abstract Object extractCursor(List<?> events);
}
