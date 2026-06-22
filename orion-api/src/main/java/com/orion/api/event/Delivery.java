package com.orion.api.event;

/**
 * 事件投递通道枚举（P3-2a）。
 *
 * <p>由 {@link com.orion.api.annotation.Published#delivery()} 引用，声明事件的发布范围。
 * 配合 {@link com.orion.api.annotation.Published} 默认值红线使用
 * （[ADR-0003](../../../../../doc/project-refactor-plan/adr/0003-event-metadata-window.md) §2.1 裁决一）：
 * <ul>
 *   <li>{@link #LOCAL} — 进程内派发（默认，零元数据事件行为等价今日纯 {@code DomainEvent}）。</li>
 *   <li>{@link #DISTRIBUTED} — 仅跨进程发布（Redis Stream 等）。</li>
 *   <li>{@link #LOCAL_FIRST} — 先本地后跨进程（异步双发，门禁后 P3-3 {@code DeliveryRouter} 扇出）。</li>
 * </ul>
 *
 * <p>P3-2a 仅落地枚举 + {@link com.orion.api.annotation.Published} 解析为 headers，<b>不接发布扇出</b>
 * （扇出 = 门禁后 P3-3 的 {@code DeliveryRouter}，[ADR-0003](../../../../../doc/project-refactor-plan/adr/0003-event-metadata-window.md) §2.4 范围红线）。
 *
 * @since P3-2a
 */
public enum Delivery {
    /**
     * 进程内派发（默认值）。零元数据事件等价今日纯 {@code DomainEvent}——本地 invoker 派发，不写 Outbox / Redis。
     */
    LOCAL,

    /**
     * 仅跨进程发布。{@code @Published(delivery=DISTRIBUTED)} 必显式 {@code topic}（不回退 {@code @Subscribe}/类名，
     * 10 §7.4.2 红线，缺失 fail-fast 交 P3-2b）。
     */
    DISTRIBUTED,

    /**
     * 先本地后跨进程（异步双发）。本期不接扇出；门禁后 P3-3 {@code DeliveryRouter} 落地。
     */
    LOCAL_FIRST
}