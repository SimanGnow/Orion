package com.orion.core.application.mediator.impl;

import com.orion.api.command.Command;
import com.orion.api.command.Query;
import com.orion.api.command.Request;
import com.orion.api.filter.Exchange;
import com.orion.api.filter.Filter;
import com.orion.api.filter.FilterChain;
import com.orion.core.application.RequestHandler;
import com.orion.core.application.mediator.IMediator;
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
    private final PipelineBehaviorRegistry filterRegistry;
    private final FilterChainBuilder filterChainBuilder;

    public Mediator(HandlerRegistry handlerRegistry, PipelineBehaviorRegistry behaviorRegistry) {
        this.handlerRegistry = handlerRegistry;
        this.filterRegistry = behaviorRegistry;
        this.filterChainBuilder = new FilterChainBuilder();
        log.debug("Mediator initialized with {} filter(s)", filterRegistry.size());
    }
    
    private final Map<Class<?>, RequestHandler<?, ?>> handlerCache = new ConcurrentHashMap<>();
    
    @Override
    @SuppressWarnings("unchecked")
    public <T> T send(Request request) {
        log.debug("Sending request: {}", request.getClass().getSimpleName());
        
        try {
            RequestHandler<Request, T> handler = (RequestHandler<Request, T>) getHandler(request.getClass());

            return executeWithFilters(request, handler);
            
        } catch (Exception e) {
            log.error("Error processing request: {}", request.getClass().getSimpleName(), e);
            throw new RuntimeException("Failed to process request", e);
        }
    }
    
    @SuppressWarnings("unchecked")
    private <T> T executeWithFilters(Request request, RequestHandler<Request, T> handler) throws Exception {
        Exchange<Request> exchange = createExchange(request);
        List<Filter<Exchange<Request>>> filters = filterRegistry.getFilters(exchange.type());
        FilterChain<Exchange<Request>> terminal = current -> current.setResult(handler.exec(current.request()));

        if (filters.isEmpty()) {
            terminal.next(exchange);
        } else {
            filterChainBuilder.build(filters, terminal).next(exchange);
        }

        return (T) exchange.result();
    }

    private Exchange<Request> createExchange(Request request) {
        if (request instanceof Command<?>) {
            return new CommandExchange(request);
        }
        if (request instanceof Query<?>) {
            return new QueryExchange(request);
        }
        throw new IllegalArgumentException("Unsupported request type: " + request.getClass().getName());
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
