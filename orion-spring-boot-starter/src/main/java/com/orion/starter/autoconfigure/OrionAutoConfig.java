package com.orion.starter.autoconfigure;

import com.orion.spring.scan.OrionHandlerBeanDefinitionRegistrar;
import com.orion.starter.properties.OrionProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.annotation.EnableTransactionManagement;

@Slf4j
@AutoConfiguration
@EnableTransactionManagement
@EnableConfigurationProperties(OrionProperties.class)
@Import(OrionHandlerBeanDefinitionRegistrar.class)
@ImportAutoConfiguration({
        MediatorAutoConfig.class,
        DomainEventAutoConfig.class,
        EventHandlerConfig.class,
        EventBusConfig.class
})
public class OrionAutoConfig {

    static {
        log.info("Initializing Orion DDD Framework AutoConfiguration");
    }
}