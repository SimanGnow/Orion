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
     * 检查指定事件ID是否存在
     *
     * @param eventId 事件ID
     * @return 如果存在返回 true，否则返回 false
     */
    boolean existsByEventId(String eventId);
}
