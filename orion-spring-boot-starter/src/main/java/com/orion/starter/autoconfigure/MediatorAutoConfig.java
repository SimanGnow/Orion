package com.orion.starter.autoconfigure;

import com.orion.core.application.mediator.IMediator;
import com.orion.core.application.mediator.PipelineBehavior;
import com.orion.core.application.mediator.impl.HandlerRegistry;
import com.orion.core.application.mediator.impl.Mediator;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;

import java.util.List;

/**
 * Aurora DDD CQRS Mediator AutoConfiguration
 * 
 * Provides automatic configuration for:
 * - HandlerRegistry for command/query handler discovery
 * - IMediator for command/query dispatching
 * - Validator for request validation
 * 
 * @author siman
 * @since 2023/6/1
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
    public IMediator mediator(HandlerRegistry handlerRegistry, List<PipelineBehavior<?, ?>> pipelineBehaviors) {
        return new Mediator(handlerRegistry, pipelineBehaviors);
    }
}