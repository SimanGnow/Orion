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
// ReceivedEventHandlerInvoker 等事务 bean 以具体类被注入与查找；最小上下文（无 Boot AOP 默认）里
// JDK 接口代理会破坏 LOCAL_FIRST 拓扑装配，必须固定类代理。
@EnableTransactionManagement(proxyTargetClass = true)
@EnableConfigurationProperties(OrionProperties.class)
@Import(OrionHandlerBeanDefinitionRegistrar.class)
@ImportAutoConfiguration({
        MediatorAutoConfig.class,
        EventBusConfig.class,
        CoreEventConfig.class,
        EventTypeRegistryConfig.class
})
public class OrionAutoConfig {

    static {
        log.info("Initializing Orion DDD Framework AutoConfiguration");
    }
}