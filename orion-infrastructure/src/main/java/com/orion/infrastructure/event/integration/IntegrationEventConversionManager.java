package com.orion.infrastructure.event.integration;

import com.orion.core.event.DomainEvent;
import com.orion.core.event.DomainEventToIntegrationEventConverter;
import com.orion.core.event.IntegrationEvent;
import com.orion.core.util.ClassUtil;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 集成事件转换管理器
 * 负责管理领域事件到集成事件的转换器
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class IntegrationEventConversionManager {
    private final Collection<DomainEventToIntegrationEventConverter<?, ?>> converters;
    private final Map<Class<?>, DomainEventToIntegrationEventConverter<?, ?>> converterMap = new ConcurrentHashMap<>();
    private final Set<Class<?>> supportedDomainEvents = new HashSet<>();

    /**
     * 注册转换器
     * 
     * @param converter 转换器实例
     */
    public void registerConverter(DomainEventToIntegrationEventConverter<?, ?> converter) {

        Class<?> domainEventClass = ClassUtil.resolveGenericTypeClass(converter, 0, DomainEventToIntegrationEventConverter.class);
        Class<?> integrationEventClass = ClassUtil.resolveGenericTypeClass(converter, 1, DomainEventToIntegrationEventConverter.class);
        
        if (domainEventClass == null) {
            throw new IllegalArgumentException("Cannot resolve domain event type from converter: " + converter.getClass().getName());
        }
        
        if (integrationEventClass == null) {
            throw new IllegalArgumentException("Cannot resolve integration event type from converter: " + converter.getClass().getName());
        }
        
        converterMap.put(domainEventClass, converter);
        supportedDomainEvents.add(domainEventClass);
    }

    @PostConstruct
    public void registerConverters() {
        if (converters == null || converters.isEmpty()) {
            return;
        }
        
        converters.forEach(this::registerConverter);
    }

    /**
     * 获取转换器
     * 
     * @param domainEventClass 领域事件类
     * @return 转换器，如果不存在返回null
     */
    @SuppressWarnings("unchecked")
    public <D extends DomainEvent, I extends IntegrationEvent> DomainEventToIntegrationEventConverter<D, I> getConverter(Class<?> domainEventClass) {
        return (DomainEventToIntegrationEventConverter<D, I>) converterMap.get(domainEventClass);
    }

    /**
     * 获取转换器
     *
     * @param domainEvent 领域事件实例
     * @return 转换器，如果不存在返回null
     */
    @SuppressWarnings("unchecked")
    public <D extends DomainEvent, I extends IntegrationEvent> DomainEventToIntegrationEventConverter<D, I> getConverter(DomainEvent domainEvent) {
        Objects.requireNonNull(domainEvent, "Domain event cannot be null");

        return getConverter(domainEvent.getClass());
    }

    /**
     * 转换领域事件为集成事件
     * 
     * @param domainEvent 领域事件
     * @return 集成事件，如果转换失败返回null
     */
    public <I extends IntegrationEvent> I convert(DomainEvent domainEvent) {
        Objects.requireNonNull(domainEvent, "领域事件不能为空");

        DomainEventToIntegrationEventConverter<DomainEvent, I> converter = getConverter(domainEvent);
        if (converter == null) {
            log.debug("找不到对应的集成事件转换器: {}", domainEvent.getClass().getSimpleName());
            return null;
        }

        try {
            return converter.convert(domainEvent);
        } catch (Exception e) {
            log.error("领域事件[{}]转换为集成事件异常",
                    domainEvent.getClass().getSimpleName(), e);
            throw new RuntimeException("领域事件转换为集成事件异常", e);
        }
    }


    /**
     * 检查是否支持指定的领域事件
     *
     * @param domainEventClass 领域事件类
     * @return 是否支持
     */
    public boolean isSupported(Class<?> domainEventClass) {
        return converterMap.containsKey(domainEventClass) ||
                supportedDomainEvents.stream().anyMatch(clazz -> clazz.isAssignableFrom(domainEventClass));
    }

    /**
     * 检查是否支持指定的领域事件
     *
     * @param domainEvent 领域事件实例
     * @return 是否支持
     */
    public boolean isSupported(DomainEvent domainEvent) {
        return domainEvent != null && isSupported(domainEvent.getClass());
    }

}