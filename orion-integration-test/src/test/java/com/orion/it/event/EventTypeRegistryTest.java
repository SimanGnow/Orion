package com.orion.it.event;

import com.orion.event.core.registry.DefaultEventTypeRegistry;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.event.core.registry.EventUpgrader;
import com.orion.event.core.registry.EventUpgraderFactory;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link DefaultEventTypeRegistry} 纯逻辑单测。
 *
 * <p>放在 {@code orion-integration-test} 而非 {@code orion-event-core}：后者是纯端口模块，
 * enforcer 白名单仅允许 {@code orion-api + slf4j + lombok}，不能引入 JUnit/AssertJ 测试依赖
 * （与 {@code EventTypeShimCompatTest} 同样的取舍）。</p>
 */
class EventTypeRegistryTest {

    /** 测试用事件类——其 FQCN 以 {@code com.orion.it.event} 开头，供白名单用例复用。 */
    static class FakeEvent {
    }

    @Test
    void registerThenResolveHitsExactTypeAndVersion() {
        DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry();
        registry.register("order.created", 1, FakeEvent.class);

        assertThat(registry.resolve("order.created", 1)).isEqualTo(FakeEvent.class);
    }

    @Test
    void resolveRegisteredTypeWithUnknownVersionThrows() {
        DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry();
        registry.register("order.created", 1, FakeEvent.class);

        assertThatThrownBy(() -> registry.resolve("order.created", 2))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("版本未知");
    }

    @Test
    void resolveUnregisteredFallsBackToClassNameWhenNoWhitelist() {
        // 空白名单 → 放行所有 FQCN（兼容 P2-4 之前 Class.forName 行为）
        DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry();

        assertThat(registry.resolve(FakeEvent.class.getName(), 1)).isEqualTo(FakeEvent.class);
    }

    @Test
    void resolveByClassNameAllowsWhitelistedPackage() {
        DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry(List.of("com.orion.it.event"));

        assertThat(registry.resolve(FakeEvent.class.getName(), 1)).isEqualTo(FakeEvent.class);
    }

