package com.orion.event.core.metadata;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.EventProcessingMode;
import com.orion.api.event.MessageHeaders;
import com.orion.event.core.registry.RegisteredEvent;

import java.util.Objects;

/**
 * 把 {@link Published} + {@link RegisteredEvent} + 事件 payload 派生字段解析为 {@link MessageHeaders}（P3-2a）。
 *
 * <p>纯 Java、零 Spring（过 event-core enforcer）。无状态、线程安全、可作单例 bean。
 *
 * <h3>默认值红线（ADR-0003 §2.1 裁决一 + 10 §7.4.2）</h3>
 * <ul>
 *   <li>{@code delivery}：默认 {@link Delivery#LOCAL}（无 {@link Published} 注解时）。</li>
 *   <li>{@code mode}：默认 {@link EventProcessingMode#AUTO}。</li>
 *   <li>{@code partitionKey}：{@code arId != null && !blank ? arId : eventId}（P2-6 {@code stream_id} 口径，
 *       化解集成事件无 {@code arId} 的 null 污染）。</li>
 *   <li>{@code topic}：{@code delivery≠LOCAL} 时必显式 {@link Published#topic()}、不回退 {@code @Subscribe}/类名
 *       （10 §7.4.2 红线，缺失 fail-fast 交 P3-2b）；{@code delivery=LOCAL} 时不写入 headers。</li>
 *   <li>{@code schemaVersion}：来自 {@link RegisteredEvent#version()}，无注解则不写入。</li>
 * </ul>
 *
 * <p>本期仅声明 + 解析为 headers，<b>不触发任何发布扇出</b>（发布模型未动，ADR-0003 §2.4 范围红线）。
 *
 * @since P3-2a
 */
public final class MetadataResolver {

    /**
     * 解析事件类 + payload 派生字段为 {@link MessageHeaders}。
     *
     * @param eventClass 事件类（api 契约类型；非 {@code null}）
     * @param arId       事件所属聚合根 ID（可 {@code null}——集成事件无聚合归并键）
     * @param eventId    事件 ID（非 {@code null}；{@code partitionKey} 回退源）
     * @return 解析后的 headers（{@code delivery} / {@code mode} / {@code topic} / {@code schemaVersion} / {@code partitionKey}）
     */
    public MessageHeaders resolve(Class<?> eventClass, String arId, String eventId) {
        Objects.requireNonNull(eventClass, "eventClass");
        Objects.requireNonNull(eventId, "eventId");

        Published published = eventClass.getAnnotation(Published.class);
        RegisteredEvent registered = eventClass.getAnnotation(RegisteredEvent.class);

        Delivery delivery = (published != null) ? published.delivery() : Delivery.LOCAL;
        EventProcessingMode mode = (published != null) ? published.mode() : EventProcessingMode.AUTO;
        String topic = (published != null && !published.topic().isEmpty()) ? published.topic() : null;

        MessageHeaders.Builder builder = MessageHeaders.builder()
                .delivery(delivery)
                .mode(mode)
                .partitionKey(derivePartitionKey(arId, eventId));

        if (registered != null) {
            builder.schemaVersion(registered.version());
        }
        if (topic != null) {
            builder.topic(topic);
        }
        return builder.build();
    }

    /**
     * {@code partitionKey} 派生（P2-6 {@code stream_id} 口径）：
     * {@code arId != null && !blank ? arId : eventId}（非 null，化解集成事件无 {@code arId} 的 null 污染）。
     */
    private static String derivePartitionKey(String arId, String eventId) {
        if (arId != null && !arId.isBlank()) {
            return arId;
        }
        return eventId;
    }
}