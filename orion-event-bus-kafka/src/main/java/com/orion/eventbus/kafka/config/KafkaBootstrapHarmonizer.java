package com.orion.eventbus.kafka.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.HashMap;
import java.util.Map;

/**
 * 2.1-K5 publisher bootstrap 统一属性源（K4 跨任务遗留#14 收口）。
 *
 * <p><b>背景</b>：publisher（{@code KafkaEventBus}）注入 Boot {@code KafkaTemplate}，读
 * {@code spring.kafka.bootstrap-servers}（保留 Boot 全部 customizers/observation/事务，主发布链路）；
 * consumer / DLT / admin 读 {@code orion.kafka.*||spring.kafka.*}（{@code KafkaEventBusProperties.bootstrapServers}
 * 覆盖，否则 {@code spring.kafka.*}）。用户只设 {@code orion.kafka.bootstrap-servers} 时 publisher 落 Boot
 * 默认 {@code localhost:9092} -> publish/consume 错集群（脚枪，K4 followup#3 收口 DLT/admin 后残留）。
 *
 * <p><b>裁决</b>（ADR-0005 §2.6）：不「自建 producer」--会重蹈 K4 followup#3 bean 污染覆辙（Orion
 * {@code KafkaTemplate}/{@code ProducerFactory} 经 {@code @ConditionalOnMissingBean} 退让 Boot 主链路
 * customizers）。改「统一属性源」：本 post-processor 在 Boot 属性绑定前把 {@code orion.kafka.bootstrap-servers}
 * 复制到 {@code spring.kafka.bootstrap-servers}（后者缺省时），单一属性源杀脚枪、publisher 仍用 Boot
 * KafkaTemplate 保留全部 customizers，零 bean 污染。
 *
 * <p><b>规则</b>：仅当 {@code orion.kafka.bootstrap-servers} 非空<b>且</b> {@code spring.kafka.bootstrap-servers}
 * 缺省（null/空白）时复制。两者都设且不同 -> 尊重显式 spring 值（用户显式分叉），不覆盖。
 *
 * <p><b>注册</b>：{@code META-INF/spring.factories}（或ion-event-bus-kafka 在场即激活，与 publisher 同模块）。
 * Boot 3.3.6 的 {@code EnvironmentPostProcessorsFactory.fromSpringFactories()} 经 {@code SpringFactoriesLoader.loadFactoryNames}
 * 读 {@code spring.factories}（**非** {@code ...EnvironmentPostProcessor.imports}--后者 Boot 3.3.6 不读），镜像
 * {@code orion-spring-boot-starter-jpa} 的 {@code OrionFlywayDefaultsEnvironmentPostProcessor} 注册方式。post-processor
 * 早于 auto-config / 属性绑定执行，确保 Boot {@code KafkaProperties} 绑定到 harmonized 值。
 */
public class KafkaBootstrapHarmonizer implements EnvironmentPostProcessor {

    /** Orion 侧 bootstrap-servers 属性（{@code KafkaEventBusProperties.bootstrapServers}）。 */
    static final String ORION_BOOTSTRAP = "orion.kafka.bootstrap-servers";
    /** Spring Boot 侧 bootstrap-servers 属性（Boot {@code KafkaProperties} / publisher {@code KafkaTemplate}）。 */
    static final String SPRING_BOOTSTRAP = "spring.kafka.bootstrap-servers";
    /** 注入的 PropertySource 名（addFirst 保最高优先级，确保 Boot 绑定命中）。 */
    static final String PROPERTY_SOURCE_NAME = "orionKafkaBootstrapHarmonizer";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String orionBootstrap = environment.getProperty(ORION_BOOTSTRAP);
        if (orionBootstrap == null || orionBootstrap.isBlank()) {
            return; // orion 缺省 -> 无源可复制
        }
        String springBootstrap = environment.getProperty(SPRING_BOOTSTRAP);
        if (springBootstrap != null && !springBootstrap.isBlank()) {
            return; // spring 显式设值 -> 尊重用户分叉，不覆盖
        }
        Map<String, Object> map = new HashMap<>();
        map.put(SPRING_BOOTSTRAP, orionBootstrap);
        environment.getPropertySources().addFirst(new MapPropertySource(PROPERTY_SOURCE_NAME, map));
    }
}
