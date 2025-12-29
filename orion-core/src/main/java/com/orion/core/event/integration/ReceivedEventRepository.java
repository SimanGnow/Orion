package com.orion.core.event.integration;

import com.orion.core.event.data.IntegrationEventData;

/**
 * 已接收事件仓储接口
 *
 * <p>负责存储已消费的集成事件记录，用于实现幂等性保证。
 * 该接口抽象了具体的持久化实现（JPA/MongoDB/Redis等）。
 *
 * <p>主要职责：
 * <ul>
 *   <li>保存已接收的事件记录</li>
 *   <li>通过唯一索引防止重复消费</li>
 *   <li>提供事件消费历史查询能力</li>
 * </ul>
 *
 * @since 1.0
 */
public interface ReceivedEventRepository {

    /**
     * 保存已接收的事件记录
     *
     * <p>该方法应该保证幂等性，通过事件ID的唯一性约束来防止重复保存。
     * 如果事件ID已存在，实现类应该抛出适当的异常（如 DuplicateKeyException）。
     *
     * @param eventData 集成事件数据
     * @throws RuntimeException 如果保存失败或事件ID重复
     */
    void save(IntegrationEventData<?> eventData);

    /**
     * 检查事件是否已经被接收过
     *
     * @param eventId 事件ID
     * @return 如果事件已接收返回 true，否则返回 false
     */
    boolean exists(String eventId);
}
