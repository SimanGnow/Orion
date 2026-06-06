package com.orion.it.arch;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaField;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

/**
 * P1-9 Step 1: 旧聚合壳模块边界守卫（现状版）。
 *
 * <p>守卫意图：P1 阶段把 {@code orion-redis} / {@code orion-infrastructure} 退化为
 * {@code @Deprecated} 兼容壳——三重约束防止后续往壳里塞新实现：</p>
 *
 * <ol>
 *   <li><b>必须打 {@code @Deprecated}</b>。</li>
 *   <li><b>形状必须是真转发壳</b>：要么 {@code extends}/{@code implements} 新模块（FQN 以
 *       {@code com.orion.eventbus.} / {@code com.orion.lock.redis.} 起头）的类型；要么属于
 *       <b>白名单</b>（如 {@code OrionRedisAutoConfig} 这种纯 {@code @Import} 兼容入口）。</li>
 *   <li><b>不许塞新业务代码</b>：禁止任何实例字段（{@code static final} 常量除外）；
 *       禁止任何非构造函数的实例方法。这样后续 PR 即便给某个壳类加 @Deprecated 也无法
 *       静默扩张壳的职责。</li>
 * </ol>
 *
 * <p>不覆盖：{@code orion-spring-boot-starter}（P1-7 Step 4 聚合壳，已无 main src）、
 * {@code orion-outbox}（pom 聚合）、{@code orion-jpa}（含真实产品代码）、{@code orion-outbox-jpa}
 * （含真实产品代码）。</p>
 */
@DisplayName("旧聚合壳模块边界守卫 (P1-9 Step 1)")
class ShellModulesBoundaryTest {

    private static final ClassFileImporter IMPORTER = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS);

    /**
     * {@code @Import} 兼容入口白名单——不靠 extends 转发，而靠 {@code @Import} 重导出新 autoconfig。
     * 当前唯一一个：orion-redis 的 OrionRedisAutoConfig（P1-6 Step 4 保留作为 @Deprecated 启动期 warning 入口）。
     */
    private static final Set<String> IMPORT_SHELL_WHITELIST = Set.of(
            "com.orion.redis.config.OrionRedisAutoConfig"
    );

    /** 新模块 FQN 前缀（壳类必须 extends/implements 这些包下的类型）。 */
    private static final Set<String> NEW_MODULE_PACKAGE_PREFIXES = Set.of(
            "com.orion.eventbus.",       // 覆盖 inmemory / redis 总线
            "com.orion.lock.redis."      // 覆盖 Redisson 锁
    );

    private static final ArchCondition<JavaClass> DEPRECATED = new ArchCondition<>("be annotated with @Deprecated") {
        @Override
        public void check(JavaClass cls, ConditionEvents events) {
            if (!cls.isAnnotatedWith(Deprecated.class)) {
                events.add(SimpleConditionEvent.violated(cls,
                        cls.getFullName() + " 必须打 @Deprecated（旧聚合壳契约）"));
            }
        }
    };

    /**
     * 形状约束：extends/implements 新模块类型 OR 属于 @Import 白名单。
     * 防止有人新增一个完整实现类、只打 @Deprecated 就溜过守卫。
     */
    private static final ArchCondition<JavaClass> SHIM_SHAPE = new ArchCondition<>(
            "either extends/implements a class in a new-module package, or be in the @Import shell whitelist") {
        @Override
        public void check(JavaClass cls, ConditionEvents events) {
            if (IMPORT_SHELL_WHITELIST.contains(cls.getFullName())) {
                return;
            }
            boolean extendsNew = cls.getSuperclass()
                    .map(s -> startsWithAny(s.toErasure().getFullName(), NEW_MODULE_PACKAGE_PREFIXES))
                    .orElse(false);
            boolean implementsNew = cls.getInterfaces().stream()
                    .anyMatch(i -> startsWithAny(i.toErasure().getFullName(), NEW_MODULE_PACKAGE_PREFIXES));
            if (!extendsNew && !implementsNew) {
                events.add(SimpleConditionEvent.violated(cls, String.format(
                        "%s 既不 extends/implements 新模块类型（%s 起头），也不在 @Import 兼容入口白名单——"
                                + "不允许在旧壳模块新增完整实现类",
                        cls.getFullName(), NEW_MODULE_PACKAGE_PREFIXES)));
            }
        }

        private boolean startsWithAny(String fqn, Set<String> prefixes) {
            return prefixes.stream().anyMatch(fqn::startsWith);
        }
    };

    /**
     * 内容约束：禁实例字段（static final 常量除外）+ 禁非构造的实例方法。
     *
     * <p>例外：{@link #IMPORT_SHELL_WHITELIST} 中的 @Import 兼容入口允许 {@code @Bean} 工厂方法
     * （文档化的旧类型兼容 bean——例如 P1-6 review followup 的 legacyRedisStreamProperties，
     * 把同一份配置以旧类型再注册一次给老业务方）。但仍禁实例字段。</p>
     */
    private static final ArchCondition<JavaClass> NO_BUSINESS_CODE = new ArchCondition<>(
            "have no instance fields and no instance methods (except @Bean factories on @Import whitelist shells)") {
        @Override
        public void check(JavaClass cls, ConditionEvents events) {
            boolean isImportShell = IMPORT_SHELL_WHITELIST.contains(cls.getFullName());
            for (JavaField f : cls.getFields()) {
                Set<JavaModifier> mods = f.getModifiers();
                boolean isStaticConstant = mods.contains(JavaModifier.STATIC) && mods.contains(JavaModifier.FINAL);
                if (!isStaticConstant) {
                    events.add(SimpleConditionEvent.violated(cls, String.format(
                            "%s 不允许声明实例字段（%s）——旧壳应纯转发，无业务字段",
                            cls.getFullName(), f.getName())));
                }
            }
            for (JavaMethod m : cls.getMethods()) {
                if (m.getModifiers().contains(JavaModifier.STATIC)) {
                    continue;
                }
                // @Import 白名单壳允许 @Bean 工厂方法（旧类型兼容 bean），但禁其他实例方法
                if (isImportShell && m.isAnnotatedWith("org.springframework.context.annotation.Bean")) {
                    continue;
                }
                events.add(SimpleConditionEvent.violated(cls, String.format(
                        "%s 不允许声明实例方法（%s）——旧壳仅允许委派构造函数%s",
                        cls.getFullName(), m.getName(),
                        isImportShell ? "和 @Bean 工厂（@Import 白名单豁免）" : "")));
            }
        }
    };

    @Test
    @DisplayName("orion-redis: @Deprecated + extends 新模块或在白名单 + 无业务字段/方法")
    void orionRedisShellsAreThinForwarders() {
        JavaClasses classes = IMPORTER.importPackages("com.orion.redis");
        classes()
                .that().resideInAPackage("com.orion.redis..")
                .should(DEPRECATED).andShould(SHIM_SHAPE).andShould(NO_BUSINESS_CODE)
                .as("orion-redis 所有 main src 类必须是 @Deprecated 纯转发壳")
                .check(classes);
    }

    @Test
    @DisplayName("orion-infrastructure: @Deprecated + extends 新模块或在白名单 + 无业务字段/方法")
    void orionInfrastructureShellsAreThinForwarders() {
        JavaClasses classes = IMPORTER.importPackages("com.orion.infrastructure");
        classes()
                .that().resideInAPackage("com.orion.infrastructure..")
                .should(DEPRECATED).andShould(SHIM_SHAPE).andShould(NO_BUSINESS_CODE)
                .as("orion-infrastructure 所有 main src 类必须是 @Deprecated 纯转发壳")
                .check(classes);
    }
}
