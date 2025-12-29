package com.orion.starter.autoconfigure;

import com.orion.infrastructure.event.integration.TopicRegistry;
import com.orion.starter.properties.TopicRegistryProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

/**
 * @author siman
 * @since 2023/6/1
 */
@Slf4j
@AutoConfiguration
@ConditionalOnProperty(prefix = "orion", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(TopicRegistryProperties.class)
@Import({
        EventHandlerConfig.class,
        EventBusConfig.class
})
public class DomainEventAutoConfig {
    /**
     * 配置 Topic 注册表
     */
    @Bean
    @ConditionalOnMissingBean
    public TopicRegistry topicRegistry(TopicRegistryProperties properties,
                                       ApplicationContext applicationContext) {
        log.info("Configuring TopicRegistry with scan-packages: {}, manual topics: {}, scan-enabled: {}",
                properties.getScanPackages(), properties.getTopics(), properties.isScanEnabled());

        return new TopicRegistry(
                properties.getScanPackages(),
                properties.getTopics(),
                properties.isScanEnabled(),
                applicationContext
        );
    }
}
