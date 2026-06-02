package com.orion.starter.autoconfigure;

import com.orion.infrastructure.event.bus.NoOpIntegrationEventBus;
import com.orion.infrastructure.event.bus.SimpleEventBusManager;
import com.orion.infrastructure.event.domain.EventHandlerInvoker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P1-4 review followup（P2）：`com.orion.event.bus.*` 作为可用 Spring 扩展入口的 back-off 守卫。
 *
 * <p>默认实现 implements `core.event.bus.*` shim（shim extends event-core），保证「旧 bean 注入新类型」；
 * 本测试守护反向：业务方**只**提供新 `com.orion.event.bus.*` bean 时，starter 的默认 bean 必须
 * 正确 back off（条件同时检查新旧类型），否则会出现重复 bean 或用户配置被静默忽略。</p>
 */
@DisplayName("P1-4 review followup：event-core 总线扩展入口 back-off 守卫")
class EventBusExtensionPointTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(EventHandlerInvoker.class, EventHandlerInvoker::new);

    @Test
    @DisplayName("无用户 bean：默认 SimpleEventBusManager / NoOpIntegrationEventBus 正常装配")
    void defaultsCreatedWhenNoUserBean() {
        runner.withUserConfiguration(EventBusConfig.class).run(ctx -> {
            assertThat(ctx).hasSingleBean(SimpleEventBusManager.class);
            assertThat(ctx).hasSingleBean(NoOpIntegrationEventBus.class);
        });
    }

    @Test
    @DisplayName("用户提供新 com.orion.event.bus.EventBus + IntegrationEventBus：默认实现 back off")
    void userNewBusBeansBackOffDefaults() {
        runner.withUserConfiguration(UserNewBuses.class, EventBusConfig.class).run(ctx -> {
            // 默认实现 back off
            assertThat(ctx.getBeanNamesForType(SimpleEventBusManager.class)).isEmpty();
            assertThat(ctx.getBeanNamesForType(NoOpIntegrationEventBus.class)).isEmpty();
            // 仅用户 bean 存在
            assertThat(ctx.getBeansOfType(com.orion.event.bus.EventBus.class)).containsOnlyKeys("userEventBus");
            assertThat(ctx.getBeansOfType(com.orion.event.bus.IntegrationEventBus.class)).containsOnlyKeys("userIntegrationBus");
        });
    }

    @Configuration(proxyBeanMethods = false)
    static class UserNewBuses {
        @Bean
        com.orion.event.bus.EventBus userEventBus() {
            return new com.orion.event.bus.EventBus() {
                @Override public com.orion.event.bus.DomainEventBus domain() { return null; }
                @Override public com.orion.event.bus.IntegrationEventBus integration() { return null; }
            };
        }

        @Bean
        com.orion.event.bus.IntegrationEventBus userIntegrationBus() {
            return event -> CompletableFuture.completedFuture(event.getEventId());
        }
    }
}
