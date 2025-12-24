package com.orion.infrastructure.event.store;

import com.orion.core.event.EventStore;
import com.orion.core.event.data.DomainEventData;
import lombok.extern.slf4j.Slf4j;

import java.time.Instant;
import java.util.List;

/**
 * 抽象事件存储实现
 * 提供通用的验证逻辑和错误处理
 */
@Slf4j
public abstract class AbstractEventStore implements EventStore {

    @Override
    public void append(List<DomainEventData<?>> events) {
        if (events.isEmpty()) {
            return;
        }

        log.debug("Append {}", events.getFirst().getArId());

        doAppend(events);
    }

    @Override
    public List<DomainEventData<?>> load(String aggregateIdentifier, int limit) {

        if (log.isDebugEnabled()) {
            log.debug("Load {} - limit[{}]", aggregateIdentifier, limit);
        }

        if (limit < 0) {
            throw new IllegalArgumentException(
                    aggregateIdentifier + " limit[" + limit + "] must be greater than or equal to 0!");
        }

        return doLoad(aggregateIdentifier, limit);
    }

    @Override
    public List<DomainEventData<?>> load(
            String aggregateIdentifier,
            Instant headEventTime,
            Instant tailEventTime) {

        if (headEventTime.isAfter(tailEventTime)) {
            throw new IllegalArgumentException(
                    aggregateIdentifier + " headEventTime[" + headEventTime + "] must be before or equal to tailEventTime[" + tailEventTime + "]!");
        }

        return doLoad(aggregateIdentifier, headEventTime, tailEventTime);
    }

    /**
     * 具体的事件流追加实现
     * 由子类实现具体的存储逻辑
     */
    protected abstract void doAppend(List<DomainEventData<?>> events);

    /**
     * 具体的事件流加载实现（按版本范围）
     * 由子类实现具体的查询逻辑
     */
    protected abstract List<DomainEventData<?>> doLoad(String aggregateIdentifier, int limit);

    /**
     * 具体的事件流加载实现（按时间范围）
     * 由子类实现具体的查询逻辑
     */
    protected abstract List<DomainEventData<?>> doLoad(
            String aggregateIdentifier,
            Instant headEventTime,
            Instant tailEventTime);
}
