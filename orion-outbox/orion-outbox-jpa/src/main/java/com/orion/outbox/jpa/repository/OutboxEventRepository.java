package com.orion.outbox.jpa.repository;

import com.orion.core.outbox.OutboxEventEntity;
import com.orion.outbox.jpa.entity.OutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;

/**
 * OutboxEvent的Spring Data JPA Repository
 * 内部使用,对外通过JpaOutboxRepository暴露
 */
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    /**
     * 根据事件ID查找
     */
    OutboxEvent findByEventId(String eventId);

    /**
     * 查找指定状态且需要重试的事件
     */
    List<OutboxEvent> findByStateAndNextRetryAtBefore(OutboxEventEntity.EventState state, Instant time);

    /**
     * 查找所有指定状态的事件
     */
    List<OutboxEvent> findByState(OutboxEventEntity.EventState state);
}
