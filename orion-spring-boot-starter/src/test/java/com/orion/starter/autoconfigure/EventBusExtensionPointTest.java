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
 * P1-4 review followup：event-core 总线各级扩展入口边界守卫。
 *
 * <h3>P1-4 支持的扩展面</h3>
 * <p>仅支持替换<strong>顶层</strong> {@code com.orion.event.bus.EventBus}。
 * 替换单独的 channel bean（DomainEventBus / IntegrationEventBus）需要反转
 * shim extends 链（new extends old），属 P2 架构变更。</p>
 *
 * <h3>为什么 channel 级替换会失败</h3>
 * <p>旧 shim {@code extends} 新类型（old &lt;: new），所以新类型<strong>不</strong>是旧类型。
 * {@code eventBus()} 构造 {@link SimpleEventBusManager} 需要旧 channel 类型参数，
 * 用户只提供新 channel bean 时下转型 CCE → context 启动失败。</p>
 */
@DisplayName("P1-4 review followup：event-core 总线扩展入口守卫")
class EventBusExtensionPointTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(EventHandlerInvoker.class, EventHandlerInvoker::new);

    // ── 顶层级：替换顶层 EventBus（P1-4 支持）──────────────────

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

    // ── Channel 级：P1-4 不支持单独替换 channel（P2 边界）──────

    @Test
    @DisplayName("P1-4 边界：只提供新 DomainEventBus → 默认不 back off（需 P2 反转 extends）")
    void channelLevelDomainBusNotSupported() {
        runner.withUserConfiguration(UserNewDomainBusOnly.class, EventBusConfig.class).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            // 条件检查顶层 EventBus → 用户没提供 → 默认 bean 穿透
            assertThat(ctx).hasSingleBean(SimpleEventBusManager.class);
            // 用户的新 DomainEventBus 也存在（但没被默认组合使用）
            assertThat(ctx.getBeansOfType(com.orion.event.bus.DomainEventBus.class))
                    .containsKey("userDomainBus");
        });
    }

    @Test
    @DisplayName("P1-4 边界：只提供新 IntegrationEventBus → context 启动失败（需 P2 反转 extends）")
    void channelLevelIntegrationBusContextFails() {
        runner.withUserConfiguration(UserNewIntegrationBusOnly.class, EventBusConfig.class).run(ctx -> {
            // NoOp back off 成功，但 eventBus() 下转型新 IntegrationEventBus → 旧类型 CCE
            assertThat(ctx).hasFailed();
        });
    }

    @Test
    @DisplayName("P1-4 边界：只提供新顶层 EventBus（不含 channel）→ 默认 channel bean 仍创建")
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
