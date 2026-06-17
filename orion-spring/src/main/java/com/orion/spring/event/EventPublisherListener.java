package com.orion.spring.event;

import com.orion.api.event.EventProcessingMode;
import com.orion.event.bus.EventBus;
import com.orion.core.event.data.DomainEventData;
import com.orion.core.event.data.IntegrationEventData;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.spring.event.domain.DomainEventTransactionCommittedEvent;
import com.orion.spring.event.integration.IntegrationEventTransactionCommittedEvent;
import com.orion.outbox.core.service.OutboxEventService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.function.Consumer;

/**
 * 监听事务提交后事件，按 outbox 状态机推进事件发布。
 * <p>
 * P0-3 起：使用 worker_id 抢占模型；{@link OutboxEventService#claim(String, String)} 抢占失败时跳过。
 * P0-4 起：workerId 通过 {@link WorkerIdGenerator} 统一从 JVM 注入，与 worker_registry 中本实例的注册行对齐；
 * 本路径使用无 lease 分支的 claim（事件刚刚被本事务持久化为 INIT，不存在 lease 过期 PROCESSING 需窃取）。
 */
@Slf4j
@RequiredArgsConstructor
public class EventPublisherListener {

    private final EventBus eventBus;
    private final OutboxEventService outboxEventService;
    private final WorkerIdGenerator workerIdGenerator;

    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void handle(IntegrationEventTransactionCommittedEvent event) {
        // P2-11 followup [P1]：integration publish 返回 CompletableFuture——必须 join 让失败抛入下方 catch 走 markFailed，
        // 否则 RedisEventBus.publish 内部抛错只会变成 failed future 被默默丢弃，listener 仍 markSucceed（silent loss）。
        processEvents(event.getEvents(), eventData -> eventBus.integration().publish(eventData).join());
    }

    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void handle(DomainEventTransactionCommittedEvent event) {
        processEvents(event.getEvents(), eventData -> eventBus.domain().publish(EventProcessingMode.SYNC, eventData));
    }

    private <T> void processEvents(List<T> events, Consumer<T> publisher) {
        String workerId = workerIdGenerator.currentWorkerId();
        for (T eventData : events) {
            String eventId = extractEventId(eventData);
            if (!outboxEventService.claim(eventId, workerId)) {
                log.warn("跳过事件 {}：claim 失败（可能不在 INIT/FAILED 状态或已被其他 worker 持有）", eventId);
                continue;
            }

            try {
                publisher.accept(eventData);
                if (!outboxEventService.markSucceed(eventId, workerId)) {
                    // 事件已成功发布，但 markSucceed 返回 0 — 通常意味着本 worker 的 lease 已过期、
                    // 行被其他 worker 抢回；后续补偿调度可能重复发布。需要观测并按需告警。
                    log.warn("事件 {} 已发布但 markSucceed 失败：worker={}，行可能已被其他 worker 抢回，存在重复发布风险",
                            eventId, workerId);
                }
            } catch (Exception e) {
                boolean marked = outboxEventService.markFailed(eventId, workerId, e.getMessage());
                if (marked) {
                    log.warn("事件 {} 发布失败已标记 FAILED：worker={}", eventId, workerId, e);
                } else {
                    log.warn("事件 {} 发布失败但 markFailed 也失败：worker={}，行可能已被其他 worker 抢回", eventId, workerId, e);
                }
            }
        }
    }

    private <T> String extractEventId(T eventData) {
        if (eventData instanceof IntegrationEventData<?> integrationEvent) {
            return integrationEvent.getEventId();
        } else if (eventData instanceof DomainEventData<?> domainEvent) {
            return domainEvent.getEventId();
        }
        throw new IllegalArgumentException("Unsupported event type: " + eventData.getClass());
    }
}
