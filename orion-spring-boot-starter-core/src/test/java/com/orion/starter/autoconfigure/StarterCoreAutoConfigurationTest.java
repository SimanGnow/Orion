package com.orion.starter.autoconfigure;

import com.orion.core.application.mediator.IMediator;
import com.orion.core.event.domain.EventHandlerInvoker;
import com.orion.event.bus.EventBus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P1-7 starter-core：业务方仅引入 starter-core 时，应在<b>无 MySQL / Redis</b> 下启动，
 * 装配 Mediator + inmemory EventBus + 事件 handler 基础设施；不应出现任何 JPA/Outbox 绑定 bean。
 */
@DisplayName("starter-core 自动配置（无 MySQL/Redis 即起）")
class StarterCoreAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(OrionAutoConfig.class));

    @Test
    @DisplayName("核心 bean 装配，无 outbox/jpa bean")
    void coreBeansPresentNoJpaBeans() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(IMediator.class);
            assertThat(context).hasSingleBean(EventBus.class);
            assertThat(context).hasSingleBean(EventHandlerInvoker.class);
            // 核心不带持久化：以下 JPA/Outbox bean 不应存在
            assertThat(context).doesNotHaveBean("eventPublisherListener");
            assertThat(context).doesNotHaveBean("domainEventCollector");
            assertThat(context).doesNotHaveBean("domainEventBatchProcessor");
            assertThat(context).doesNotHaveBean("integrationEventHandlerInvoker");
        });
    }
}
