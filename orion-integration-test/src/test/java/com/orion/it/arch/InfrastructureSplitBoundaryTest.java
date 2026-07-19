package com.orion.it.arch;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

/**
 * P1-4: infrastructure 拆解后的模块边界守卫。
 */
@DisplayName("P1-4 infrastructure split 模块边界")
class InfrastructureSplitBoundaryTest {

    private static final ClassFileImporter IMPORTER = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS);

    @Test
    @DisplayName("orion-query-mongo: 仅 Mongo 查询工具依赖")
    void queryMongoOnlyAllowedDeps() {
        ArchitectureRules.queryMongoOnlyAllowedDeps()
                .check(IMPORTER.importPackages("com.orion.query.mongo"));
    }

    @Test
    @DisplayName("orion-query-jpa: 仅 QueryDSL/JPA 查询工具依赖（P1-5）")
    void queryJpaOnlyAllowedDeps() {
        ArchitectureRules.queryJpaOnlyAllowedDeps()
                .check(IMPORTER.importPackages("com.orion.query.jpa"));
    }

    @Test
    @DisplayName("orion-projection-jpa: 仅 projection-core + query-jpa + jakarta.persistence (2.1-C2)")
    void projectionJpaOnlyAllowedDeps() {
        ArchitectureRules.projectionJpaOnlyAllowedDeps()
                .check(IMPORTER.importPackages("com.orion.projection.jpa"));
    }

    @Test
    @DisplayName("orion-event-bus-inmemory: 仅内存事件总线依赖（P1-6）")
    void eventBusInmemoryOnlyAllowedDeps() {
        ArchitectureRules.eventBusInmemoryOnlyAllowedDeps()
                .check(IMPORTER.importPackages("com.orion.eventbus.inmemory"));
    }

    @Test
    @DisplayName("orion-lock-redis: 仅 Redisson 锁依赖，禁止 event/eventbus（P1-6）")
    void lockRedisOnlyAllowedDeps() {
        ArchitectureRules.lockRedisOnlyAllowedDeps()
                .check(IMPORTER.importPackages("com.orion.lock.redis"));
    }

    @Test
    @DisplayName("orion-event-bus-redis: 仅 Redis Stream 总线依赖，禁止 Redisson/lock（P1-6）")
    void eventBusRedisOnlyAllowedDeps() {
        ArchitectureRules.eventBusRedisOnlyAllowedDeps()
                .check(IMPORTER.importPackages("com.orion.eventbus.redis"));
    }

    @Test
    @DisplayName("orion-event-bus-kafka: 仅 Kafka 总线依赖，禁止 Redis/Redisson/lock（2.1-K1）")
    void eventBusKafkaOnlyAllowedDeps() {
        ArchitectureRules.eventBusKafkaOnlyAllowedDeps()
                .check(IMPORTER.importPackages("com.orion.eventbus.kafka"));
    }

    @Test
    @DisplayName("orion-spring: 禁止依赖 Boot / JPA / Redis 具体实现")
    void springAdapterNoConcreteInfraDeps() {
        ArchitectureRules.springAdapterNoConcreteInfraDeps()
                .check(IMPORTER.importPackages("com.orion.spring"));
    }

    @Test
    @DisplayName("orion-infrastructure: 仅剩 event/bus 残留实现")
    void infrastructureOnlyEventBusResidualDeps() {
        ArchitectureRules.infrastructureOnlyEventBusResidual()
                .check(IMPORTER.importPackages("com.orion.infrastructure"));
    }

    @Test
    @DisplayName("orion-infrastructure: 所有类必须位于 event.bus 包")
    void infrastructureOnlyEventBusResidualClasses() {
        classes()
                .should().resideInAPackage("com.orion.infrastructure.event.bus..")
                .as("orion-infrastructure should only retain event/bus/* before P1-6")
                .check(IMPORTER.importPackages("com.orion.infrastructure"));
    }
}
