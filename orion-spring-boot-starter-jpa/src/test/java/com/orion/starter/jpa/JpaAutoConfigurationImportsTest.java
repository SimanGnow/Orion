package com.orion.starter.jpa;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C3a review followup：starter-jpa 生产自动发现 imports 完整性。
 *
 * <p>{@code META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports}
 * 须同时注册 {@link OrionJpaStarterAutoConfig} 与 {@link OrionProjectionAutoConfig}——否则
 * 真实 starter 启动不会发现异步投影 registrar 配置（显式 {@code AutoConfigurations.of}
 * 的 IT 会掩盖此缺口）。</p>
 */
@DisplayName("starter-jpa AutoConfiguration.imports 生产发现")
class JpaAutoConfigurationImportsTest {

    private static final String IMPORTS_PATH =
            "/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports";

    @Test
    @DisplayName("imports 注册 OrionJpaStarterAutoConfig + OrionProjectionAutoConfig")
    void importsFileRegistersJpaAndProjectionAutoConfigurations() throws Exception {
        try (InputStream stream = JpaAutoConfigurationImportsTest.class.getResourceAsStream(IMPORTS_PATH)) {
            assertThat(stream).as("imports 文件存在：%s", IMPORTS_PATH).isNotNull();
            String content = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            List<String> registered = Arrays.stream(content.split("\n"))
                    .map(String::trim)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .collect(Collectors.toList());

            assertThat(registered).containsExactlyInAnyOrder(
                    "com.orion.starter.jpa.OrionJpaStarterAutoConfig",
                    "com.orion.starter.jpa.OrionProjectionAutoConfig");
        }
    }
}
