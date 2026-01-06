package com.orion.jpa.config;

import com.orion.core.event.DomainEventCollector;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * JPA 测试配置类
 *
 * <p>用于集成测试的 Spring Boot 配置。
 * 提供必要的 Mock Bean 以满足 JPA 模块的依赖需求。
 *
 * @author Orion Framework Team
 * @since 1.0.0
 */
@Configuration
@EnableAutoConfiguration
@EntityScan(basePackages = "com.orion.jpa.testdomain")
public class JpaTestConfiguration {

    /**
     * 提供测试用的 DomainEventCollector Mock 实现
     * 用于满足 BaseRepositoryFactoryBean 的创建条件
     */
    @Bean
    public DomainEventCollector domainEventCollector() {
        return entity -> {
            // Mock 实现,测试时不做实际处理
        };
    }
}
