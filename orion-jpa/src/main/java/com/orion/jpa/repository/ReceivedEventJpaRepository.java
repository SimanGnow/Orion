package com.orion.jpa.repository;

import com.orion.jpa.entity.ReceivedEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * ReceivedEvent 的 Spring Data JPA Repository
 *
 * <p>提供基础的 CRUD 操作和自定义查询方法。
 */
@Repository
public interface ReceivedEventJpaRepository extends JpaRepository<ReceivedEvent, Long> {

    /**
     * 检查指定 consumer 是否已接收过该事件（P2-7：复合幂等键）。
     *
     * @param consumerId 消费者标识
     * @param eventId    事件ID
     * @return 如果存在返回 true，否则返回 false
     */
    boolean existsByConsumerIdAndEventId(String consumerId, String eventId);
}
