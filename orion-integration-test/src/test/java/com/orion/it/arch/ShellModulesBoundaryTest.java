package com.orion.it.arch;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

/**
 * P1-9 Step 1: 旧聚合壳模块边界守卫（现状版）。
 *
 * <p>守卫意图：P1 阶段把 {@code orion-redis} / {@code orion-infrastructure} 退化为
 * {@code @Deprecated} 转发壳——每个壳类必须打 {@code @Deprecated}（{@code extends} / {@code implements}
 * 新模块类，或仅作为 {@code @Import} 新 autoconfig 的兼容入口）；防止后续维护者
 * 往壳里塞新实现，让壳变厚、违反「壳是兼容窗口」契约。</p>
 *
 * <p>不覆盖：</p>
 * <ul>
 *   <li>{@code orion-spring-boot-starter}（P1-7 Step 4 聚合壳，已无 main src）</li>
 *   <li>{@code orion-outbox}（pom 聚合，无 main src）</li>
 *   <li>{@code orion-jpa}（非壳，含真实产品代码）</li>
 *   <li>{@code orion-outbox-jpa}（非壳，含真实产品代码）</li>
 * </ul>
 */
@DisplayName("旧聚合壳模块边界守卫 (P1-9 Step 1)")
class ShellModulesBoundaryTest {

    private static final ClassFileImporter IMPORTER = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS);

    private static final ArchCondition<JavaClass> DEPRECATED = new ArchCondition<>("be annotated with @Deprecated") {
        @Override
        public void check(JavaClass cls, ConditionEvents events) {
            boolean deprecated = cls.isAnnotatedWith(Deprecated.class);
            if (!deprecated) {
                events.add(SimpleConditionEvent.violated(cls,
                        cls.getFullName() + " 必须打 @Deprecated（旧聚合壳应仅作兼容转发，禁止塞新实现）"));
            }
        }
    };

    @Test
    @DisplayName("orion-redis: 所有类必须 @Deprecated（P1-6 Step 4 聚合壳）")
    void orionRedisAllClassesAreDeprecated() {
        JavaClasses classes = IMPORTER.importPackages("com.orion.redis");
        classes()
                .that().resideInAPackage("com.orion.redis..")
                .should(DEPRECATED)
                .as("orion-redis 所有 main src 类必须打 @Deprecated（聚合壳契约）")
                .check(classes);
    }

    @Test
    @DisplayName("orion-infrastructure: 所有类必须 @Deprecated（P1-4 / P1-6 残留壳）")
    void orionInfrastructureAllClassesAreDeprecated() {
        JavaClasses classes = IMPORTER.importPackages("com.orion.infrastructure");
        classes()
                .that().resideInAPackage("com.orion.infrastructure..")
                .should(DEPRECATED)
                .as("orion-infrastructure 所有 main src 类必须打 @Deprecated（残留壳契约）")
                .check(classes);
    }
}
