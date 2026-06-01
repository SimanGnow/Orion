package com.orion.it.arch;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * P1-3/P1-4: 新建 *-core 模块的硬性边界守卫（allow-list）。
 *
 * <p>orion-lock-core 仅允许 orion-api + slf4j + lombok（✅ 通过）；
 * orion-event-core 仅允许 orion-api + slf4j + lombok（✅ P1-4 通过）；
 * orion-outbox-core 过渡期仍依赖 orion-core（@Disabled，摘 core 受 WorkerIdGenerator 重复阻塞，顺延后续）。</p>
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
                .check(IMPORTER.importPackages("com.orion.event"));
    }

    @Disabled("orion-outbox-core 摘 orion-core 受 P1-3 遗留的 WorkerIdGenerator 接口重复阻塞"
            + "（core.outbox 与 outbox.core.port 无继承关系，需 11 文件级联迁移到 port）；"
            + "P1-4 聚焦 event-core 抽取，本项收紧顺延后续任务")
    @Test
    @DisplayName("orion-outbox-core: 仅 orion-api + orion-core（收紧顺延，当前 @Disabled）")
    void outboxCoreOnlyAllowedDeps() {
        ArchitectureRules.outboxCoreOnlyAllowedDeps()
                .check(IMPORTER.importPackages("com.orion.outbox"));
    }
}