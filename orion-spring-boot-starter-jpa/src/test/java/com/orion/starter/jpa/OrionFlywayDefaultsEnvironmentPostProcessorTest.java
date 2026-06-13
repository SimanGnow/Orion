package com.orion.starter.jpa;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P2-4：{@link OrionFlywayDefaultsEnvironmentPostProcessor} 注入 Flyway baseline 默认值，
 * 且业务方更高优先级配置可覆盖。
 */
class OrionFlywayDefaultsEnvironmentPostProcessorTest {

    private final OrionFlywayDefaultsEnvironmentPostProcessor processor =
            new OrionFlywayDefaultsEnvironmentPostProcessor();

    @Test
    void injectsBaselineDefaults() {
        StandardEnvironment env = new StandardEnvironment();

        processor.postProcessEnvironment(env, new SpringApplication());

        assertThat(env.getProperty("spring.flyway.baseline-on-migrate")).isEqualTo("true");
        assertThat(env.getProperty("spring.flyway.baseline-version")).isEqualTo("2.0.0.040");
    }

    @Test
    void userConfigOverridesDefaults() {
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("user",
                Map.of("spring.flyway.baseline-version", "2.0.0.099")));

        processor.postProcessEnvironment(env, new SpringApplication());

        // 业务方显式配置优先；未覆盖项仍取默认
        assertThat(env.getProperty("spring.flyway.baseline-version")).isEqualTo("2.0.0.099");
        assertThat(env.getProperty("spring.flyway.baseline-on-migrate")).isEqualTo("true");
    }
}
