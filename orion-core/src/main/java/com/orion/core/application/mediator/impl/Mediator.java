package com.orion.core.application.mediator.impl;

import com.orion.core.application.Request;
import com.orion.core.application.RequestHandler;
import com.orion.core.application.mediator.IMediator;
import com.orion.core.application.mediator.PipelineBehavior;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 中介者实现类
 *
 * @author simanOne
 * @since 2024/6/15
 */
@Slf4j
public class Mediator implements IMediator {

    private final HandlerRegistry handlerRegistry;
    private final List<PipelineBehavior<?, ?>> pipelineBehaviors;

    public Mediator(HandlerRegistry handlerRegistry, PipelineBehaviorRegistry behaviorRegistry) {
        this.handlerRegistry = handlerRegistry;
        this.pipelineBehaviors = behaviorRegistry.getBehaviors();
        log.debug("Mediator initialized with {} pipeline behavior(s)", pipelineBehaviors.size());
    }
    
    private final Map<Class<?>, RequestHandler<?, ?>> handlerCache = new ConcurrentHashMap<>();
    
    @Override
    @SuppressWarnings("unchecked")
    public <T> T send(Request request) {
        log.debug("Sending request: {}", request.getClass().getSimpleName());
        
        try {
            RequestHandler<Request, T> handler = (RequestHandler<Request, T>) getHandler(request.getClass());
            
            if (pipelineBehaviors.isEmpty()) {
                return handler.exec(request);
            }
            
            return executeWithPipeline(request, handler);
            
        } catch (Exception e) {
            log.error("Error processing request: {}", request.getClass().getSimpleName(), e);
            throw new RuntimeException("Failed to process request", e);
        }
    }
    
    @SuppressWarnings("unchecked")
    private <T> T executeWithPipeline(Request request, RequestHandler<Request, T> handler) {
        PipelineBehavior.Next<Request, T> next = handler::exec;
        
        for (int i = pipelineBehaviors.size() - 1; i >= 0; i--) {
            PipelineBehavior<Request, Object> behavior = (PipelineBehavior<Request, Object>) pipelineBehaviors.get(i);
            PipelineBehavior.Next<Request, T> currentNext = next;
            next = req -> (T) behavior.handle(req, currentNext::invoke);
        }
        
        return next.invoke(request);
    }
    
    private RequestHandler<?, ?> getHandler(Class<?> requestType) {
        return handlerCache.computeIfAbsent(requestType, type -> {
            RequestHandler<?, ?> handler = handlerRegistry.getHandler(type);
            if (handler == null) {
                throw new IllegalArgumentException("No handler found for request type: " + type.getName());
            }
            return handler;
        });
    }
}