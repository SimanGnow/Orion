package com.orion.spring.event.domain;

import com.orion.core.event.DomainEvent;
import com.orion.core.event.DomainEventHandler;
import com.orion.core.event.annotation.ProjectionProcess;
import com.orion.core.event.domain.EventHandlerInvoker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * 扫描带有 @DomainProjection 的 Bean，将其 on(Event) 方法注册为领域事件处理器。
 */
@Slf4j
@RequiredArgsConstructor
public class DomainProjectionRegistrar implements SmartInitializingSingleton, ApplicationContextAware {

    private final EventHandlerInvoker eventHandlerInvoker;
    private ApplicationContext applicationContext;

    @Override
    public void setApplicationContext(ApplicationContext applicationContext) throws BeansException {
        this.applicationContext = applicationContext;
    }

    @Override
    public void afterSingletonsInstantiated() {
        String[] beanNames = applicationContext.getBeanNamesForAnnotation(ProjectionProcess.class);
        for (String beanName : beanNames) {
            Object bean = applicationContext.getBean(beanName);

            // 兼容 CGLIB 代理类，使用用户类
            Class<?> userClass = AopUtils.getTargetClass(bean);

            for (Method method : userClass.getDeclaredMethods()) {
                if (!method.getName().equals("on")) continue;
                if (method.getParameterCount() != 1) continue;
                if (!Modifier.isPublic(method.getModifiers())) continue;

                Class<?> paramType = method.getParameterTypes()[0];
                if (!DomainEvent.class.isAssignableFrom(paramType)) continue;

                Method invokable;
                try {
                    invokable = userClass.getMethod(method.getName(), method.getParameterTypes());
                } catch (NoSuchMethodException e) {
                    log.warn("跳过无法访问的方法: {}.{}", userClass.getSimpleName(), method.getName());
                    continue;
                }
                invokable.setAccessible(true);

                // 以显式事件类型注册处理器，避免泛型推断问题
                @SuppressWarnings("unchecked")
                Class<? extends DomainEvent> eventType = (Class<? extends DomainEvent>) paramType;

                DomainEventHandler<DomainEvent> adapter = new DomainEventHandler<>() {
                    @Override
                    public void handle(DomainEvent domainEvent) {
                        try {
                            invokable.invoke(bean, domainEvent);
                        } catch (ReflectiveOperationException ex) {
                            throw new RuntimeException("调用投影方法失败: " + invokable, ex);
                        }
                    }

                    @Override
                    public String toString() {
                        return "OnMethodHandler{" + userClass.getSimpleName() + "::" + invokable.getName() + "(" + eventType.getSimpleName() + ")}";
                    }
                };

                eventHandlerInvoker.registerHandler(eventType, adapter);
                log.info("注册投影方法: {}.{} 事件类型: {}", userClass.getSimpleName(), method.getName(), eventType.getSimpleName());
            }
        }
    }
}

