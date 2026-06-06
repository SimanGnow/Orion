package com.orion.it.arch;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * P1-9 Step 1: example 模块边界守卫（现状版）。
 *
 * <p>守卫意图：四层 example 模块单向依赖——
 * domain ← application ← api ← bootstrap，
 * 每层只能依赖更内层 + 该层允许的外部基础设施。</p>
 *
 * <p>example-bootstrap 是装配层（@SpringBootApplication + starter），允许全栈依赖，
 * 故不在本测试覆盖范围内。</p>
 *
 * <p>example-domain 当前保留对 {@code com.orion.core..}（AggregateRoot / DomainRepository）+
 * {@code jakarta.persistence..}（@Entity）+ {@code org.springframework.data..}（Spring Data Repository）的依赖。
 * 这属 DDD 设计层耦合——{@code DomainRepository extends Spring Data Repository} 与
 * {@code Order extends AggregateRoot}（@MappedSuperclass）必然需要这些 API；摘除属 P2+
 * 框架重构（DomainRepository 去 Spring Data + AggregateRoot 拆 POJO + JPA 双层），
 * 不在 P1-9 范围内。</p>
 */
@DisplayName("example 模块边界守卫 (P1-9 Step 1)")
class ExampleModulesBoundaryTest {

    private static final ClassFileImporter IMPORTER = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS);

    @Test
    @DisplayName("example-domain: 仅 orion-core（DDD 抽象）+ jakarta.persistence + Spring Data + lombok")
    void exampleDomainOnlyAllowedDeps() {
        ArchitectureRules.exampleDomainOnlyAllowedDeps()
                .check(IMPORTER.importPackages("com.orion.example.domain"));
    }

    @Test
    @DisplayName("example-application: 仅 domain + Mediator/handler + jakarta.validation；禁 spring-web / jpa 实现 / redis 实现")
    void exampleApplicationOnlyAllowedDeps() {
        ArchitectureRules.exampleApplicationOnlyAllowedDeps()
                .check(IMPORTER.importPackages("com.orion.example.application"));
    }

    @Test
    @DisplayName("example-api: 仅 application + Spring Web；禁 jpa / redis 实现")
    void exampleApiOnlyAllowedDeps() {
        ArchitectureRules.exampleApiOnlyAllowedDeps()
                .check(IMPORTER.importPackages("com.orion.example.api"));
    }
}
