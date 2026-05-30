package com.orion.it.arch;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * P1-2 激活：orion-api 模块硬性边界守卫（不冻结）。
 *
 * <p>orion-api 仅允许依赖 JDK + {@code jakarta.validation}；
 * 任何 Spring / JPA / Redis / QueryDSL / Reactor 引入均导致 CI 失败。</p>
 *
 * <p>P1-1 阶段 orion-api 模块尚不存在，测试标记为 {@code @Disabled}。
 * P1-2 创建 orion-api 后移除 {@code @Disabled} 即可激活。</p>
 *
 * @see ArchitectureRules#API_BANNED_PACKAGES
 */
@Disabled("P1-2 创建 orion-api 模块后激活")
@DisplayName("orion-api 硬性依赖边界（P1-2 激活）")
class OrionApiBoundaryTest {

    private static final ClassFileImporter IMPORTER = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS);

    @Test
    @DisplayName("orion-api: 零 Spring / JPA / Redis / QueryDSL / Reactor 依赖")
    void orionApiNoExternalDeps() {
        ArchitectureRules.apiNoExternalDeps()
                .check(IMPORTER.importPackages("com.orion.api"));
    }
}