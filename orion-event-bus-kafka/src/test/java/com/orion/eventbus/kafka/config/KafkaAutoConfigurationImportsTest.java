package com.orion.eventbus.kafka.config;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2.1-K4 review followup#2#1：Spring Boot 自动配置 imports 文件注册验证。
 *
 * <p>{@code META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports} 须注册全部三个 Orion Kafka
 * auto-config（含 {@link KafkaTopicAdminAutoConfig}）--否则 K5 starter 场景下 publisher-only 的自动建 topic 不可用
 *（原 K5 计划仅列两个，遗漏 {@link KafkaTopicAdminAutoConfig}）。本测读 imports 文件断言三 FQCN 在列，证明生产发现链路完整。
 */
class KafkaAutoConfigurationImportsTest {

    private static final String IMPORTS_PATH =
            "/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports";

    @Test
    void importsFileRegistersAllThreeKafkaAutoConfigurations() throws Exception {
        try (InputStream stream = KafkaAutoConfigurationImportsTest.class.getResourceAsStream(IMPORTS_PATH)) {
            assertThat(stream).as("imports 文件存在：%s", IMPORTS_PATH).isNotNull();
            String content = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            List<String> registered = Arrays.stream(content.split("\n"))
                    .map(String::trim)
                    .filter(line -> !line.isEmpty())
                    .collect(Collectors.toList());

            assertThat(registered).containsExactlyInAnyOrder(
                    "com.orion.eventbus.kafka.config.OrionEventBusKafkaAutoConfig",
                    "com.orion.eventbus.kafka.config.KafkaConsumerAutoConfig",
                    "com.orion.eventbus.kafka.config.KafkaTopicAdminAutoConfig");
        }
    }
}
