package com.orion.starter.autoconfigure;

import com.orion.starter.properties.AuroraProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.annotation.EnableTransactionManagement;

@Slf4j
@AutoConfiguration
@EnableAsync
@EnableScheduling
@EnableTransactionManagement
@EnableConfigurationProperties(AuroraProperties.class)
@ImportAutoConfiguration({
        MediatorAutoConfig.class,
        DomainEventAutoConfig.class
})
public class AuroraAutoConfig {

    static {
        log.info("Initializing Aurora DDD Framework AutoConfiguration");
    }
}
