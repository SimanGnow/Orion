package com.orion.it.arch;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

/**
 * 适配器模块边界守卫：每个 adapter 模块只许依赖自己那层的技术栈。
 *
 * <p>P1-4/P1-5/P1-6 拆分期以 {@code InfrastructureSplitBoundaryTest} 之名建立；SR-2 退役
 * {@code orion-infrastructure} 后 split 语境消失，两个 infra 残留专用例随壳删除，其余用例
 * 作为长期边界守卫保留并更名。</p>
 */
@DisplayName("适配器模块边界")
class AdapterModulesBoundaryTest {

    private static final ClassFileImporter IMPORTER = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS);

    @Test
    @DisplayName("orion-query-mongo: 仅 Mongo 查询工具依赖")
    void queryMongoOnlyAllowedDeps() {
        ArchitectureRules.queryMongoOnlyAllowedDeps()
                .check(IMPORTER.importPackages("com.orion.query.mongo"));
    }

    @Test
    @DisplayName("orion-projection-jpa: 仅 projection-core + 直接 JPA/Boot API (2.1-C2)")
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
    @DisplayName("orion-event-codec-gson: 仅 API/event-core/Gson/JDK 依赖")
    void eventCodecGsonOnlyAllowedDeps() {
        ArchitectureRules.eventCodecGsonOnlyAllowedDeps()
                .check(IMPORTER.importPackages("com.orion.event.codec.gson"));
    }

    @Test
    @DisplayName("orion-spring: 禁止依赖 Boot / JPA / Redis 具体实现")
    void springAdapterNoConcreteInfraDeps() {
        ArchitectureRules.springAdapterNoConcreteInfraDeps()
                .check(IMPORTER.importPackages("com.orion.spring"));
    }
}
