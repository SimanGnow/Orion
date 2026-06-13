package com.orion.starter.jpa;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * P2-4：为 starter-jpa 提供 Flyway baseline 默认值，让 P1 既有库无缝升级到 P2。
 *
 * <p>以<b>最低优先级</b> PropertySource 注入：
 * <ul>
 *   <li>{@code spring.flyway.baseline-on-migrate=true}</li>
 *   <li>{@code spring.flyway.baseline-version=2.0.0.040}（pre-P2 最后一个脚本版本）</li>
 * </ul>
 * 既有库（无 {@code flyway_schema_history}）首次迁移时在 2.0.0.040 处 baseline，只跑 050+，
 * 不重跑 010~040；已有 history 的库按正常迁移。业务方可在 {@code application.yml} 覆盖（更高优先级）。</p>
 *
 * <p>仅设默认 String 属性、不引用任何 Flyway 类型，故 flyway-core 保持 runtime scope；
 * Flyway 缺席时这些属性被 Spring Boot 忽略，无副作用。</p>
 */
public class OrionFlywayDefaultsEnvironmentPostProcessor implements EnvironmentPostProcessor {

    static final String PROPERTY_SOURCE_NAME = "orionFlywayDefaults";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (environment.getPropertySources().contains(PROPERTY_SOURCE_NAME)) {
            return;
        }
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("spring.flyway.baseline-on-migrate", "true");
        defaults.put("spring.flyway.baseline-version", "2.0.0.040");
        // addLast：最低优先级，业务方显式配置自动覆盖之
        environment.getPropertySources().addLast(new MapPropertySource(PROPERTY_SOURCE_NAME, defaults));
    }
}
