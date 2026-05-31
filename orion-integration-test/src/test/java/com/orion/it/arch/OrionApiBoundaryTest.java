package com.orion.it.arch;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * orion-api 模块硬性边界守卫（不冻结）。
 *
 * <p>orion-api 仅允许依赖 JDK + {@code jakarta.validation}（正向 allow-list）；
 * 任何 Spring / JPA / Redis / QueryDSL / Reactor / Guava / Jackson / Gson
 * 引入均导致 CI 失败。</p>
 *
 * <p>P1-2 起激活：orion-api 模块已创建且位于 orion-integration-test 的 classpath。</p>
 *
 * @see ArchitectureRules#API_ALLOWED_PACKAGES
 */
@DisplayName("orion-api 硬性依赖边界")
class OrionApiBoundaryTest {

    private static final ClassFileImporter IMPORTER = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS);

    @Test
    @DisplayName("orion-api: 仅允许 JDK + jakarta.validation（正向 allow-list）")
    void orionApiOnlyAllowedDeps() {
        ArchitectureRules.apiOnlyAllowedDeps()
                .check(IMPORTER.importPackages("com.orion.api"));
    }
}