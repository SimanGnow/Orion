package com.orion.starter.autoconfigure;

import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.event.core.registry.RegisteredEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * P2-4：{@link EventTypeRegistryConfig} 装配——注册表 bean 存在、{@code orion.event.allowed-packages}
 * 绑定生效、{@code orion.event.scan-packages} 下的 {@link RegisteredEvent} 事件被扫描注册。
 */
@DisplayName("starter-core EventTypeRegistry 装配")
class EventTypeRegistryConfigTest {

    @RegisteredEvent(type = "starter.sample.created", version = 2)
    static class StarterSampleEvent {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(OrionAutoConfig.class));

    @Test
    @DisplayName("默认装配 EventTypeRegistry bean")
    void registersEventTypeRegistryBean() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(EventTypeRegistry.class);
        });
    }

    @Test
    @DisplayName("allowed-packages 绑定生效：非白名单 FQCN 被拒")
    void boundAllowedPackagesRejectNonWhitelistedFqcn() {
        runner.withPropertyValues("orion.event.allowed-packages=com.acme.allowed")
                .run(context -> {
                    EventTypeRegistry registry = context.getBean(EventTypeRegistry.class);
                    assertThatThrownBy(() -> registry.resolve("java.lang.String", 1))
                            .isInstanceOf(IllegalArgumentException.class)
                            .hasMessageContaining("白名单");
                });
    }

    @Test
    @DisplayName("scan-packages 下的 @RegisteredEvent 事件被扫描注册")
    void scansAndRegistersAnnotatedEvent() {
        runner.withPropertyValues("orion.event.scan-packages=com.orion.starter.autoconfigure")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    EventTypeRegistry registry = context.getBean(EventTypeRegistry.class);
                    assertThat(registry.resolve("starter.sample.created", 2)).isEqualTo(StarterSampleEvent.class);
                });
    }
}
