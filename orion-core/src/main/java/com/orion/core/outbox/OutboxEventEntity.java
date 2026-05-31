package com.orion.core.outbox;

/** @deprecated P1-3 迁移到 com.orion.outbox.core.port 包（orion-outbox-core 模块）。旧路径保留兼容，P1-9 删除。 */

import lombok.Getter;

/**
 * Outbox事件实体接口
 * 用于解耦infrastructure层与具体持久化实现
 */
@Deprecated
public interface OutboxEventEntity {

    /**
     * 获取事件ID
     */
    String getEventId();

    /**
     * 获取事件类名
     */
    String getEventClass();

    /**
     * 获取事件数据(JSON)
     */
    String getEventData();

    /**
     * 获取事件类型
     */
    EventType getEventType();

    /**
     * 获取事件状态
     */
    EventState getState();

    /**
     * 设置事件状态
     */
    void setState(EventState state);

    /**
     * 获取重试次数
     */
    Integer getRetryCount();

    /**
     * 准备重试
     * @return true表示可以重试,false表示已达到最大重试次数
     */
    boolean prepareForRetry();

    /**
     * 设置错误信息
     */
    void setErrorMessage(String errorMessage);

    /**
     * 事件类型枚举
     */
    enum EventType {
        DOMAIN,
        INTEGRATION
    }

    /**
     * 事件状态枚举
     * <p>
     * 状态机：
     * <pre>
     *   INIT ──claim──▶ PROCESSING ──succeed──▶ SUCCEED
     *                       │
     *                       └──fail──▶ FAILED ──claim──▶ PROCESSING
     * </pre>
     * <b>P0-3 起 PREPARED 重命名为 PROCESSING</b>，对齐 worker_id 抢占语义。
     */
    @Getter
    enum EventState {
        INIT(0, "init"),
        PROCESSING(1, "processing"),
        SUCCEED(2, "succeed"),
        FAILED(-1, "failed");

        private final Integer code;
        private final String name;

        EventState(Integer code, String name) {
            this.code = code;
            this.name = name;
        }

    }
}
