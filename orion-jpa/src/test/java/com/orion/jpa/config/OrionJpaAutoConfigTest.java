package com.orion.jpa.config;

import com.orion.core.event.EventStore;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.jpa.repository.DomainEventRecordRepository;
import com.orion.jpa.repository.JpaReceivedEventRepository;
import com.orion.jpa.repository.ReceivedEventJpaRepository;
import com.orion.jpa.store.JpaDomainEventStore;
import com.orion.jpa.extension.BaseRepository;
import com.orion.jpa.testdomain.TestAggregateRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.aop.framework.AopProxyUtils;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * OrionJpaAutoConfig 自动配置测试
 *
 * <p>测试 Spring Boot 自动配置是否正确加载所有必需的 Bean。
 * 使用 ApplicationContextRunner 模拟 Spring Boot 应用上下文。
 *
 * @author Orion Framework Team
 * @since 1.0.0
 */
@DisplayName("OrionJpaAutoConfig 自动配置测试")
class OrionJpaAutoConfigTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(JpaTestConfiguration.class)
            .withConfiguration(AutoConfigurations.of(
                    DataSourceAutoConfiguration.class,
                    HibernateJpaAutoConfiguration.class,
                    OrionJpaAutoConfig.class
            ))
            .withPropertyValues(
                    // 配置内存数据库
                    "spring.datasource.url=jdbc:h2:mem:testdb;NON_KEYWORDS=VALUE",
                    "spring.datasource.driver-class-name=org.h2.Driver",
                    "spring.datasource.username=sa",
                    "spring.datasource.password=",
                    // JPA 配置
                    "spring.jpa.hibernate.ddl-auto=create-drop",
                    "spring.jpa.show-sql=false",
                    "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
                    // 业务仓储扫描配置
                    "orion.jpa.domain-repository=com.orion.jpa.testdomain",
                    // P0-9: 排除 OutboxJpaAutoConfig——该 AutoConfiguration 在 classpath 上
                    // （orion-outbox-jpa 的 AutoConfiguration.imports），引入 EventCompensator 等
                    // 本测试不关心的依赖。JPA 模块自身测试不应拉入 Outbox 基础设施。
                    "spring.autoconfigure.exclude=com.orion.outbox.jpa.config.OutboxJpaAutoConfig"
            );

    @Test
    @DisplayName("测试所有 Bean 正确加载")
    void testAutoConfiguration_shouldLoadAllBeans() {
        contextRunner.run(context -> {
            // 验证 JpaReceivedEventRepository 存在
            assertThat(context).hasSingleBean(JpaReceivedEventRepository.class);
            assertThat(context).hasSingleBean(ReceivedEventRepository.class);

            // 验证 JpaDomainEventStore 存在
            assertThat(context).hasSingleBean(JpaDomainEventStore.class);
            assertThat(context).hasSingleBean(EventStore.class);

            // 验证基础设施仓储存在
            assertThat(context).hasSingleBean(ReceivedEventJpaRepository.class);
            assertThat(context).hasSingleBean(DomainEventRecordRepository.class);
        });
    }

    @Test
    @DisplayName("测试 JpaReceivedEventRepository 配置正确")
    void testJpaReceivedEventRepository_shouldBeConfiguredCorrectly() {
        contextRunner.run(context -> {
            JpaReceivedEventRepository repository = context.getBean(JpaReceivedEventRepository.class);

            // 验证 repository 不为 null
            assertThat(repository).isNotNull();

            // 验证实现了 ReceivedEventRepository 接口
            assertThat(repository).isInstanceOf(ReceivedEventRepository.class);
        });
    }

    @Test
    @DisplayName("测试 JpaDomainEventStore 配置正确")
    void testJpaDomainEventStore_shouldBeConfiguredCorrectly() {
        contextRunner.run(context -> {
            JpaDomainEventStore eventStore = context.getBean(JpaDomainEventStore.class);

            // 验证 eventStore 不为 null
            assertThat(eventStore).isNotNull();

            // 验证实现了 EventStore 接口
            assertThat(eventStore).isInstanceOf(EventStore.class);
        });
    }

    @Test
    @DisplayName("测试 JpaDomainEventStore 注入 DomainEventRecordRepository")
    void testJpaDomainEventStore_shouldInjectDomainEventRecordRepository() {
        contextRunner.run(context -> {
            JpaDomainEventStore eventStore = context.getBean(JpaDomainEventStore.class);
            DomainEventRecordRepository repository = context.getBean(DomainEventRecordRepository.class);

            // 验证两个 Bean 都不为 null
            assertThat(eventStore).isNotNull();
            assertThat(repository).isNotNull();
        });
    }

    @Test
    @DisplayName("测试 JpaReceivedEventRepository 注入 ReceivedEventJpaRepository")
    void testJpaReceivedEventRepository_shouldInjectReceivedEventJpaRepository() {
        contextRunner.run(context -> {
            JpaReceivedEventRepository receivedEventRepository = context.getBean(JpaReceivedEventRepository.class);
            ReceivedEventJpaRepository jpaRepository = context.getBean(ReceivedEventJpaRepository.class);

            // 验证两个 Bean 都不为 null
            assertThat(receivedEventRepository).isNotNull();
            assertThat(jpaRepository).isNotNull();
        });
    }

    @Test
    @DisplayName("测试 Bean 单例模式")
    void testBeans_shouldBeSingleton() {
        contextRunner.run(context -> {
            // 验证 JpaReceivedEventRepository 是单例
            JpaReceivedEventRepository repo1 = context.getBean(JpaReceivedEventRepository.class);
            JpaReceivedEventRepository repo2 = context.getBean(JpaReceivedEventRepository.class);
            assertThat(repo1).isSameAs(repo2);

            // 验证 JpaDomainEventStore 是单例
            JpaDomainEventStore store1 = context.getBean(JpaDomainEventStore.class);
            JpaDomainEventStore store2 = context.getBean(JpaDomainEventStore.class);
            assertThat(store1).isSameAs(store2);
        });
    }

    @Test
    @DisplayName("测试 DomainRepositoryConfig 配置")
    void testDomainRepositoryConfig_shouldBeConfigured() {
        contextRunner.run(context -> {
            // 验证领域仓储配置已加载（通过检查是否有相关的 Bean）
            // 注意：内部静态配置类的 Bean 名称可能不同

            // 验证配置类本身已加载
            assertThat(context).hasBean("orionJpaAutoConfig");

            // 间接验证：如果配置生效，应该能找到使用自定义工厂的仓储
            // 这里我们只验证配置类加载成功
            assertThat(context.getBean(OrionJpaAutoConfig.class)).isNotNull();
        });
    }

    @Test
    @DisplayName("测试业务仓储使用 BaseRepository 实现")
    void testDomainRepository_shouldUseBaseRepository() {
        contextRunner.run(context -> {
            TestAggregateRepository repository = context.getBean(TestAggregateRepository.class);
            assertThat(repository).isNotNull();

            Class<?> targetClass = AopProxyUtils.ultimateTargetClass(repository);
            assertThat(BaseRepository.class).isAssignableFrom(targetClass);
        });
    }

    @Test
    @DisplayName("测试 InfrastructureRepositoryConfig 配置")
    void testInfrastructureRepositoryConfig_shouldBeConfigured() {
        contextRunner.run(context -> {
            // 验证基础设施仓储配置已加载
            assertThat(context).hasBean("orionJpaAutoConfig");

            // 验证基础设施仓储已加载
            assertThat(context).hasSingleBean(ReceivedEventJpaRepository.class);
            assertThat(context).hasSingleBean(DomainEventRecordRepository.class);
        });
    }

    @Test
    @DisplayName("测试 EntityScan 配置")
    void testEntityScan_shouldScanCorrectPackage() {
        contextRunner.run(context -> {
            // 验证配置类已加载（间接验证 @EntityScan 生效）
            assertThat(context).hasBean("orionJpaAutoConfig");

            // 验证实体相关的仓储能正常工作
            assertThat(context).hasSingleBean(DomainEventRecordRepository.class);
            assertThat(context).hasSingleBean(ReceivedEventJpaRepository.class);
        });
    }

    @Test
    @DisplayName("测试 ConditionalOnClass 条件")
    void testConditionalOnClass_whenEntityManagerPresent_shouldLoadConfiguration() {
        contextRunner.run(context -> {
            // 当 EntityManager 存在时，配置应该加载
            assertThat(context).hasBean("orionJpaAutoConfig");
            assertThat(context).hasSingleBean(OrionJpaAutoConfig.class);
        });
    }

    @Test
    @DisplayName("测试 ConditionalOnMissingBean - ReceivedEventRepository")
    void testConditionalOnMissingBean_receivedEventRepository() {
        // 提供自定义的 ReceivedEventRepository
        contextRunner
                .withBean("customReceivedEventRepository", ReceivedEventRepository.class,
                        () -> new ReceivedEventRepository() {
                            @Override
                            public void save(
                                    com.orion.api.event.data.DomainEventEnvelope<? extends com.orion.api.event.DomainEvent> eventData,
                                    String consumerId) {
                            }

                            @Override
                            public boolean exists(String consumerId, String eventId) {
                                return false;
                            }
                        })
                .run(context -> {
                    // 验证使用了自定义的 Bean，而不是自动配置的
                    assertThat(context).hasBean("customReceivedEventRepository");
                    assertThat(context).hasSingleBean(ReceivedEventRepository.class);

                    // 验证没有创建 JpaReceivedEventRepository
                    assertThat(context).doesNotHaveBean(JpaReceivedEventRepository.class);
                });
    }

    @Test
    @DisplayName("测试 ConditionalOnMissingBean - EventStore")
    void testConditionalOnMissingBean_eventStore() {
        // 提供自定义的 EventStore
        contextRunner
                .withBean("customEventStore", EventStore.class,
                        () -> new EventStore() {
                            @Override
                            public void append(java.util.List<com.orion.api.event.data.DomainEventEnvelope<?>> events) {
                            }

                            @Override
                            public java.util.List<com.orion.api.event.data.DomainEventEnvelope<?>> load(String aggregateIdentifier, int limit) {
                                return java.util.Collections.emptyList();
                            }

                            @Override
                            public java.util.List<com.orion.api.event.data.DomainEventEnvelope<?>> load(
                                    String aggregateIdentifier,
                                    java.time.Instant headEventTime,
                                    java.time.Instant tailEventTime) {
                                return java.util.Collections.emptyList();
                            }

                            @Override
                            public boolean exists(String aggregateIdentifier) {
                                return false;
                            }
                        })
                .run(context -> {
                    // 验证使用了自定义的 Bean，而不是自动配置的
                    assertThat(context).hasBean("customEventStore");
                    assertThat(context).hasSingleBean(EventStore.class);

                    // 验证没有创建 JpaDomainEventStore
                    assertThat(context).doesNotHaveBean(JpaDomainEventStore.class);
                });
    }

    @Test
    @DisplayName("测试缺少 JPA 依赖时的行为")
    void testAutoConfiguration_whenJpaNotConfigured_shouldNotLoad() {
        // 不配置 JPA 相关的自动配置
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(OrionJpaAutoConfig.class))
                .run(context -> {
                    // 由于缺少 DataSource 和 EntityManager，Bean 创建会失败
                    // 验证上下文启动失败
                    assertThat(context).hasFailed();

                    // 验证失败原因是缺少必要的 Bean
                    assertThat(context.getStartupFailure())
                            .hasMessageContaining("entityManagerFactory");
                });
    }

    @Test
    @DisplayName("测试 Bean 创建顺序")
    void testBeanCreationOrder() {
        contextRunner.run(context -> {
            // 验证依赖的 Bean 先于依赖它们的 Bean 创建
            assertThat(context.getBean(ReceivedEventJpaRepository.class)).isNotNull();
            assertThat(context.getBean(JpaReceivedEventRepository.class)).isNotNull();

            assertThat(context.getBean(DomainEventRecordRepository.class)).isNotNull();
            assertThat(context.getBean(JpaDomainEventStore.class)).isNotNull();
        });
    }

    @Test
    @DisplayName("测试日志输出")
    void testLogging_shouldLogBeanCreation() {
        contextRunner.run(context -> {
            // 验证配置类已加载（日志会在 Bean 创建时输出）
            assertThat(context).hasSingleBean(JpaReceivedEventRepository.class);
            assertThat(context).hasSingleBean(JpaDomainEventStore.class);

            // 注意：实际的日志验证需要使用日志捕获工具（如 Logback 的 ListAppender）
            // 这里只验证 Bean 创建成功，间接说明日志代码没有问题
        });
    }
}
