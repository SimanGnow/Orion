package com.orion.starter.autoconfigure;

import com.orion.api.event.IntegrationEvent;
import com.orion.event.core.integration.TopicResolver;
import com.orion.spring.event.integration.TopicRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P3-1b review followup：starter-core 场景下 {@link TopicResolver} 装配边界。
 *
 * <p>验证「业务自定义 {@link TopicResolver} bean 不与 {@link TopicRegistry} 形成多候选」——
 * {@link CoreEventConfig#topicResolver(TopicRegistry)} 用 {@code @ConditionalOnMissingBean(TopicResolver.class)}
 * 让 adapter 退让，避免 {@code ObjectProvider.getIfAvailable()} 抛 {@code NoUniqueBeanDefinitionException}。
 *
 * <p>用 {@link AutoConfigurations#of} 装配 {@link OrionAutoConfig}（非 {@code withUserConfiguration}），
 * 确保 auto-config 排序正确——用户 config 先于 auto-config 处理，{@code @ConditionalOnMissingBean}
 * 才能在 adapter 评估时感知到用户自定义 resolver。
 *
 * <ol>
 *   <li>默认场景：无自定义 resolver → adapter 注册为唯一 {@link TopicResolver}，委托 {@link TopicRegistry}。</li>
 *   <li>自定义场景：业务提供 {@link TopicResolver} bean → adapter back off，只有业务 resolver 作为
 *       {@link TopicResolver} 候选；{@link TopicRegistry} 仍注册（供消费侧注入）。</li>
 * </ol>
 */
@DisplayName("P3-1b review followup: TopicResolver 装配不与 TopicRegistry 多候选冲突")
class TopicResolverWiringTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(OrionAutoConfig.class));

    @Test
    @DisplayName("① 默认：无自定义 resolver → adapter 注册为唯一 TopicResolver，TopicRegistry 仍存在")
    void defaultAdapterRegisteredWhenNoCustomResolver() {
        runner.run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx).hasSingleBean(TopicResolver.class);
            assertThat(ctx).hasSingleBean(TopicRegistry.class);
            // adapter 委托 TopicRegistry（method reference），非 TopicRegistry 自身
            assertThat(ctx.getBean(TopicResolver.class)).isNotInstanceOf(TopicRegistry.class);
        });
    }

    @Test
    @DisplayName("② 自定义 resolver → adapter back off，只有业务 resolver 作为 TopicResolver 候选")
    void customResolverBacksOffAdapter() {
        runner.withUserConfiguration(CustomTopicResolverConfig.class).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx).hasSingleBean(TopicResolver.class);
            assertThat(ctx).hasSingleBean(TopicRegistry.class);
            // 唯一 TopicResolver = 业务自定义
            assertThat(ctx.getBean(TopicResolver.class))
                    .isSameAs(ctx.getBean("customTopicResolver"));
        });
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomTopicResolverConfig {
        @Bean
        TopicResolver customTopicResolver() {
            return new TopicResolver() {
                @Override
                public String resolveTopic(Class<? extends IntegrationEvent> eventClass) {
                    return "custom.override.topic";
                }
            };
        }
    }
}