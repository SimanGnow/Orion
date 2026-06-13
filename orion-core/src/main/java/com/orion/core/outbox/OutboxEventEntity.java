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
     * 获取事件种类（DOMAIN / INTEGRATION）。
     *
     * <p>P2-4：业务事件类型字符串改用 {@link #getEventTypeName()}（列 {@code event_type}）；
     * 本枚举语义为「种类」，列改名 {@code event_kind}，新代码推荐用别名 {@link #getEventKind()}。
     * 本方法<b>保留为抽象兼容主入口</b>——旧自定义实现已实现它，零源码/二进制破坏。</p>
     *
     * @deprecated 语义迁移到 {@link #getEventKind()}；本方法保留为兼容锚点，下一大版本删除。
     */
    @Deprecated
    EventType getEventType();

    /**
     * 获取事件种类（DOMAIN / INTEGRATION）。默认委托 {@link #getEventType()}，旧实现无需改动即得本方法。
     */
    default EventType getEventKind() {
        return getEventType();
    }

    /**
     * 获取业务事件类型（如 {@code order.created}，列 {@code event_type}）：替代 className 做反序列化路由
     * （配合 {@code EventTypeRegistry}）。默认回退 {@link #getEventClass()}（FQCN）——兼容旧实现，
     * 亦对齐 2.0 双写期默认；读优先本字段、回退 {@code eventClass}。
     */
    default String getEventTypeName() {
        return getEventClass();
    }

    /**
     * 获取事件 schema 版本（列 {@code schema_version}）。默认 {@code 1}，兼容旧实现。
     */
    default int getSchemaVersion() {
        return 1;
    }

    /**
     * 获取 stream 归并键（列 {@code stream_id}）：同一聚合/命令产生的事件归并标识。
     *
     * <p>P2-6：<b>write-only reservation</b>——2.0 仅落库，不消费、<b>不提供 stream 内排序语义</b>，
     * 为 2.1+ batch 发布预留。默认回退 {@link #getEventId()}（与写入端「无聚合信息时 fallback event_id」一致），
     * 兼容旧实现。</p>
     */
    default String getStreamId() {
        return getEventId();
    }

    /**
     * 获取 stream 内序号（列 {@code sequence_no}）。
     *
     * <p>P2-6：<b>write-only reservation</b>——2.0 固定 {@code 0}、不消费；2.1+ 启用 stream 时才单调递增。默认 {@code 0}。</p>
     */
    default long getSequenceNo() {
        return 0L;
    }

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
