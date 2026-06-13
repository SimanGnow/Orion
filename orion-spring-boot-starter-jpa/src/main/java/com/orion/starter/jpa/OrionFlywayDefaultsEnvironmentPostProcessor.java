package com.orion.starter.jpa;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * P2-4：starter-jpa 的 Flyway 默认策略——**默认 opt-in（关闭）**，并预置既有库升级的 baseline 默认值。
 *
 * <p>以<b>最低优先级</b> PropertySource 注入：
 * <ul>
 *   <li>{@code spring.flyway.enabled=false}：starter-jpa 引入了 flyway-core，但**不默认自动迁移**。
 *       原因：现有迁移脚本（010~051）是增量 ALTER，预设基础表已由 ddl-auto / schema.sql 建；
 *       若默认启用，业务方「仅引 starter-jpa + 空 MySQL」会在建表前先跑 Flyway 并失败
 *       （{@code baseline-on-migrate} 只覆盖非空既有库，不覆盖空库）。故改为显式 opt-in。</li>
 *   <li>{@code spring.flyway.baseline-on-migrate=true} / {@code spring.flyway.baseline-version=2.0.0.040}：
 *       业务方 opt-in（{@code spring.flyway.enabled=true}）后，既有库（无 {@code flyway_schema_history}）
 *       在 2.0.0.040 处 baseline、只跑 050+，不重跑 010~040；已有 history 的库正常迁移。</li>
 * </ul>
 * 三项均为最低优先级默认，业务方可在 {@code application.yml} 覆盖。仅设 String 属性、不引用任何 Flyway 类型，
 * 故 flyway-core 保持 runtime scope。</p>
 */
public class OrionFlywayDefaultsEnvironmentPostProcessor implements EnvironmentPostProcessor {

    static final String PROPERTY_SOURCE_NAME = "orionFlywayDefaults";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (environment.getPropertySources().contains(PROPERTY_SOURCE_NAME)) {
            return;
        }
        Map<String, Object> defaults = new LinkedHashMap<>();
        // 默认 opt-in：不自动迁移，避免空库首次启动在建表前跑增量脚本而失败
        defaults.put("spring.flyway.enabled", "false");
        // opt-in 后的既有库升级默认值
        defaults.put("spring.flyway.baseline-on-migrate", "true");
        defaults.put("spring.flyway.baseline-version", "2.0.0.040");
        // addLast：最低优先级，业务方显式配置自动覆盖之
        environment.getPropertySources().addLast(new MapPropertySource(PROPERTY_SOURCE_NAME, defaults));
    }
}
