package com.orion.core.event.integration;

import com.orion.api.event.data.IntegrationEventData;

/**
 * 已接收事件仓储接口
 *
 * <p>负责存储已消费的集成事件记录，用于实现幂等性保证。
 * 该接口抽象了具体的持久化实现（JPA/MongoDB/Redis等）。
 *
 * <p>P2-7：幂等粒度由「全局 event_id 一次」升级为「每 consumer 一次」——签名携带 {@code consumerId}，
 * 由复合唯一约束 {@code (consumer_id, event_id)} 保证。旧单参签名保留为 {@code @Deprecated} default 委托。
 *
 * @since 1.0
 */
public interface ReceivedEventRepository {

    /**
     * 保存已接收的事件记录（P2-7：每 consumer 一次幂等）。
     *
     * <p>通过复合唯一约束 {@code (consumer_id, event_id)} 保证「同一 consumer 同一 event 仅一次」；
     * 重复保存应抛 {@code DataIntegrityViolationException}（{@code DuplicateKeyException} 为其子类），由调用方捕获跳过。
     *
     * @param eventData  集成事件数据
     * @param consumerId 消费者标识
     */
    void save(IntegrationEventData<?> eventData, String consumerId);

    /**
     * 保存已接收的事件记录（旧单参签名）。
     *
     * @deprecated P2-7 起改用 {@link #save(IntegrationEventData, String)} 携带 consumerId；
     * 本默认实现按 {@code __default__} 消费者委托，兼容旧调用。
     */
    @Deprecated
    default void save(IntegrationEventData<?> eventData) {
        save(eventData, "__default__");
    }

    /**
     * 检查指定 consumer 是否已接收过该事件（P2-7）。
     *
     * @param consumerId 消费者标识
     * @param eventId    事件ID
     * @return 已接收返回 true
     */
    boolean exists(String consumerId, String eventId);

    /**
     * 检查事件是否已被接收过（旧单参签名）。
     *
     * @deprecated P2-7 起改用 {@link #exists(String, String)} 携带 consumerId；本默认实现按 {@code __default__} 委托。
     */
    @Deprecated
    default boolean exists(String eventId) {
        return exists("__default__", eventId);
    }
}
