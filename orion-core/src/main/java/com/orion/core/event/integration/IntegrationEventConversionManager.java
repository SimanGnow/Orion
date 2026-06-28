package com.orion.core.event.integration;

import com.orion.core.event.DomainEvent;
import com.orion.core.event.integration.IntegrationEventConverter;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.core.kit.ClassKit;
import lombok.extern.slf4j.Slf4j;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 集成事件转换管理器
 * 负责管理领域事件到集成事件的转换器
 *
 * <p><b>已废弃（P3-1a-3 / ADR-0002 §2.6）</b>：随 {@link IntegrationEventConverter} 一并废弃。
 * 类型层级合并后（ADR-0004），领域事件与集成事件在 api 接口层已收敛为父子关系，转换器原职责
 * 「跨类型转换」语义弱化——阶段三 {@code ExternalContractFilter} 降为可选，仅在外部 schema ≠
 * 内部 schema 时插入，且将基于 schema 映射而非 converter 接口实现。
 *
 * <p><b>现状</b>：本仓 0 实现（无 {@code extends IntegrationEventConversionManager} 或
 * {@code implements IntegrationEventConverter}）。{@code CoreEventConfig} 装配保留以维持
 * 兼容期一个大版本；外部下游若有实现，迁移到 P3-3 统一发布模型后随 {@code ExternalContractFilter}
 * 重新评估。
 *
 * @deprecated P3-1a-3 起废弃；阶段三 {@code ExternalContractFilter} 落地后随版本删除。
 */
@Deprecated
@Slf4j
public class IntegrationEventConversionManager {

    public IntegrationEventConversionManager(Collection<IntegrationEventConverter<?, ?>> converters) {
        this.converters = converters;
    }

    private final Collection<IntegrationEventConverter<?, ?>> converters;
    private final Map<Class<?>, IntegrationEventConverter<?, ?>> converterMap = new ConcurrentHashMap<>();
    private final Set<Class<?>> supportedDomainEvents = new HashSet<>();

    /**
     * 注册转换器
     * 
     * @param converter 转换器实例
     */
    public void registerConverter(IntegrationEventConverter<?, ?> converter) {

        Class<?> domainEventClass = ClassKit.resolveGenericTypeClass(converter, 0, IntegrationEventConverter.class);
        Class<?> integrationEventClass = ClassKit.resolveGenericTypeClass(converter, 1, IntegrationEventConverter.class);
        
        if (domainEventClass == null) {
            throw new IllegalArgumentException("Cannot resolve domain event type from converter: " + converter.getClass().getName());
        }
        
        if (integrationEventClass == null) {
            throw new IllegalArgumentException("Cannot resolve integration event type from converter: " + converter.getClass().getName());
        }
        
        converterMap.put(domainEventClass, converter);
        supportedDomainEvents.add(domainEventClass);
    }

    /**
     * 初始化：注册构造时传入的所有转换器。
     * <p>
     * 不使用 {@code @PostConstruct}——由调用方（orion-spring AutoConfiguration）
     * 在注册为 Bean 后显式调用。
     */
    public void init() {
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
    public <D extends DomainEvent, I extends IntegrationEvent> IntegrationEventConverter<D, I> getConverter(Class<?> domainEventClass) {
        return (IntegrationEventConverter<D, I>) converterMap.get(domainEventClass);
    }

    /**
     * 获取转换器
     *
     * @param domainEvent 领域事件实例
     * @return 转换器，如果不存在返回null
     */
    @SuppressWarnings("unchecked")
    public <D extends DomainEvent, I extends IntegrationEvent> IntegrationEventConverter<D, I> getConverter(DomainEvent domainEvent) {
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

        IntegrationEventConverter<DomainEvent, I> converter = getConverter(domainEvent);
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