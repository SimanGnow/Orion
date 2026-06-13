package com.orion.event.core.registry;

/**
 * 事件 Schema 升级器——作用于反序列化<b>之前</b>的 JSON 中间态（照搬 Wow {@code EventUpgrader} 时序：
 * 先按 {@code schema_version} 升级旧 JSON，再 {@code resolve} 反序列化）。
 *
 * <p><b>P2-4 仅引入类型占位</b>，以支撑 {@link EventTypeRegistry#findUpgrader} 的签名（当前恒返回空）。
 * 完整升级链——按 {@code (eventType, fromVersion→toVersion)} 分组、{@code @Order} 排序、多级链式应用——
 * 由 <b>P2-5</b> 落地，届时可细化本接口。</p>
 */
public interface EventUpgrader {

    /**
     * 升级 JSON 中间态：输入旧版本事件 JSON，返回升级后的 JSON。
     */
    String upgrade(String json);

    /**
     * 升级器排序（多级升级时按 order 升序应用）。
     */
    default int order() {
        return 0;
    }
}
