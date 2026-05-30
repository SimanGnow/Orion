package com.orion.it.arch;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

/**
 * P1-1: 模块边界规则常量。
 *
 * <p>本类封装所有 ArchUnit 规则的<b>文字定义</b>，供
 * {@link ModuleBoundaryTest} 及其他 P1 阶段的规则测试引用。
 * 每新增一个模块时在此追加对应的 banned 包列表，并在对应 Test 类中组装为
 * {@code FreezingArchRule}（基线模式）或直接作为硬性规则。</p>
 *
 * <h3>规则生命周期</h3>
 * <ul>
 *   <li><b>P1-1</b>：orion-core 基线规则（frozen） + orion-api 硬性规则（disabled，P1-2 激活）</li>
 *   <li><b>P1-2</b>：orion-api 硬性规则激活</li>
 *   <li><b>P1-3 ~ P1-8</b>：新建 *-core / *-bus-* 模块时各自追加 banned list</li>
 *   <li><b>P1-9</b>：orion-core 硬性规则打开（移除 freeze）、收口全量模块规则</li>
 * </ul>
 */
public final class ArchitectureRules {

    private ArchitectureRules() {
    }

    // ============ 通用 banned 包（多个模块复用） ============

    /** orion-api 禁止依赖的所有包（硬性规则，违反即 CI 失败） */
    public static final String[] API_BANNED_PACKAGES = {
            "org.springframework..",
            "jakarta.persistence..",
            "io.lettuce..",
            "org.redisson..",
            "org.springframework.data..",
            "com.querydsl..",
            "io.projectreactor..",
            "reactor.core.."
    };

    /** orion-core 中属于"应迁移到 *-core / *-jpa / *-query 子模块"的外部基础设施包（基线冻结） */
    public static final String[] CORE_BASELINE_BANNED_PACKAGES = {
            "org.springframework.data..",
            "jakarta.persistence..",
            "com.querydsl.."
    };

    // ============ 规则工厂方法 ============

    /**
     * 构建「禁止依赖指定包」规则。
     *
     * @param bannedPackages 禁止依赖的包模式（如 {@code "org.springframework.data.."}）
     * @param description    规则描述
     * @return 未冻结的 ArchRule
     */
    public static ArchRule noDependencyOn(String[] bannedPackages, String description) {
        return classes()
                .should().onlyDependOnClassesThat()
                .resideOutsideOfPackages(bannedPackages)
                .as(description);
    }

    /**
     * 构建 orion-api 硬性规则（不冻结）。
     *
     * <p>当前 orion-api 模块尚不存在（P1-2 创建），此规则在 P1-2 激活。</p>
     */
    public static ArchRule apiNoExternalDeps() {
        return noDependencyOn(API_BANNED_PACKAGES,
                "orion-api must not depend on Spring, JPA, Redis, QueryDSL, or Reactor");
    }
}