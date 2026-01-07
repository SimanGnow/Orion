package com.orion.core.application.mediator.impl;

import com.orion.core.application.RequestHandler;
import com.orion.core.application.annotation.CommandHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationContext;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.HashMap;
import java.util.Map;

/**
 * 处理器注册器
 *
 * @author simanOne
 * @since 2024/6/15
 */
@Slf4j
public class HandlerRegistry {
    
    private final Map<Class<?>, RequestHandler<?, ?>> handlerMap = new HashMap<>();
    
    public HandlerRegistry(ApplicationContext applicationContext) {
        discoverHandlers(applicationContext);
    }
    
    private void discoverHandlers(ApplicationContext applicationContext) {
        Map<String, RequestHandler> handlers = applicationContext.getBeansOfType(RequestHandler.class);
        
        for (RequestHandler handler : handlers.values()) {
            Class<?> handlerClass = handler.getClass();
            
            if (handlerClass.isAnnotationPresent(CommandHandler.class)) {
                registerHandler(handler, handlerClass);
            } else {
                log.warn("Handler {} is not annotated with @CommandHandler or @QueryHandler", handlerClass.getName());
            }
        }
        
        log.info("Discovered {} handlers: {} commands",
                handlerMap.size(),
                handlerMap.values().stream().filter(h -> h.getClass().isAnnotationPresent(CommandHandler.class)).count());
    }
    
    @SuppressWarnings("unchecked")
    private void registerHandler(RequestHandler handler, Class<?> handlerClass) {
        try {
            Class<?> requestType = getRequestType(handlerClass);
            handlerMap.put(requestType, handler);
            String handlerType = handlerClass.isAnnotationPresent(CommandHandler.class) ? "command" : "query";
            log.debug("Registered {} handler {} for request type {}", handlerType, handlerClass.getSimpleName(), requestType.getSimpleName());
        } catch (Exception e) {
            String handlerType = handlerClass.isAnnotationPresent(CommandHandler.class) ? "command" : "query";
            log.error("Failed to register {} handler: {}", handlerType, handlerClass.getName(), e);
        }
    }
    
    private Class<?> getRequestType(Class<?> handlerClass) {
        Type[] interfaces = handlerClass.getGenericInterfaces();
        
        for (Type interfaceType : interfaces) {
            if (interfaceType instanceof java.lang.reflect.ParameterizedType) {
                ParameterizedType parameterizedType = (ParameterizedType) interfaceType;
                if (parameterizedType.getRawType().equals(RequestHandler.class)) {
                    return (Class<?>) parameterizedType.getActualTypeArguments()[0];
                }
            }
        }
        
        throw new IllegalArgumentException("Handler " + handlerClass.getName() + " does not implement RequestHandler interface");
    }
    
    public RequestHandler<?, ?> getHandler(Class<?> requestType) {
        return handlerMap.get(requestType);
    }
}