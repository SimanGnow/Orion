package com.orion.event.core.codec;

/**
 * 事件 JSON 编解码端口（P2-8）。
 *
 * <p><b>纯接口，零 Gson</b>——`orion-event-core` 不引入序列化库；Gson 实现由 `orion-event-bus-redis` 自持
 * （`GsonEventJsonCodec`），Spring 装配在 starter-redis。消化 P1-9 carve-out（§遗留 #7）：把序列化耦合从
 * `orion-core` 的 `GsonKit` 抽象为本端口。</p>
 */
public interface EventJsonCodec {

    /** 序列化事件对象为 JSON。 */
    String encode(Object event);

    /** 反序列化 JSON 到指定类型。 */
    <T> T decode(String json, Class<T> type);

    /**
     * 生产反序列化（接入升级链）：先按 {@code (eventType, fromVersion → toVersion)} 经
     * {@code EventUpgraderFactory}（P2-5）升级 JSON 中间态，再用
     * {@code EventTypeRegistry.resolve(eventType, toVersion)}（P2-4）定位目标类并反序列化。
     *
     * <p>无适用升级器时按原 JSON 反序列化；照搬 Wow「先升级 JSON、再反序列化」时序。</p>
     *
     * @return 反序列化后的 typed 事件对象
     */
    Object decodeWithUpgrade(String json, String eventType, int fromVersion, int toVersion);

    /**
     * 生产反序列化（升到<b>最新</b>注册版本）：读取在途/存储的 {@code fromVersion} 事件 JSON 时，自动以
     * {@code EventTypeRegistry.latestVersion(eventType)} 为目标版本经升级链升级、再 resolve 反序列化（P2-11，
     * 复用 P2-10 {@code EventTypeRegistry.resolveForRead}）。调用方无需显式给 {@code toVersion}。
     *
     * <p>仅 registry-backed 实现（{@code GsonEventJsonCodec}）支持；无 registry 的实现（如测试 fake codec）
     * 默认抛 {@link UnsupportedOperationException}。registry 在场但目标类型未注册/缺环等错误透传自 registry。</p>
     */
    default Object decodeToLatest(String json, String eventType, int fromVersion) {
        throw new UnsupportedOperationException("decodeToLatest 需要 registry-backed 的 codec 实现");
    }
}
