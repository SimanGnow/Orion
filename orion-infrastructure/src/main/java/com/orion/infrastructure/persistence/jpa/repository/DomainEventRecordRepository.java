package com.orion.infrastructure.persistence.jpa.repository;

import com.orion.infrastructure.persistence.jpa.entity.DomainEventRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;


@Repository
public interface DomainEventRecordRepository extends JpaRepository<DomainEventRecord, String> {
    /**
     * 根据聚合ID查找事件
     */
    List<DomainEventRecord> findByAggregateId(String aggregateId);

    /**
     * 根据事件ID查找事件
     */
    DomainEventRecord findByEventId(String eventId);

    /**
     * 根据聚合ID和时间范围查找事件
     */
    List<DomainEventRecord> findByAggregateIdAndRaisedAtBetween(String aggregateId, Instant startTime, Instant endTime);

}