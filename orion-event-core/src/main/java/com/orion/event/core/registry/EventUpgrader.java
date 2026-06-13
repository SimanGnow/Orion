package com.orion.event.core.registry;

/**
 * 事件 Schema 升级器——作用于反序列化<b>之前</b>的 JSON 中间态（照搬 Wow {@code EventUpgrader} 时序：
 * 先按 {@code schema_version} 升级旧 JSON，再 {@code resolve} 反序列化）。
 *
 * <p><b>P2-5 落地契约</b>：每个升级器声明所属业务事件类型 {@link #eventType()} 与升级<b>起点版本</b>
 * {@link #fromVersion()}，按「单步升级」模型把 {@code fromVersion} 的 JSON 升到 {@code fromVersion + 1}。
 * {@link EventUpgraderFactory} 按 {@code (eventType, fromVersion)} 分组、{@link #order()} 排序，
 * 把 {@code from → to} 的若干单步升级器串成链（见 {@link EventTypeRegistry#findUpgrader}）。</p>
 *
 * <p>升级只操作 JSON 中间态字符串，<b>不触碰 typed 对象</b>；真实 codec 接入（生产反序列化前调用本链）由 P2-8 完成。</p>
 */
public interface EventUpgrader {

    /**
     * 适用的业务事件类型（与 {@link EventTypeRegistry} 的 {@code eventType} 一致）。
     */
    String eventType();

    /**
     * 升级起点版本：本升级器把 {@code fromVersion} 的事件 JSON 升级到 {@code fromVersion + 1}。
     */
    int fromVersion();

    /**
     * 升级 JSON 中间态：输入 {@code fromVersion} 版本的事件 JSON，返回升级后的 JSON。
     */
    String upgrade(String json);

    /**
     * 同一 {@code (eventType, fromVersion)} 存在多个升级器时的应用次序（升序）。
     */
    default int order() {
        return 0;
    }
}
