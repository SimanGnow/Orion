package com.orion.starter.autoconfigure;

import com.orion.event.core.domain.DomainEventHandler;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.domain.EventHandlerInvoker;
import com.orion.event.core.metadata.MetadataResolver;
import com.orion.spring.event.domain.DomainProjectionRegistrar;
import com.orion.spring.event.projection.InTransactionProjectionDispatcher;
import com.orion.spring.event.receive.EventTopicRegistry;
import com.orion.starter.properties.TopicRegistryProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;

import java.util.List;

/**
 * P1-7: starter-core 的核心事件装配——<b>不含任何 JPA/Outbox/Redis 绑定 bean</b>，
 * 业务方仅引入 starter-core 即可在无 MySQL/Redis 下启动（inmemory 派发）。
 * <p>合并自原 {@code EventHandlerConfig}（domain 部分）+ {@code DomainEventAutoConfig}（core 部分）。
 * 集成事件消费侧（{@code integrationEventHandlerInvoker} 等需 {@code ReceivedEventRepository}）迁至 starter-jpa。</p>
 */
@Slf4j
@EnableConfigurationProperties(TopicRegistryProperties.class)
public class CoreEventConfig {

    @Bean
    @ConditionalOnMissingBean
    public EventHandlerRegistry eventHandlerRegistry() {
        return new EventHandlerRegistry();
    }

    @Bean
    @ConditionalOnMissingBean(EventHandlerInvoker.class)
    @ConditionalOnProperty(prefix = "orion.event.bus", name = "enabled", havingValue = "true", matchIfMissing = true)
    public EventHandlerInvoker eventHandlerInvoker(EventHandlerRegistry registry) {
        log.info("Configuring event handling component");
        return new EventHandlerInvoker(registry);
    }

    @Bean
    @ConditionalOnMissingBean
    public EventTopicRegistry topicRegistry(TopicRegistryProperties properties,
                                       ApplicationContext applicationContext) {
        return new EventTopicRegistry(properties.getScanPackages(), properties.getTopics(), applicationContext);
    }

    /**
     * P3-2a：{@link MetadataResolver} bean 注册。纯 Java、无状态、可单例。
     *
     * <p>把 {@link com.orion.api.annotation.Published} + {@link com.orion.event.core.registry.RegisteredEvent}
     * + 事件 payload 派生字段（{@code arId}/{@code eventId}）解析为
     * {@link com.orion.api.event.MessageHeaders}。业务方自定义 {@link MetadataResolver} 时本 bean 退让
     * （{@code @ConditionalOnMissingBean}）。
     */
    @Bean
    @ConditionalOnMissingBean(MetadataResolver.class)
    public MetadataResolver metadataResolver() {
        return new MetadataResolver();
    }

    @Bean
    @ConditionalOnMissingBean
    public InTransactionProjectionDispatcher inTransactionProjectionDispatcher() {
        // C2: 同事务投影派发器（独立注册表，承载 IN_TRANSACTION 投影；DefaultDomainEventCollector.beforeCommit 调用）
        return new InTransactionProjectionDispatcher();
    }

    @Bean
    @ConditionalOnMissingBean
    public DomainProjectionRegistrar domainProjectionRegistrar(EventHandlerInvoker eventHandlerInvoker,
                                                               InTransactionProjectionDispatcher inTransactionDispatcher,
                                                               ApplicationContext applicationContext) {
        DomainProjectionRegistrar registrar = new DomainProjectionRegistrar(eventHandlerInvoker, inTransactionDispatcher);
        registrar.setApplicationContext(applicationContext);
        return registrar;
    }

    @Bean
    @ConditionalOnMissingBean
    public EventHandlerRegistrar eventHandlerRegistrar(
            List<DomainEventHandler<?>> eventHandlers,
            EventHandlerInvoker eventHandlerInvoker) {
        return new EventHandlerRegistrar(eventHandlers, eventHandlerInvoker);
    }

    @Slf4j
    public static class EventHandlerRegistrar implements SmartInitializingSingleton {
        private final List<DomainEventHandler<?>> eventHandlers;
        private final EventHandlerInvoker eventHandlerInvoker;
        public EventHandlerRegistrar(List<DomainEventHandler<?>> eventHandlers,
                                     EventHandlerInvoker eventHandlerInvoker) {
            this.eventHandlers = eventHandlers;
            this.eventHandlerInvoker = eventHandlerInvoker;
        }

        @Override
        public void afterSingletonsInstantiated() {
            eventHandlers.forEach(eventHandlerInvoker::registerHandler);
        }
    }
}
