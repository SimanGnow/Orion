package com.orion.eventbus.kafka.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2.1-K5 {@link KafkaBootstrapHarmonizer} 单测（K4 跨任务遗留#14 统一属性源）。
 *
 * <p>publisher（{@code KafkaEventBus}）用 Boot {@code KafkaTemplate}，读 {@code spring.kafka.bootstrap-servers}；
 * consumer/DLT/admin 读 {@code orion.kafka.*||spring.kafka.*}。用户只设 {@code orion.kafka.bootstrap-servers}
 * 时 publisher 落 Boot 默认 localhost:9092 -> publish/consume 错集群（脚枪）。harmonizer 把
 * {@code orion.kafka.bootstrap-servers} 复制到 {@code spring.kafka.bootstrap-servers}（后者缺省时），
 * 单一属性源杀脚枪、publisher 仍用 Boot KafkaTemplate 保留全部 customizers（避开 followup#3 bean 污染覆辙）。
 *
 * <p>纯 env 操作，用 {@link StandardEnvironment}（spring-core，经 spring-boot 传递）+ {@link MapPropertySource}
 * 注入属性，不依赖 spring-boot-starter-test（本模块仅 junit + assertj）。
 */
@DisplayName("2.1-K5 KafkaBootstrapHarmonizer 统一 bootstrap-servers 属性源")
class KafkaBootstrapHarmonizerTest {

    private final KafkaBootstrapHarmonizer harmonizer = new KafkaBootstrapHarmonizer();
    private final SpringApplication app = null; // harmonizer 不读 application 参数

    /** 构造带若干属性的 StandardEnvironment（无参 = 空 env）。 */
    private static ConfigurableEnvironment envWith(String... kv) {
        StandardEnvironment env = new StandardEnvironment();
        if (kv.length > 0) {
            Map<String, Object> map = new HashMap<>();
            for (int i = 0; i < kv.length; i += 2) {
                map.put(kv[i], kv[i + 1]);
            }
            env.getPropertySources().addFirst(new MapPropertySource("test-props", map));
        }
        return env;
    }

    @Test
    @DisplayName("仅 orion.kafka.bootstrap-servers 设 -> 复制到 spring.kafka.bootstrap-servers")
    void copiesOrionToSpringWhenSpringAbsent() {
        ConfigurableEnvironment env = envWith("orion.kafka.bootstrap-servers", "orion-broker:9092");

        harmonizer.postProcessEnvironment(env, app);

        assertThat(env.getProperty("spring.kafka.bootstrap-servers")).isEqualTo("orion-broker:9092");
        assertThat(env.getProperty("orion.kafka.bootstrap-servers")).isEqualTo("orion-broker:9092");
    }

    @Test
    @DisplayName("仅 spring.kafka.bootstrap-servers 设 -> 不覆盖（orion 缺省，no-op）")
    void doesNotOverrideWhenOnlySpringPresent() {
        ConfigurableEnvironment env = envWith("spring.kafka.bootstrap-servers", "spring-broker:9092");

        harmonizer.postProcessEnvironment(env, app);

        assertThat(env.getProperty("spring.kafka.bootstrap-servers")).isEqualTo("spring-broker:9092");
        assertThat(env.getProperty("orion.kafka.bootstrap-servers")).isNull();
    }

    @Test
    @DisplayName("两者都设且不同 -> 尊重显式 spring 值，不覆盖（用户显式分叉）")
    void respectsExplicitSpringWhenBothPresent() {
        ConfigurableEnvironment env = envWith(
                "orion.kafka.bootstrap-servers", "orion-broker:9092",
                "spring.kafka.bootstrap-servers", "spring-broker:9092");

        harmonizer.postProcessEnvironment(env, app);

        assertThat(env.getProperty("spring.kafka.bootstrap-servers")).isEqualTo("spring-broker:9092");
    }

    @Test
    @DisplayName("两者都缺省 -> no-op（不注入空 spring 属性）")
    void noOpWhenBothAbsent() {
        ConfigurableEnvironment env = envWith();

        harmonizer.postProcessEnvironment(env, app);

        assertThat(env.getProperty("spring.kafka.bootstrap-servers")).isNull();
        assertThat(env.getProperty("orion.kafka.bootstrap-servers")).isNull();
    }

    @Test
    @DisplayName("orion.kafka.bootstrap-servers 空白 -> 视为缺省，不复制")
    void treatsBlankOrionAsAbsent() {
        ConfigurableEnvironment env = envWith("orion.kafka.bootstrap-servers", "   ");

        harmonizer.postProcessEnvironment(env, app);

        assertThat(env.getProperty("spring.kafka.bootstrap-servers")).isNull();
    }
}
