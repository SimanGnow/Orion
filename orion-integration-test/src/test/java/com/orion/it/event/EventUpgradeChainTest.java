package com.orion.it.event;

import com.orion.event.core.registry.DefaultEventTypeRegistry;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.event.core.registry.EventUpgrader;
import com.orion.event.core.registry.EventUpgraderFactory;
import com.orion.test.event.EventUpgradeAssert;
import com.orion.test.event.FakeEventJsonCodec;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * P2-5：事件 Schema 升级链端到端——{@code EventUpgraderFactory} + {@code EventTypeRegistry.findUpgrader}
 * + fake codec，验证「先升级 JSON 中间态、再解析」时序。
 */
class EventUpgradeChainTest {

    private static final String TYPE = "order.created";
    private final FakeEventJsonCodec codec = new FakeEventJsonCodec();

    /** 单步升级器：解码 JSON → 变换 Map → 重新编码（声明式构造，便于测试）。 */
    private static EventUpgrader upgrader(String type, int fromVersion, UnaryOperator<Map<String, Object>> transform) {
        FakeEventJsonCodec codec = new FakeEventJsonCodec();
        return new EventUpgrader() {
            @Override
            public String eventType() {
                return type;
            }

            @Override
            public int fromVersion() {
                return fromVersion;
            }

            @Override
            public String upgrade(String json) {
                return codec.encode(transform.apply(codec.decode(json)));
            }
        };
    }

    private static EventTypeRegistry registryWith(EventUpgrader... upgraders) {
        return new DefaultEventTypeRegistry(List.of(), new EventUpgraderFactory(List.of(upgraders)));
    }

    @Test
    void v1JsonUpgradedToV2IsDecodable() {
        EventTypeRegistry registry = registryWith(
                upgrader(TYPE, 1, m -> {
                    m.put("currency", "CNY");
                    m.put("schemaVersion", 2);
                    return m;
                }));

        Map<String, Object> decoded = EventUpgradeAssert.forRegistry(registry)
                .upgradeAndDecode(TYPE, 1, 2, "{\"amount\":100}");

        assertThat(((Number) decoded.get("amount")).intValue()).isEqualTo(100);
        assertThat(decoded).containsEntry("currency", "CNY");
        assertThat(((Number) decoded.get("schemaVersion")).intValue()).isEqualTo(2);
    }

    @Test
    void noUpgraderReturnsOriginalJson() {
        EventTypeRegistry registry = registryWith();

        Map<String, Object> decoded = EventUpgradeAssert.forRegistry(registry)
                .hasNoUpgrader(TYPE, 1, 2)
                .upgradeAndDecode(TYPE, 1, 2, "{\"amount\":100}");

        assertThat(decoded).containsOnlyKeys("amount");
    }

    @Test
    void multiLevelUpgradeAppliedInVersionOrder() {
        // v1 设 trail="1"；v2 读 trail 追加 "-2" —— 最终 "1-2" 证明 v1→v2 顺序
        EventTypeRegistry registry = registryWith(
                upgrader(TYPE, 1, m -> {
                    m.put("trail", "1");
                    return m;
                }),
                upgrader(TYPE, 2, m -> {
                    m.put("trail", m.getOrDefault("trail", "") + "-2");
                    return m;
                }));

        Map<String, Object> decoded = EventUpgradeAssert.forRegistry(registry)
                .upgradeAndDecode(TYPE, 1, 3, "{}");

        assertThat(decoded).containsEntry("trail", "1-2");
    }

    @Test
    void upgradeOperatesOnJsonIntermediateWithoutTypedResolution() {
        // 不为该 eventType 注册任何 Java 类型：upgrade 仍能在 JSON 中间态完成，证明升级不触碰 typed 对象
        EventTypeRegistry registry = registryWith(
                upgrader(TYPE, 1, m -> {
                    m.put("upgraded", true);
                    return m;
                }));

        String upgraded = EventUpgradeAssert.forRegistry(registry).upgrade(TYPE, 1, 2, "{\"amount\":1}");
        assertThat(codec.decode(upgraded)).containsEntry("upgraded", true);

        // 反证：typed 解析独立于升级——该 eventType 未注册类型，resolve 直接抛错
        assertThatThrownBy(() -> registry.resolve(TYPE, 2)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void incompleteChainMissingFirstStepFailsFast() {
        // 请求 1→3，只注册 v2→v3（缺 v1→v2）：不得把 v2 升级器误用到 v1 JSON，应 fail-fast
        EventTypeRegistry registry = registryWith(
                upgrader(TYPE, 2, m -> {
                    m.put("step2", true);
                    return m;
                }));

        assertThatThrownBy(() -> registry.findUpgrader(TYPE, 1, 3))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("缺环");
    }

    @Test
    void incompleteChainMissingLastStepFailsFast() {
        // 请求 1→3，只注册 v1→v2（缺 v2→v3）：半链不得返回，应 fail-fast
        EventTypeRegistry registry = registryWith(
                upgrader(TYPE, 1, m -> {
                    m.put("step1", true);
                    return m;
                }));

        assertThatThrownBy(() -> registry.findUpgrader(TYPE, 1, 3))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("缺环");
    }
}
