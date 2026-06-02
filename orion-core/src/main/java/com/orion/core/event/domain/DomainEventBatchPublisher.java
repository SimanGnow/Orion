package com.orion.core.event.domain;

import java.util.List;

/**
 * 领域事件批发布端口。
 * <p>
 * Spring 事务收集器仅依赖该端口；具体 Outbox/JPA 持久化与事务内事件发布由适配层实现。
 */
public interface DomainEventBatchPublisher {

    /**
     * 持久化并在事务内发布领域事件包裹。
     *
     * @param envelopes 领域事件包裹列表
     */
    void persistAndPublish(List<DomainEventEnvelope> envelopes);
}
