package com.orion.eventbus.kafka.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2.1-K5 review critical：{@link KafkaBootstrapHarmonizer} 经真实 {@link SpringApplication} 自动发现测试。
 *
 * <p>验收 leftover#14 闭环要求 harmonizer 必须被 Boot 自动发现（非测试直接 new）--否则生产只设
 * {@code orion.kafka.bootstrap-servers} 时 publisher 仍连 Boot 默认地址，脚枪未消除。本测试起真实
 * {@link SpringApplication}（经 {@code EnvironmentPostProcessorsFactory.fromSpringFactories()} 发现 EP），
 * 仅设 {@code orion.kafka.bootstrap-servers}，断言 {@code spring.kafka.bootstrap-servers} 被 harmonize--
 * 证 EP 注册机制正确（{@code META-INF/spring.factories}，非 {@code ...EnvironmentPostProcessor.imports}，
 * 后者在 Boot 3.3.6 不被 {@code SpringFactoriesLoader.loadFactoryNames} 读取）。
 *
 * <p>不加载 auto-config（TestApp 无 {@code @EnableAutoConfiguration}），只验 EP 发现 + 触发；双 broker 守卫
 * 不触发（本模块 test classpath 无 redis，且 auto-config 未加载）。
 */
@DisplayName("2.1-K5 review：KafkaBootstrapHarmonizer 经真实 SpringApplication 自动发现")
class KafkaBootstrapHarmonizerDiscoveryTest {

    @Test
    @DisplayName("仅设 orion.kafka.bootstrap-servers -> SpringApplication 自动发现 harmonizer 复制到 spring.kafka")
    void harmonizerAutoDiscoveredAndFiresViaSpringApplication() {
        SpringApplication app = new SpringApplication(EmptyConfig.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        app.setDefaultProperties(Map.of("orion.kafka.bootstrap-servers", "discovered-broker:9092"));

        try (ConfigurableApplicationContext context = app.run()) {
            Environment env = context.getEnvironment();
            assertThat(env.getProperty("orion.kafka.bootstrap-servers"))
                    .as("orion 原值在")
                    .isEqualTo("discovered-broker:9092");
            assertThat(env.getProperty("spring.kafka.bootstrap-servers"))
                    .as("harmonizer 须被 SpringApplication 自动发现并复制 orion -> spring（证 EP 注册机制正确）")
                    .isEqualTo("discovered-broker:9092");
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class EmptyConfig {
    }
}
