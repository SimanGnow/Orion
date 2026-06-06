package com.orion.it.arch;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * P1-9 Step 1: starter 模块边界守卫（现状版）。
 *
 * <p>守卫意图：starter-core / starter-jpa 各自的依赖闭包符合「按需引入」承诺——
 * starter-core 不许触持久化层，starter-jpa 不许触 Redis 总线 / Redisson。</p>
 *
 * <p>starter-redis 无 main src（autoconfig 委托 orion-event-bus-redis + orion-lock-redis 模块 imports），
 * 其边界由 event-bus-redis / lock-redis 各自的 BoundaryTest（{@link ModuleBoundaryTest} 及
 * P1-6 引入的规则）+ enforcer 守卫，本类不重复覆盖。</p>
 *
 * <p>orion-spring-boot-starter（聚合壳）同理：无 main src，仅 pom 聚合三 starter。</p>
 *
 * <p>allow-list 当前未收窄到「无 orion-core」状态——P1-9 Step 3 清理 leftover #7
 * （搬纯接口入 *-core）后由 Step 4A 收窄。</p>
 */
@DisplayName("starter 模块边界守卫 (P1-9 Step 1)")
class StarterModulesBoundaryTest {

    private static final ClassFileImporter IMPORTER = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS);

    @Test
    @DisplayName("starter-core: Mediator + 内存事件总线 + handler 扫描，无持久化层")
    void starterCoreOnlyAllowedDeps() {
        ArchitectureRules.starterCoreOnlyAllowedDeps()
                .check(IMPORTER.importPackages("com.orion.starter.autoconfigure",
                        "com.orion.starter.properties"));
    }

    @Test
    @DisplayName("starter-jpa: 叠加 Outbox/JPA 持久化，无 Redis 总线 / Redisson")
    void starterJpaOnlyAllowedDeps() {
        ArchitectureRules.starterJpaOnlyAllowedDeps()
                .check(IMPORTER.importPackages("com.orion.starter.jpa"));
    }
}
