package com.orion.starter.autoconfigure;

import com.orion.core.event.integration.IntegrationEventConversionManager;
import com.orion.core.event.integration.IntegrationEventConverter;
import com.orion.core.event.integration.IntegrationHandler;
import com.orion.event.core.domain.DomainEventHandler;
import com.orion.event.core.domain.EventHandlerInvoker;
import com.orion.event.core.integration.TopicResolver;
import com.orion.event.core.metadata.MetadataResolver;
import com.orion.spring.event.domain.DomainProjectionRegistrar;
import com.orion.spring.event.projection.InTransactionProjectionDispatcher;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
import com.orion.spring.event.integration.TopicRegistry;
import com.orion.starter.properties.TopicRegistryProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;

import java.util.Collection;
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
    @ConditionalOnMissingBean(com.orion.event.core.domain.EventHandlerInvoker.class)
    @ConditionalOnProperty(prefix = "orion.event.bus", name = "enabled", havingValue = "true", matchIfMissing = true)
    public com.orion.core.event.domain.EventHandlerInvoker eventHandlerInvoker() {
        log.info("Configuring event handling component");
        return new com.orion.core.event.domain.EventHandlerInvoker();
    }

    @Bean
    @ConditionalOnMissingBean
    public TopicRegistry topicRegistry(TopicRegistryProperties properties,
                                       ApplicationContext applicationContext) {
        return new TopicRegistry(properties.getScanPackages(), properties.getTopics(), applicationContext);
    }

    /**
     * P3-1b review followup：把 {@link TopicRegistry#resolveTopic} 暴露为 {@link TopicResolver} bean。
     *
     * <p>{@link TopicRegistry} 本身<b>不</b> {@code implements TopicResolver}，避免 starter-core 场景下
     * 业务方自定义 {@code TopicResolver} bean 时与本 bean 形成多候选（{@code ObjectProvider.getIfAvailable()}
     * 抛 {@code NoUniqueBeanDefinitionException}）。改用本 adapter：业务自定义 resolver 存在时
     * {@code @ConditionalOnMissingBean(TopicResolver.class)} 让 adapter 退让，只有业务 resolver 参与
     * publish 路径；无自定义时 adapter 委托 {@link TopicRegistry#resolveTopic}（{@code @Published.topic}（P3-2a 最高）→
     * api @Subscribe → legacy core @Subscribe → null，类名兜底交 {@code RedisEventBus} 回退 {@code getTopic()}）。
     */
    @Bean
    @ConditionalOnMissingBean(TopicResolver.class)
    public TopicResolver topicResolver(TopicRegistry topicRegistry) {
        return topicRegistry::resolveTopic;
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

    /**
     * 装配 {@link IntegrationEventConversionManager}（P3-1a-3 起 {@code @Deprecated}）。
     *
     * <p><b>保留装配不删</b>（ADR-0002 §2.6 / ADR-0004）：本仓 0 实现，但外部下游可能有
     * {@code implements IntegrationEventConverter} 的业务实现依赖此 bean 注入。删除会破坏
     * 外部装配；保留到阶段三 {@code ExternalContractFilter} 落地后随版本删除（兼容期一个大版本）。
     * 当前 manager.init() 在 0 converter 时为 no-op，无运行期开销。
     */
    @Bean
    @ConditionalOnMissingBean
    @SuppressWarnings("deprecation") // P3-1a-3：IntegrationEventConversionManager 已 @Deprecated，装配保留兼容期
    public IntegrationEventConversionManager integrationEventConversionManager(
            Collection<IntegrationEventConverter<?, ?>> converters) {
        IntegrationEventConversionManager manager = new IntegrationEventConversionManager(converters);
        manager.init();
        return manager;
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

    /**
     * 注册 domain handler 总是执行；集成 handler 仅当上下文存在 {@link IntegrationEventHandlerInvoker}
     * （由 starter-jpa 在有 {@code ReceivedEventRepository} 时提供）时才注册——core-only 场景跳过。
     */
    @Bean
    @ConditionalOnMissingBean
    public EventHandlerRegistrar eventHandlerRegistrar(
            List<DomainEventHandler<?>> eventHandlers,
            EventHandlerInvoker eventHandlerInvoker,
            List<IntegrationHandler<?>> integrationHandlers,
            ObjectProvider<IntegrationEventHandlerInvoker> integrationEventHandlerInvoker) {
        return new EventHandlerRegistrar(eventHandlers, eventHandlerInvoker, integrationHandlers,
                integrationEventHandlerInvoker.getIfAvailable());
    }

    @Slf4j
    public static class EventHandlerRegistrar implements SmartInitializingSingleton {
        private final List<DomainEventHandler<?>> eventHandlers;
        private final EventHandlerInvoker eventHandlerInvoker;
        private final List<IntegrationHandler<?>> integrationHandlers;
        private final IntegrationEventHandlerInvoker integrationEventHandlerInvoker;

        public EventHandlerRegistrar(List<DomainEventHandler<?>> eventHandlers,
                                     EventHandlerInvoker eventHandlerInvoker,
                                     List<IntegrationHandler<?>> integrationHandlers,
                                     IntegrationEventHandlerInvoker integrationEventHandlerInvoker) {
            this.eventHandlers = eventHandlers;
            this.eventHandlerInvoker = eventHandlerInvoker;
            this.integrationHandlers = integrationHandlers;
            this.integrationEventHandlerInvoker = integrationEventHandlerInvoker;
        }

        @Override
        public void afterSingletonsInstantiated() {
            eventHandlers.forEach(eventHandlerInvoker::registerHandler);
            if (integrationEventHandlerInvoker != null) {
                integrationHandlers.forEach(integrationEventHandlerInvoker::registerHandler);
            }
        }
    }
}
