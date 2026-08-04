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
 * 须注册基础 JPA、durable publisher、aggregate collector、snapshot dispatch 和 projection 五段配置——否则真实 starter
 * 启动会遗漏快照发布链或异步投影 registrar 配置（显式 {@code AutoConfigurations.of} 的 IT 会掩盖此缺口）。</p>
 */
@DisplayName("starter-jpa AutoConfiguration.imports 生产发现")
class JpaAutoConfigurationImportsTest {

    private static final String IMPORTS_PATH =
            "/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports";

    @Test
    @DisplayName("imports 注册完整的 JPA durable 链与 OrionProjectionAutoConfig")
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
                    "com.orion.starter.jpa.OrionJpaStarterDurablePublisherAutoConfig",
                    "com.orion.starter.jpa.OrionJpaStarterDomainEventAutoConfig",
                    "com.orion.starter.jpa.OrionJpaStarterSnapshotDispatchAutoConfig",
                    "com.orion.starter.jpa.OrionProjectionAutoConfig");
        }
    }
}
