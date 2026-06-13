package com.orion.starter.autoconfigure;

import com.orion.event.core.registry.DefaultEventTypeRegistry;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.starter.properties.OrionEventProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;

/**
 * P2-4：{@link EventTypeRegistry} 的 Spring 装配（starter-core）。
 *
 * <p>{@code orion-event-core} 只放纯 Java 接口/默认实现/注解（ArchUnit 验证其不依赖 Spring）；
 * 注册表 bean 与注解扫描器集中在 starter-core，对齐 §8 决策 #6。</p>
 */
@Slf4j
@EnableConfigurationProperties(OrionEventProperties.class)
public class EventTypeRegistryConfig {

    @Bean
    @ConditionalOnMissingBean
    public EventTypeRegistry eventTypeRegistry(OrionEventProperties properties) {
        log.info("配置 EventTypeRegistry（allowed-packages={}）", properties.getAllowedPackages());
        return new DefaultEventTypeRegistry(properties.getAllowedPackages());
    }

    @Bean
    @ConditionalOnMissingBean
    public RegisteredEventRegistrar registeredEventRegistrar(EventTypeRegistry eventTypeRegistry,
                                                             OrionEventProperties properties,
                                                             ApplicationContext applicationContext) {
        return new RegisteredEventRegistrar(eventTypeRegistry, properties.getScanPackages(), applicationContext);
    }
}
