package com.orion.it.arch;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * P1-3: 新建 *-core 模块的硬性边界守卫（allow-list）。
 *
 * <p>orion-lock-core 仅允许 orion-api + slf4j + lombok（✅ 通过）；
 * orion-outbox-core 过渡期依赖 orion-core（@Disabled，P1-4 收紧）。</p>
 */
@DisplayName("*-core 模块依赖边界 (P1-3)")
class CoreModulesBoundaryTest {

    private static final ClassFileImporter IMPORTER = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS);

    @Test
    @DisplayName("orion-lock-core: 仅 orion-api + slf4j + lombok")
    void lockCoreOnlyAllowedDeps() {
        ArchitectureRules.lockCoreOnlyAllowedDeps()
                .check(IMPORTER.importPackages("com.orion.lock"));
    }

    @Disabled("P1-4 event/data 解耦后收紧——当前 orion-outbox-core 依赖 orion-core，"
            + "带来大量传递性依赖（Spring/Spring Data/JPA/QueryDSL），不适合硬性 allow-list")
    @Test
    @DisplayName("orion-outbox-core: 仅 orion-api + orion-core（P1-4 收紧，当前 @Disabled）")
    void outboxCoreOnlyAllowedDeps() {
        ArchitectureRules.outboxCoreOnlyAllowedDeps()
                .check(IMPORTER.importPackages("com.orion.outbox"));
    }
}