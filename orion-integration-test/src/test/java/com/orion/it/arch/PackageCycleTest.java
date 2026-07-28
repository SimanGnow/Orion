package com.orion.it.arch;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/**
 * P1-9 Step 2 辅助规则：ArchUnit 包级循环依赖检测。
 *
 * <p><b>本规则按 Java 包名切片，与 Maven 模块边界不一一对应</b>——例如多个 starter
 * 都在 {@code com.orion.starter.*}，多个 example 子模块都在 {@code com.orion.example.*}，
 * 按包切片会把它们当作同一切片，看不出 Maven 模块层面的循环。</p>
 *
 * <p>因此模块边界循环以 {@link MavenReactorCycleTest} 为主规则；本测试是辅助，
 * 抓明显的<b>顶级包内部</b>循环（如 {@code com.orion.outbox.*} 与 {@code com.orion.event.*}
 * 之间出现反向 import）。</p>
 *
 * <p>切片粒度：{@code com.orion.(*)..}——按 {@code com.orion.<顶级包名>} 切片。
 * orion-test-support-* 测试模块不在主源码扫描范围。</p>
 *
 * <p>SR-3b 已删除造成历史 core↔outbox 反向依赖的兼容壳；因此本规则不再冻结历史违规，
 * 任何包级循环都会直接失败。</p>
 */
@DisplayName("ArchUnit 包级循环依赖检测 (P1-9 Step 2 辅助规则)")
class PackageCycleTest {

    /** 仅导入 com.orion 顶级所有 main src 包（不含测试）。 */
    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.orion");

    @Test
    @DisplayName("com.orion.<顶级包> 之间无包循环依赖")
    void noPackageLevelCyclesAcrossOrionTopLevelPackages() {
        ArchRule rule = slices()
                .matching("com.orion.(*)..")
                .should().beFreeOfCycles();
        rule.check(CLASSES);
    }
}
