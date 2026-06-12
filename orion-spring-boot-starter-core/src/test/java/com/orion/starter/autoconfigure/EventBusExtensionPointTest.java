package com.orion.starter.autoconfigure;

import com.orion.eventbus.inmemory.InMemoryEventBus;
import com.orion.eventbus.inmemory.NoOpIntegrationEventBus;
import com.orion.eventbus.inmemory.SimpleEventBusManager;
import com.orion.event.core.domain.EventHandlerInvoker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P2-3：event-core 总线各级扩展入口边界守卫。
 *
 * <p>P2-3 起默认 {@link SimpleEventBusManager} 改为组合 event-core 新端口，
 * 因此业务方可替换顶层 EventBus，也可单独替换 DomainEventBus / IntegrationEventBus。</p>
 */
@DisplayName("P2-3：event-core 总线扩展入口守卫")
class EventBusExtensionPointTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(EventHandlerInvoker.class, EventHandlerInvoker::new);

    // ── 顶层级：替换顶层 EventBus ──────────────────────────────

    @Test
    @DisplayName("无用户 bean：默认 SimpleEventBusManager / NoOpIntegrationEventBus 正常装配")
    void defaultsCreatedWhenNoUserBean() {
        runner.withUserConfiguration(EventBusConfig.class).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx).hasSingleBean(SimpleEventBusManager.class);
            assertThat(ctx).hasSingleBean(NoOpIntegrationEventBus.class);
        });
    }

    @Test
    @DisplayName("用户提供新顶层 EventBus + IntegrationEventBus：默认实现 back off")
    void userTopLevelEventBusBacksOffDefaults() {
        runner.withUserConfiguration(UserTopLevelBus.class, EventBusConfig.class).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx.getBeanNamesForType(SimpleEventBusManager.class)).isEmpty();
            assertThat(ctx.getBeanNamesForType(NoOpIntegrationEventBus.class)).isEmpty();
            assertThat(ctx.getBeansOfType(com.orion.event.bus.EventBus.class))
                    .containsOnlyKeys("userEventBus");
        });
    }

    // ── Channel 级：P2-3 支持单独替换 channel ───────────────────

    @Test
    @DisplayName("只提供新 DomainEventBus → 默认 domain bus back off，顶层组合使用用户 channel")
    void channelLevelDomainBusSupported() {
        runner.withUserConfiguration(UserNewDomainBusOnly.class, EventBusConfig.class).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx).hasSingleBean(SimpleEventBusManager.class);
            assertThat(ctx.getBeansOfType(InMemoryEventBus.class)).isEmpty();
            assertThat(ctx.getBeansOfType(com.orion.event.bus.DomainEventBus.class))
                    .containsKey("userDomainBus");
            assertThat(ctx.getBean(SimpleEventBusManager.class).domain())
                    .isSameAs(ctx.getBean("userDomainBus"));
        });
    }

    @Test
    @DisplayName("只提供新 IntegrationEventBus → NoOp back off，顶层组合使用用户 channel")
    void channelLevelIntegrationBusSupported() {
        runner.withUserConfiguration(UserNewIntegrationBusOnly.class, EventBusConfig.class).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx.getBeanNamesForType(NoOpIntegrationEventBus.class)).isEmpty();
            assertThat(ctx).hasSingleBean(SimpleEventBusManager.class);
            assertThat(ctx.getBean(SimpleEventBusManager.class).integration())
                    .isSameAs(ctx.getBean("userIntegrationBus"));
        });
    }

    @Test
    @DisplayName("只提供新顶层 EventBus（不含 channel）→ 默认 channel bean 仍创建")
    void topLevelBusOnlyDefaultsChannelsCreated() {
        runner.withUserConfiguration(UserTopLevelBusOnly.class, EventBusConfig.class).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            // 顶层 EventBus 条件触发 → 顶层组合 back off
            assertThat(ctx.getBeanNamesForType(SimpleEventBusManager.class)).isEmpty();
            // 用户未提供 IntegrationEventBus → NoOp 作为 fallback 仍创建
            assertThat(ctx).hasSingleBean(NoOpIntegrationEventBus.class);
            // 仅用户顶层 bean 存在
            assertThat(ctx.getBeansOfType(com.orion.event.bus.EventBus.class))
                    .containsOnlyKeys("userTopLevelBusOnly");
        });
    }

    // ── 用户配置 fixture ───────────────────────────────────────

    @Configuration(proxyBeanMethods = false)
    static class UserTopLevelBus {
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

    @Configuration(proxyBeanMethods = false)
    static class UserNewDomainBusOnly {
        @Bean
        com.orion.event.bus.DomainEventBus userDomainBus() {
            return (mode, events) -> { /* 用户自定义领域派发 */ };
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class UserNewIntegrationBusOnly {
        @Bean
        com.orion.event.bus.IntegrationEventBus userIntegrationBus() {
            return event -> CompletableFuture.completedFuture(event.getEventId());
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class UserTopLevelBusOnly {
        @Bean
        com.orion.event.bus.EventBus userTopLevelBusOnly() {
            return new com.orion.event.bus.EventBus() {
                @Override public com.orion.event.bus.DomainEventBus domain() { return null; }
                @Override public com.orion.event.bus.IntegrationEventBus integration() { return null; }
            };
        }
    }
}
