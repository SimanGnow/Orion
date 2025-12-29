package com.orion.outbox.core.service;

/**
 * Outbox 事件服务接口
 * <p>
 * 定义 Outbox 事件的状态更新操作
 * </p>
 */
public interface OutboxEventService {

    /**
     * 标记事件为 PREPARED 状态
     *
     * @param eventId 事件 ID
     * @return true 表示标记成功，false 表示标记失败（事件不存在或状态不允许）
     */
    boolean markAsPreparedByEventId(String eventId);

    /**
     * 标记事件为 SUCCEED 状态
     *
     * @param eventId 事件 ID
     * @return true 表示标记成功，false 表示标记失败
     */
    boolean markSucceedByEventId(String eventId);

    /**
     * 标记事件为 FAILED 状态
     *
     * @param eventId 事件 ID
     * @param errorMsg 错误信息
     * @return true 表示标记成功，false 表示标记失败
     */
    boolean markFailedByEventId(String eventId, String errorMsg);
}
