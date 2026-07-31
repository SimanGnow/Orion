package com.orion.event.core.delivery;

/**
 * Outbox 计划生成的实际投递通道。
 *
 * <p>与业务声明 {@code Delivery} 不同：{@code LOCAL_FIRST} 会在后续路由阶段展开为两个实际通道，
 * 因此不属于持久化行的 channel 值。</p>
 */
public enum Channel {
    LOCAL,
    DISTRIBUTED
}
