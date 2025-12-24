package com.orion.infrastructure.event.compensation;

import com.orion.core.event.EventProcessingMode;
import com.orion.core.event.bus.EventBus;
import com.orion.core.event.data.DomainEventData;
import com.orion.core.event.data.IntegrationEventData;
import com.orion.infrastructure.event.service.OutboxEventService;
import com.orion.infrastructure.persistence.jpa.entity.OutboxEvent;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * 事件补偿器
 * 职责：处理领域事件和集成事件的补偿
 */
@Slf4j
@Component
public class EventCompensator {
    
    @Resource
    private EventBus eventBus;
    @Resource
    private OutboxFindNextRetry outboxFindNextRetry;
    @Resource
    private OutboxEventService outboxEventService;
    @Resource
    private OutboxEventMapper outboxEventMapper;
    
    /**
     * 执行事件补偿
     * @param limit 批量大小
     * @param lookBackSeconds 查询时间窗口
     */
    public void compensate(int limit, int lookBackSeconds) {
        Instant lastTimestamp = null;
        Long lastId = null;

        while (true) {
            // 查找需要补偿的事件
            List<OutboxEvent> nextRetry = outboxFindNextRetry.findNextRetry(lastTimestamp, lastId, limit, lookBackSeconds);
            
            if (nextRetry.isEmpty()) {
                break;
            }
            
            OutboxEvent lastEvent = nextRetry.getLast();
            lastTimestamp = lastEvent.getTimestamp();
            lastId = lastEvent.getId();

            compensateEvents(nextRetry);
        }
    }
    

    /**
     * 补偿指定的事件列表
     */
    private void compensateEvents(List<OutboxEvent> events) {
        List<DomainEventData<?>> domainEvents = new ArrayList<>();
        List<IntegrationEventData<?>> integrationEvents = new ArrayList<>();

        // 转换事件数据
        for (OutboxEvent event : events) {
            try {
                Object eventData = outboxEventMapper.mapToEventData(event);
                
                if (eventData instanceof DomainEventData) {
                    domainEvents.add((DomainEventData<?>) eventData);
                } else if (eventData instanceof IntegrationEventData) {
                    integrationEvents.add((IntegrationEventData<?>) eventData);
                }
                
            } catch (Exception e) {
                log.error("事件数据转换失败 eventId: {}, nextRetryAt: {}", event.getEventId(), event.getNextRetryAt(), e);
                outboxEventService.markFailedByEventId(event.getEventId(), e.getMessage());
            }
        }

        eventBus.domain().publish(EventProcessingMode.ASYNC, domainEvents);
        eventBus.integration().publish(integrationEvents);
    }
}