package com.orion.outbox.core.port;

import com.orion.event.core.delivery.Channel;
import lombok.Getter;

/**
 * Outbox事件实体接口
 * 用于解耦infrastructure层与具体持久化实现
 */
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
     * 获取事件种类（DOMAIN / INTEGRATION，列 {@code event_kind}）。
     */
    EventType getEventKind();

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
     * 获取实际投递通道（列 {@code channel}）。
     *
     * <p>U1 expand 兼容默认：旧实现和混版空值仍按既有 {@code event_kind} 单通道拓扑解释，
     * INTEGRATION 为 DISTRIBUTED，其余为 LOCAL。</p>
     */
    default Channel getChannel() {
        return getEventKind() == EventType.INTEGRATION ? Channel.DISTRIBUTED : Channel.LOCAL;
    }

    /** 获取分布式传输目标快照（列 {@code transport_target}）；U1 默认未启用。 */
    default String getTransportTarget() {
        return null;
    }

    /** 获取 topic 快照（列 {@code topic}）；U1 默认未启用。 */
    default String getTopic() {
        return null;
    }

    /** 获取来源 consumerId 快照（列 {@code origin_consumer_id}）；U1 仅预留。 */
    default String getOriginConsumerId() {
        return null;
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
     *                       ├──fail──▶ FAILED ──claim──▶ PROCESSING
     *                       └──park──▶ PARKED（运维终态，不自动重试）
     * </pre>
     * <b>P0-3 起 PREPARED 重命名为 PROCESSING</b>，对齐 worker_id 抢占语义。
     */
    @Getter
    enum EventState {
        INIT(0, "init"),
        PROCESSING(1, "processing"),
        SUCCEED(2, "succeed"),
        FAILED(-1, "failed"),
        PARKED(-2, "parked");

        private final Integer code;
        private final String name;

        EventState(Integer code, String name) {
            this.code = code;
            this.name = name;
        }

    }
}
