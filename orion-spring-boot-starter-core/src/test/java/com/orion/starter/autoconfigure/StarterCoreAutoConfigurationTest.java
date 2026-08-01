package com.orion.starter.autoconfigure;

import com.orion.api.annotation.QueryHandler;
import com.orion.api.command.Query;
import com.orion.api.command.Request;
import com.orion.api.event.DomainEvent;
import com.orion.api.event.EventProcessingMode;
import com.orion.api.event.data.DomainEventData;
import com.orion.api.filter.Exchange;
import com.orion.api.filter.ExchangeType;
import com.orion.api.filter.Filter;
import com.orion.api.filter.FilterChain;
import com.orion.api.filter.FilterType;
import com.orion.core.application.RequestHandler;
import com.orion.core.application.mediator.IMediator;
import com.orion.core.application.mediator.impl.PipelineBehaviorRegistry;
import com.orion.event.bus.DomainEventBus;
import com.orion.event.bus.EventBus;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.domain.EventHandlerInvoker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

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
            assertThat(context).hasSingleBean(EventHandlerRegistry.class);
            assertThat(context).hasSingleBean(EventHandlerInvoker.class);
            // 核心不带持久化：以下 JPA/Outbox bean 不应存在
            assertThat(context).doesNotHaveBean("eventPublisherListener");
            assertThat(context).doesNotHaveBean("domainEventCollector");
            assertThat(context).doesNotHaveBean("domainEventBatchProcessor");
            assertThat(context).doesNotHaveBean("integrationEventHandlerInvoker");
        });
    }

    @Test
    @DisplayName("自动收集用户 Filter bean 到 Mediator 注册器")
    void filterBeansRegistered() {
        runner.withUserConfiguration(UserFilterConfig.class).run(context -> {
            assertThat(context).hasNotFailed();
            PipelineBehaviorRegistry registry = context.getBean(PipelineBehaviorRegistry.class);
            assertThat(registry.size()).isEqualTo(1);
            assertThat(registry.getFilters(ExchangeType.COMMAND)).hasSize(1);
            assertThat(registry.getFilters(ExchangeType.QUERY)).hasSize(1);
        });
    }

    @Test
    @DisplayName("仅命令 Filter bean 不进入事件 Filter 链")
    void commandOnlyFilterBeanSkippedByEventChain() {
        runner.withUserConfiguration(CommandOnlyStarterFilterConfig.class).run(context -> {
            assertThat(context).hasNotFailed();

            CommandOnlyStarterFilter filter = context.getBean(CommandOnlyStarterFilter.class);
            PipelineBehaviorRegistry registry = context.getBean(PipelineBehaviorRegistry.class);
            assertThat(registry.getFilters(ExchangeType.COMMAND).stream()
                    .anyMatch(candidate -> candidate == (Object) filter)).isTrue();
            assertThat(registry.getFilters(ExchangeType.EVENT).stream()
                    .noneMatch(candidate -> candidate == (Object) filter)).isTrue();

            context.getBean(DomainEventBus.class)
                    .publish(EventProcessingMode.SYNC, domainEventData(new StarterDomainEvent("command-only")));

            assertThat(filter.invoked()).isZero();
        });
    }

    @Test
    @DisplayName("QueryHandler 可被扫描并通过 Mediator 派发")
    void queryHandlersScannedAndDispatched() {
        runner.withPropertyValues("orion.handler.scan-packages=com.orion.starter.autoconfigure")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(StarterTestQueryHandler.class);
                    String result = context.getBean(IMediator.class).send(new StarterTestQuery("orion"));
                    assertThat(result).isEqualTo("hello orion");
                });
    }

    @Configuration(proxyBeanMethods = false)
    static class UserFilterConfig {
        @Bean
        Filter<Exchange<Request>> testFilter() {
            return new Filter<>() {
                @Override
                public void filter(Exchange<Request> exchange,
                                   FilterChain<Exchange<Request>> next) throws Exception {
                    next.next(exchange);
                }
            };
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class CommandOnlyStarterFilterConfig {
        @Bean
        CommandOnlyStarterFilter commandOnlyStarterFilter() {
            return new CommandOnlyStarterFilter();
        }
    }

    @FilterType(ExchangeType.COMMAND)
    static final class CommandOnlyStarterFilter implements Filter<Exchange<Request>> {
        private final AtomicInteger invoked = new AtomicInteger();

        @Override
        public void filter(Exchange<Request> exchange, FilterChain<Exchange<Request>> next) throws Exception {
            invoked.incrementAndGet();
            next.next(exchange);
        }

        int invoked() {
            return invoked.get();
        }
    }

    private static DomainEventData<StarterDomainEvent> domainEventData(StarterDomainEvent event) {
        return new DomainEventData<>() {
            @Override
            public String getArId() {
                return event.getArId();
            }

            @Override
            public String getEventId() {
                return event.getId();
            }

            @Override
            public StarterDomainEvent getPayload() {
                return event;
            }

            @Override
            public Instant getTimestamp() {
                return event.raisedAt();
            }
        };
    }

    record StarterDomainEvent(String value, Instant raisedAt) implements DomainEvent {
        StarterDomainEvent(String value) {
            this(value, Instant.now());
        }

        @Override
        public String getId() {
            return "starter-" + value;
        }

        @Override
        public Instant getRaisedAt() {
            return raisedAt;
        }

        @Override
        public String getArId() {
            return "ar-" + value;
        }

        @Override
        public Long getVersion() {
            return 1L;
        }
    }
}

record StarterTestQuery(String name) implements Query<String> {
}

@QueryHandler
class StarterTestQueryHandler implements RequestHandler<StarterTestQuery, String> {
    @Override
    public String exec(StarterTestQuery request) {
        return "hello " + request.name();
    }
}
