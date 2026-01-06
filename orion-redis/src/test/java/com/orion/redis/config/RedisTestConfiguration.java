package com.orion.redis.config;

import com.orion.core.event.integration.IntegrationEventConsumer;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * Redis 测试配置类
 *
 * <p>用于集成测试的 Spring Boot 配置。
 * 启用必要的自动配置和导入自定义配置。
 *
 * @author Orion Framework Team
 * @since 1.0.0
 */
@Configuration
@EnableAutoConfiguration
@Import(OrionRedisAutoConfig.class)
public class RedisTestConfiguration {

    /**
     * 提供测试用的 IntegrationEventConsumer Mock 实现
     * 用于满足 RedisStreamListener 的创建条件
     */
    @Bean
    public IntegrationEventConsumer integrationEventConsumer() {
        return eventData -> {
            // Mock 实现，测试时不做实际处理
        };
    }
}
