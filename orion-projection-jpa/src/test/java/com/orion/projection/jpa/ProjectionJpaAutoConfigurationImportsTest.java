package com.orion.projection.jpa;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * C3a：{@code orion-projection-jpa} 生产 AutoConfiguration.imports 须登记
 * {@code OrionProjectionJpaAutoConfig}，否则 {@link com.orion.projection.jpa.JpaProjectionCheckpointStore}
 * 不会被自动发现。
 */
@DisplayName("projection-jpa AutoConfiguration.imports 生产发现")
class ProjectionJpaAutoConfigurationImportsTest {

    private static final String IMPORTS_PATH =
            "/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports";
    private static final String EXPECTED =
            "com.orion.projection.jpa.config.OrionProjectionJpaAutoConfig";

    @Test
    @DisplayName("imports 注册 OrionProjectionJpaAutoConfig")
    void importsFileRegistersProjectionJpaAutoConfig() throws Exception {
        try (InputStream stream = ProjectionJpaAutoConfigurationImportsTest.class.getResourceAsStream(IMPORTS_PATH)) {
            assertNotNull(stream, "imports 文件存在：" + IMPORTS_PATH);
            String content = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            List<String> registered = Arrays.stream(content.split("\n"))
                    .map(String::trim)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .collect(Collectors.toList());
            assertTrue(registered.contains(EXPECTED),
                    "imports 须含 " + EXPECTED + "，实际=" + registered);
        }
    }
}
