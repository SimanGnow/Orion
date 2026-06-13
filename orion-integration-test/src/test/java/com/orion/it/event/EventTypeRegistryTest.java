package com.orion.it.event;

import com.orion.event.core.registry.DefaultEventTypeRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;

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
}
