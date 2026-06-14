package com.orion.jpa.repository;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.integration.ReceivedEventRepository;
import com.orion.jpa.entity.ReceivedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * JPA 实现的已接收事件仓储
 *
 * <p>使用 Spring Data JPA 提供集成事件接收记录的持久化能力。
 * 通过数据库唯一索引保证事件消费的幂等性。
 *
 * @see ReceivedEventRepository
 * @see ReceivedEvent
 */
@RequiredArgsConstructor
public class JpaReceivedEventRepository implements ReceivedEventRepository {

    private final ReceivedEventJpaRepository jpaRepository;

    @Override
    public void save(IntegrationEventData<?> eventData, String consumerId) {
        jpaRepository.save(new ReceivedEvent(eventData, consumerId));
    }

    @Override
    public boolean exists(String consumerId, String eventId) {
        return jpaRepository.existsByConsumerIdAndEventId(consumerId, eventId);
    }
}