    @Test
    void resolveByClassNameRejectsNonWhitelistedPackage() {
        DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry(List.of("com.example.allowed"));

        assertThatThrownBy(() -> registry.resolve(FakeEvent.class.getName(), 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("白名单");
    }

    @Test
    void resolveByClassNameRejectsSiblingPrefixPackage() {
        // 前缀绕过防护：白名单 com.orion.it.event 不应放行兄弟包 com.orion.it.eventevil
        DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry(List.of("com.orion.it.event"));

        assertThatThrownBy(() -> registry.resolve("com.orion.it.eventevil.Payload", 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("白名单");
    }

    @Test
    void resolveUnknownClassNameThrows() {
        DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry();

        assertThatThrownBy(() -> registry.resolve("com.orion.it.event.NoSuchEvent", 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("类不存在");
    }

    @Test
    void registeredClassBypassesWhitelist() {
        // 显式注册的 Class 可信，即使 FQCN 不在白名单也能命中
        DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry(List.of("com.example.allowed"));
        registry.register("order.created", 1, FakeEvent.class);

        assertThat(registry.resolve("order.created", 1)).isEqualTo(FakeEvent.class);
    }

    @Test
    void findUpgraderReturnsEmptyWhenNoUpgraderRegistered() {
        DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry();

        assertThat(registry.findUpgrader("order.created", 1, 2)).isEmpty();
    }

    // ---------- P2-10：latestVersion + resolveForRead（upgrade-on-read 编排）----------

    static class FakeEventV2 {
    }

    static class FakeEventV3 {
    }

    private static EventUpgrader upgrader(String type, int fromVersion) {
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
                return "UPGRADED_" + fromVersion + "_TO_" + (fromVersion + 1);
            }
        };
    }

    private static DefaultEventTypeRegistry registryWith(EventUpgrader... upgraders) {
        return new DefaultEventTypeRegistry(List.of(), new EventUpgraderFactory(List.of(upgraders)));
    }

    @Test
    void latestVersionReturnsMaxRegisteredVersion() {
        DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry();
        registry.register("order.created", 1, FakeEvent.class);
        registry.register("order.created", 3, FakeEventV3.class);
        registry.register("order.created", 2, FakeEventV2.class);

        assertThat(registry.latestVersion("order.created")).hasValue(3);
    }

    @Test
    void latestVersionEmptyWhenUnregistered() {
        assertThat(new DefaultEventTypeRegistry().latestVersion("nope")).isEqualTo(Optional.empty());
    }

    @Test
    void resolveForReadUpgradesToLatestAndResolvesTargetClass() {
        DefaultEventTypeRegistry registry = registryWith(upgrader("order.created", 1));
        registry.register("order.created", 1, FakeEvent.class);
        registry.register("order.created", 2, FakeEventV2.class);

        EventTypeRegistry.ResolvedRead resolved = registry.resolveForRead("order.created", 1, "{\"a\":1}");

        assertThat(resolved.type()).isEqualTo(FakeEventV2.class);   // 目标 = 最新版本类
        assertThat(resolved.json()).isEqualTo("UPGRADED_1_TO_2");   // 升级链已作用于 JSON
    }

    @Test
    void resolveForReadNoUpgradeWhenStoredIsLatest() {
        DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry();
        registry.register("order.created", 1, FakeEvent.class);

        EventTypeRegistry.ResolvedRead resolved = registry.resolveForRead("order.created", 1, "{\"a\":1}");

        assertThat(resolved.type()).isEqualTo(FakeEvent.class);
        assertThat(resolved.json()).isEqualTo("{\"a\":1}");          // 已是最新 → 原样
    }

    @Test
    void resolveForReadUnregisteredFallsBackToClassNameNoUpgrade() {
        // opt-in：未注册逻辑类型 → latestVersion 空 → 目标 = storedVersion → 不升级、按 FQCN 解析
        DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry();

        EventTypeRegistry.ResolvedRead resolved = registry.resolveForRead(FakeEvent.class.getName(), 1, "{}");

        assertThat(resolved.type()).isEqualTo(FakeEvent.class);
        assertThat(resolved.json()).isEqualTo("{}");
    }

    @Test
    void resolveForReadPropagatesMissingUpgraderStepFailFast() {
        // latest=3 但仅注册 1→2（缺 2→3）→ findUpgrader 缺环 → resolveForRead 透传 fail-fast
        DefaultEventTypeRegistry registry = registryWith(upgrader("order.created", 1));
        registry.register("order.created", 1, FakeEvent.class);
        registry.register("order.created", 3, FakeEventV3.class);

        assertThatThrownBy(() -> registry.resolveForRead("order.created", 1, "{}"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("缺环");
    }

    @Test
    void legacyRegistryWithoutLatestVersionStillCompilesAndResolveForReadDegradesToFqcn() {
        // P2-10 review followup [P1]：外部旧式实现只实现 register/resolve/findUpgrader（不覆盖 latestVersion）
        // 须能编译；latestVersion default 返回空 → resolveForRead 不升级、按 storedVersion FQCN 回退解析
        EventTypeRegistry legacy = new EventTypeRegistry() {
            @Override
            public void register(String eventType, int version, Class<?> javaType) {
            }

            @Override
            public Class<?> resolve(String eventType, int version) {
                try {
                    return Class.forName(eventType);
                } catch (ClassNotFoundException e) {
                    throw new IllegalArgumentException(e);
                }
            }

            @Override
            public java.util.Optional<EventUpgrader> findUpgrader(String eventType, int fromVersion, int toVersion) {
                return java.util.Optional.empty();
            }
            // 不覆盖 latestVersion / resolveForRead —— 走接口 default
        };

        EventTypeRegistry.ResolvedRead resolved = legacy.resolveForRead(FakeEvent.class.getName(), 1, "{\"a\":1}");

        assertThat(resolved.type()).isEqualTo(FakeEvent.class);   // FQCN 回退
        assertThat(resolved.json()).isEqualTo("{\"a\":1}");        // 不升级（latestVersion default 空）
    }
}
