package com.orion.it.arch;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.library.freeze.FreezingArchRule.freeze;

/**
 * P1-1: 模块边界守卫测试（ArchUnit + FreezingArchRule 基线模式）。
 *
 * <h3>规则分层</h3>
 * <ul>
 *   <li><b>orion-core 基线规则（frozen）</b>：锁定 orion-core 已存在的外部依赖违规
 *       （P1-5 后：{@code spring-data-commons}、{@code jakarta.persistence-api}；
 *       {@code querydsl-*} 已在 SR-4c 随退役模块移除，禁带保留以防回流），允许存在但<b>禁止新增</b>。违规清单由 ArchUnit 自动写入
 *       {@code arch-violations-store/}，无需手工维护。</li>
 *   <li><b>orion-api 硬性规则（disabled）</b>：orion-api 禁止依赖任何基础设施包
 *       （Spring / JPA / Redis / QueryDSL / Reactor）。P1-2 创建 orion-api 后激活。</li>
 * </ul>
 *
 * <h3>Freeze store 生命周期</h3>
 * <ol>
 *   <li><b>首次运行</b>：ArchUnit 扫描 orion-core 所有类，检测违规并写入
 *       {@code arch-violations-store/}；基线建立后测试通过。</li>
 *   <li><b>日常 PR</b>：仅新增违规导致失败；已冻结的违规输出 WARN 日志。</li>
 *   <li><b>清理时</b>：P1-3 / P1-5 消除一项违规后，开发者在本地执行
 *       {@code mvn test -Dfreeze.refreeze=true} 重新生成 store，并同步更新
 *       {@code arch-violations-store/README.md} 的违规摘要。</li>
 *   <li><b>禁止手工编辑 store</b>：仅 ArchUnit 的 refreeze 机制生成；
 *       手工编辑扩大违规集合会被 git diff 发现。</li>
 * </ol>
 *
 * @see ArchitectureRules
 */
@DisplayName("模块边界守卫 (ArchUnit baseline)")
class ModuleBoundaryTest {

    /**
     * 导入 orion-core 所有类（排除测试）。
     * 使用 ClassFileImporter（而非 @AnalyzeClasses）以精确控制 import 选项。
     */
    private static final JavaClasses ORION_CORE_CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.orion.core");

    /**
     * orion-core 外部基础设施依赖基线（frozen）。
     *
     * <p>当前 baseline（计划文档 §P1-1）：</p>
     * <ul>
     *   <li>{@code spring-data-commons} — 待后续 orion-persistence-jpa 迁出</li>
     *   <li>{@code jakarta.persistence-api} — 待后续 orion-persistence-jpa 迁出</li>
     *   <li>{@code querydsl-core} / {@code querydsl-jpa} — ✅ P1-5 已迁出，SR-4c 已随退役模块移除；禁带保留防止回流</li>
     * </ul>
     *
     * <p>P1-3 / P1-5 清理完成后通过 {@code -Dfreeze.refreeze=true} 收窄 baseline。</p>
     */
    @Test
    @DisplayName("orion-core: 禁止新增外部基础设施依赖（Spring Data / JPA / QueryDSL）")
    void orionCoreNoNewExternalInfraDeps() {
        ArchRule rule = freeze(
                ArchitectureRules.noDependencyOn(
                        ArchitectureRules.CORE_BASELINE_BANNED_PACKAGES,
                        "orion-core must not gain new dependencies on Spring Data, JPA, or QueryDSL"
                )
        );
        rule.check(ORION_CORE_CLASSES);
    }
}
