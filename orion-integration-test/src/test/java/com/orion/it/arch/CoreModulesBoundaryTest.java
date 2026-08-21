package com.orion.it.arch;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * P1-3/P1-4: 新建 *-core 模块的硬性边界守卫（allow-list）。
 *
 * <p>orion-lock-core 仅允许 orion-api + slf4j + lombok（✅ 通过）；
 * orion-event-core 仅允许 orion-api + slf4j + lombok（✅ P1-4 通过）；
 * orion-outbox-core 仅允许 orion-api + orion-event-core + slf4j + lombok（✅ P1-4 followup 通过）。</p>
 */
@DisplayName("*-core 模块依赖边界 (P1-3/P1-4)")
class CoreModulesBoundaryTest {

    private static final ClassFileImporter IMPORTER = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS);

    @Test
    @DisplayName("orion-lock-core: 仅 orion-api + slf4j + lombok")
    void lockCoreOnlyAllowedDeps() {
        ArchitectureRules.lockCoreOnlyAllowedDeps()
                .check(IMPORTER.importPackages("com.orion.lock"));
    }

    @Test
    @DisplayName("orion-event-core: 仅 orion-api + slf4j + lombok (P1-4)")
    void eventCoreOnlyAllowedDeps() {
        ArchitectureRules.eventCoreOnlyAllowedDeps()
                .check(IMPORTER.importPackages(
                        "com.orion.event.core",
                        "com.orion.event.transport"));
    }

    @Test
    @DisplayName("orion-outbox-core: 仅 orion-api + orion-event-core + slf4j + lombok")
    void outboxCoreOnlyAllowedDeps() {
        ArchitectureRules.outboxCoreOnlyAllowedDeps()
                .check(IMPORTER.importPackages(
                        "com.orion.outbox.core.compensator",
                        "com.orion.outbox.core.port",
                        "com.orion.outbox.core.service"));
    }

    @Test
    @DisplayName("orion-projection-core: 仅 orion-api + orion-event-core + slf4j + lombok (2.1-C1)")
    void projectionCoreOnlyAllowedDeps() {
        ArchitectureRules.projectionCoreOnlyAllowedDeps()
                .check(IMPORTER.importPackages("com.orion.projection"));
    }

    @Test
    @DisplayName("orion-projection-core SPI: 通道无关，不引用双总线/invoker 类型 (ADR-0006 §2.8 红线 1)")
    void projectionSpiDoesNotReferenceDualBusTypes() {
        ArchitectureRules.projectionSpiDoesNotReferenceDualBusTypes()
                .check(IMPORTER.importPackages("com.orion.projection"));
    }
}
