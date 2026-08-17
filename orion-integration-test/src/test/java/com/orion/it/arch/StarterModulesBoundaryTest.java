package com.orion.it.arch;

import com.orion.eventbus.kafka.config.KafkaConsumerAutoConfig;
import com.orion.eventbus.redis.config.RedisStreamConsumerAutoConfig;
import com.orion.starter.jpa.OrionJpaStarterReceiptInvokerAutoConfig;
import com.orion.starter.jpa.OrionProjectionAutoConfig;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfiguration;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P1-9 Step 1: starter 模块边界守卫（现状版）。
 *
 * <p>守卫意图：starter-core / starter-jpa 各自的依赖闭包符合「按需引入」承诺——
 * starter-core 不许触持久化层，starter-jpa 不许触 Redis 总线 / Redisson。
 * allow-list 精确到子包（{@code com.orion.starter.autoconfigure..} / {@code .properties..} /
 * {@code .jpa..}），防同族 starter 串层 import（例如 starter-core 不许 import starter-jpa）。</p>
 *
 * <p>starter-redis 无 main src（autoconfig 委托 orion-event-bus-redis + orion-lock-redis 模块 imports），
 * 其依赖边界由 event-bus-redis / lock-redis 各自的 BoundaryTest（{@link ModuleBoundaryTest} 及
 * P1-6 引入的规则）+ enforcer 守卫。本类<b>额外断言</b>「starter-redis 仍无 main classes」——
 * 一旦后续往 starter-redis 加 src 但没补对应 ArchRule，本断言即红，作为「该补规则」的提醒哨。</p>
 *
 * <p>orion-spring-boot-starter（聚合壳）同理无 main src。</p>
 */
@DisplayName("starter 模块边界守卫 (P1-9 Step 1)")
class StarterModulesBoundaryTest {

    private static final String RECEIPT_INVOKER_AUTO_CONFIGURATION =
            "com.orion.starter.jpa.OrionJpaStarterReceiptInvokerAutoConfig";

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

    /**
     * starter-redis 当前无 main classes（autoconfig 委托上游模块的 imports）。本断言钉死该现状：
     * 一旦后续加了 src 但没在本测试补对应 ArchRule，立即红——避免新增代码"逃过"边界守卫。
     */
    @Test
    @DisplayName("starter-redis: 仍无 main classes（添加 src 时必须同步补 ArchRule）")
    void starterRedisHasNoMainClassesYet() {
        JavaClasses classes = IMPORTER.importPackages("com.orion.starter.redis");
        assertThat(classes)
                .as("starter-redis 不应有 main src 类。若新增了 main 代码，请在 ArchitectureRules + "
                        + "StarterModulesBoundaryTest 中补 allow-list 规则后再来移除本断言。")
                .isEmpty();
    }

    /**
     * starter-kafka 当前无 main classes（纯聚合壳，autoconfig 委托 orion-event-bus-kafka 的 imports，2.1-K5）。
     * 本断言钉死该现状：一旦后续加了 src 但没补对应 ArchRule，立即红--避免新增代码"逃过"边界守卫
     *（验收③：starter-kafka 不 import 其他 starter 内部--无 main classes 即空集满足）。
     */
    @Test
    @DisplayName("starter-kafka: 仍无 main classes（添加 src 时必须同步补 ArchRule）")
    void starterKafkaHasNoMainClassesYet() {
        JavaClasses classes = IMPORTER.importPackages("com.orion.starter.kafka");
        assertThat(classes)
                .as("starter-kafka 不应有 main src 类。若新增了 main 代码，请在 ArchitectureRules + "
                        + "StarterModulesBoundaryTest 中补 allow-list 规则后再来移除本断言。")
                .isEmpty();
    }

    @Test
    @DisplayName("ReceivedEventConsumer 条件消费者排在 receipt invoker 装配之后")
    void receivedEventConsumerConditionsObserveTheReceiptInvokerAutoConfiguration() {
        AutoConfiguration projection = OrionProjectionAutoConfig.class
                .getAnnotation(AutoConfiguration.class);
        assertThat(Arrays.asList(projection.after()))
                .contains(OrionJpaStarterReceiptInvokerAutoConfig.class);

        assertThat(afterNames(RedisStreamConsumerAutoConfig.class))
                .contains(RECEIPT_INVOKER_AUTO_CONFIGURATION);
        assertThat(afterNames(KafkaConsumerAutoConfig.class))
                .contains(RECEIPT_INVOKER_AUTO_CONFIGURATION);
    }

    private static java.util.List<String> afterNames(Class<?> autoConfigurationType) {
        return Arrays.asList(autoConfigurationType
                .getAnnotation(AutoConfiguration.class)
                .afterName());
    }
}
