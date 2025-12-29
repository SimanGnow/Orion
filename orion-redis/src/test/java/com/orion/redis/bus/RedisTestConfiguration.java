package com.orion.redis.bus;

import com.orion.redis.config.OrionRedisAutoConfig;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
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
    // 测试配置类，用于集成测试
}
