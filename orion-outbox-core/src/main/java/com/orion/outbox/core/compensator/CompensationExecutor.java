package com.orion.outbox.core.compensator;

import com.orion.core.event.EventProcessingMode;
import com.orion.core.event.bus.EventBus;
import com.orion.core.event.data.DomainEventData;
import com.orion.core.event.data.IntegrationEventData;
import com.orion.core.outbox.WorkerIdGenerator;
import com.orion.outbox.core.service.OutboxEventMapper;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.core.service.OutboxFindNextRetry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * 补偿执行器抽象实现
 * <p>
 * 使用模板方法模式定义补偿流程，子类实现存储特定逻辑
 * </p>
 * <p>
 * P0-3 起：通过 {@link OutboxEventService#claim(String, String)} 原子抢占事件。
 * P0-4 起：使用 lease-aware claim 重载，允许接管 {@code claim_at < NOW - leaseMs} 的卡顿
 * PROCESSING（原 worker 失联）；workerId 由 {@link WorkerIdGenerator} 统一生成，
 * 与 {@code worker_registry} 表中的注册行对齐。
 * </p>
 */
@Slf4j
@RequiredArgsConstructor
public abstract class CompensationExecutor implements EventCompensator {

    protected final EventBus eventBus;
    protected final OutboxFindNextRetry findNextRetry;
    protected final OutboxEventService eventService;
    protected final OutboxEventMapper eventMapper;
    protected final WorkerIdGenerator workerIdGenerator;
    protected final long leaseMs;

    @Override
    public int compensate(int batchSize, int lookBackSeconds) {
        int totalCompensated = 0;
        Object lastCursor = null;
        // 同一轮 compensate 使用同一 leaseExpiredBefore，保证 findNextRetry 与 claim 判定同步
        Instant leaseExpiredBefore = Instant.now().minus(Duration.ofMillis(leaseMs));

        while (true) {
            // 1. 查询待重试事件（INIT/FAILED + lease 过期的 PROCESSING），由子类实现
            List<?> nextBatch = findNextRetryBatch(lastCursor, batchSize, lookBackSeconds, leaseExpiredBefore);

            if (nextBatch.isEmpty()) {
                break;
            }

            // 2. 补偿事件（通用逻辑）
            int compensated = compensateEvents(nextBatch, leaseExpiredBefore);
            totalCompensated += compensated;

            // 3. 更新游标（子类实现）
            lastCursor = extractCursor(nextBatch);

            // 4. 批次间休眠，避免数据库压力
            sleepBetweenBatches();
        }

        log.info("补偿完成，成功处理 {} 个事件", totalCompensated);
        return totalCompensated;
    }

    /**
     * 补偿事件列表（通用逻辑）
     *
     * @param events             事件列表
     * @param leaseExpiredBefore 与 findNextRetry 同一窗口的 lease 过期阈值
     * @return 成功补偿的事件数量
     */
    protected int compensateEvents(List<?> events, Instant leaseExpiredBefore) {
        int successCount = 0;
        String workerId = workerIdGenerator.currentWorkerId();

        for (Object event : events) {
            String eventId = extractEventId(event);
            try {
                // 1. 抢占（INIT/FAILED → PROCESSING；并允许窃取 lease 过期的 PROCESSING）
                if (!eventService.claim(eventId, workerId, leaseExpiredBefore)) {
                    log.warn("跳过事件 {}: claim 失败（不在 INIT/FAILED/lease 过期 PROCESSING 或被其他 worker 持有）", eventId);
                    continue;
                }

                // 2. 转换事件数据
                Object eventData = eventMapper.mapToEventData(event);

                // 3. 发布事件
                publishEvent(eventData);

                // 4. 标记成功
                if (eventService.markSucceed(eventId, workerId)) {
                    successCount++;
                } else {
                    log.warn("事件 {} markSucceed 失败：可能已被 lease 过期回收", eventId);
                }

            } catch (Exception e) {
                handleCompensationError(event, e);
            }
        }

        return successCount;
    }

    /**
     * 发布事件
     *
     * @param eventData 事件数据
     */
    private void publishEvent(Object eventData) {
        if (eventData instanceof DomainEventData<?> domainEventData) {
            eventBus.domain().publish(EventProcessingMode.SYNC, domainEventData);
        } else if (eventData instanceof IntegrationEventData<?> integrationEventData) {
            eventBus.integration().publish(integrationEventData);
        } else {
            throw new IllegalArgumentException("不支持的事件类型: " + eventData.getClass());
        }
    }

    /**
     * 处理补偿异常
     *
     * @param event 事件对象
     * @param e 异常
     */
    protected void handleCompensationError(Object event, Exception e) {
        String eventId = extractEventId(event);
        String workerId = workerIdGenerator.currentWorkerId();
        log.error("事件补偿失败: {}", eventId, e);

        // 标记为失败（截断错误信息，避免超长）
        String errorMsg = truncateErrorMessage(e.getMessage(), 500);
        boolean marked = eventService.markFailed(eventId, workerId, errorMsg);
        if (!marked) {
            log.warn("事件 {} 补偿异常后 markFailed 失败：worker={}，行可能已被其他 worker 抢回或不在 PROCESSING",
                    eventId, workerId);
        }
    }

    /**
     * 批次间休眠
     */
    protected void sleepBetweenBatches() {
        try {
            Thread.sleep(100); // 100ms
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 截断错误信息
     *
     * @param message 错误信息
     * @param maxLength 最大长度
     * @return 截断后的错误信息
     */
    private String truncateErrorMessage(String message, int maxLength) {
        if (message == null) {
            return null;
        }
        return message.length() > maxLength
                ? message.substring(0, maxLength) + "..."
                : message;
    }

    // ========== 子类需实现的抽象方法 ==========

    /**
     * 查询下一批待重试事件
     *
     * @param cursor             游标对象
     * @param batchSize          批次大小
     * @param lookBackSeconds    INIT 状态查询时间窗口
     * @param leaseExpiredBefore PROCESSING lease 过期阈值（P0-4）
     * @return 待重试的事件列表
     */
    protected abstract List<?> findNextRetryBatch(Object cursor, int batchSize, int lookBackSeconds, Instant leaseExpiredBefore);

    /**
     * 从事件中提取事件 ID
     *
     * @param event 事件对象
     * @return 事件 ID
     */
    protected abstract String extractEventId(Object event);

    /**
     * 从批次中提取游标
     *
     * @param events 事件列表
     * @return 游标对象
     */
    protected abstract Object extractCursor(List<?> events);
}
