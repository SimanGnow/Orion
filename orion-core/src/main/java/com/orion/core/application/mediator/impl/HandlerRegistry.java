package com.orion.core.application.mediator.impl;

import com.orion.core.application.RequestHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationContext;

import java.lang.annotation.Annotation;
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
            
            if (isCommandHandler(handlerClass) || isQueryHandler(handlerClass)) {
                registerHandler(handler, handlerClass);
            } else {
                log.warn("Handler {} is not annotated with @CommandHandler/@QueryHandler (old or new path)",
                        handlerClass.getName());
            }
        }

        log.info("Discovered {} handlers: {} commands, {} queries",
                handlerMap.size(),
                handlerMap.values().stream().filter(h -> isCommandHandler(h.getClass())).count(),
                handlerMap.values().stream().filter(h -> isQueryHandler(h.getClass())).count());
    }
    
    @SuppressWarnings("unchecked")
    private void registerHandler(RequestHandler handler, Class<?> handlerClass) {
        try {
            Class<?> requestType = getRequestType(handlerClass);
            handlerMap.put(requestType, handler);
            String handlerType = isCommandHandler(handlerClass) ? "command" : "query";
            log.debug("Registered {} handler {} for request type {}", handlerType, handlerClass.getSimpleName(), requestType.getSimpleName());
        } catch (Exception e) {
            String handlerType = isCommandHandler(handlerClass) ? "command" : "query";
            log.error("Failed to register {} handler: {}", handlerType, handlerClass.getName(), e);
        }
    }
    
    /**
     * P1-2: 同时识别新旧两套 @CommandHandler（兼容期）。
     * P1-9 收口时仅保留 api 路径。
     */
    private static boolean isCommandHandler(Class<?> clazz) {
        return clazz.isAnnotationPresent(com.orion.api.annotation.CommandHandler.class)
                || clazz.isAnnotationPresent(com.orion.core.application.annotation.CommandHandler.class);
    }

    private static boolean isQueryHandler(Class<?> clazz) {
        return clazz.isAnnotationPresent(com.orion.api.annotation.QueryHandler.class)
                || clazz.isAnnotationPresent(com.orion.core.application.annotation.QueryHandler.class);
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
