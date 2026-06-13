package com.orion.test.event;

import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.event.core.registry.EventUpgrader;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 事件升级链断言 DSL（基于 {@link EventTypeRegistry#findUpgrader} + {@link FakeEventJsonCodec}）。
 *
 * <p>P2-5 测试支撑：照搬 Wow「先升级 JSON 中间态、再反序列化」时序——先经 registry 找升级链把旧 JSON 升级，
 * 再用 fake codec 解码为 Map 供链式断言。无升级器时原样返回（passthrough）。</p>
 */
public final class EventUpgradeAssert {

    private final EventTypeRegistry registry;
    private final FakeEventJsonCodec codec = new FakeEventJsonCodec();

    private EventUpgradeAssert(EventTypeRegistry registry) {
        this.registry = registry;
    }

    public static EventUpgradeAssert forRegistry(EventTypeRegistry registry) {
        return new EventUpgradeAssert(registry);
    }

    /**
     * 应用 {@code type} 从 {@code from→to} 的升级链（无升级器则原样），返回升级后的 JSON 中间态。
     */
    public String upgrade(String type, int from, int to, String json) {
        Optional<EventUpgrader> upgrader = registry.findUpgrader(type, from, to);
        return upgrader.map(u -> u.upgrade(json)).orElse(json);
    }

    /**
     * 升级后再以 fake codec 解码为 Map，供 {@code assertThat(...).containsEntry(...)} 链式断言。
     */
    public Map<String, Object> upgradeAndDecode(String type, int from, int to, String json) {
        return codec.decode(upgrade(type, from, to, json));
    }

    /** 断言 {@code type} 在 {@code from→to} 无升级器（原样返回路径）。 */
    public EventUpgradeAssert hasNoUpgrader(String type, int from, int to) {
        assertThat(registry.findUpgrader(type, from, to))
                .as("expected no upgrader for %s %d->%d", type, from, to)
                .isEmpty();
        return this;
    }
}
