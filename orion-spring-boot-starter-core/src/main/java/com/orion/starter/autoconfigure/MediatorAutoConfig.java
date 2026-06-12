package com.orion.starter.autoconfigure;

import com.orion.api.filter.Exchange;
import com.orion.api.filter.Filter;
import com.orion.core.application.mediator.IMediator;
import com.orion.core.application.mediator.impl.PipelineBehaviorRegistry;
import com.orion.core.application.mediator.impl.HandlerRegistry;
import com.orion.core.application.mediator.impl.Mediator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;

/**
 * Mediator 自动配置
 *
 * @author siman
 * @since 2024/6/1
 */
@AutoConfiguration
public class MediatorAutoConfig {

    @Bean
    @ConditionalOnMissingBean
    public HandlerRegistry handlerRegistry(ApplicationContext applicationContext) {
        return new HandlerRegistry(applicationContext);
    }

    @Bean
    @ConditionalOnMissingBean
    public PipelineBehaviorRegistry pipelineBehaviorRegistry(ObjectProvider<Filter<? extends Exchange<?>>> filters) {
        PipelineBehaviorRegistry registry = new PipelineBehaviorRegistry();
        filters.orderedStream().forEach(registry::addFilter);
        return registry;
    }

    @Bean
    @ConditionalOnMissingBean
    public IMediator mediator(HandlerRegistry handlerRegistry, PipelineBehaviorRegistry behaviorRegistry) {
        return new Mediator(handlerRegistry, behaviorRegistry);
    }
}
