package com.orion.projection.jpa;

import com.orion.projection.ProjectionCheckpointStore;
import com.orion.projection.jpa.config.OrionProjectionJpaAutoConfig;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * C5 followup #1 P2：store 层 {@code orion.projection.enabled} 与
 * {@code @ConditionalOnMissingBean(ProjectionCheckpointStore)} 证据。
 */
@DisplayName("C5：OrionProjectionJpaAutoConfig store 门控")
class ProjectionJpaStoreAutoConfigTest {

    private final ApplicationContextRunner base = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(OrionProjectionJpaAutoConfig.class))
            .withBean(EntityManagerFactory.class, () -> mock(EntityManagerFactory.class))
            .withBean(EntityManager.class, () -> mock(EntityManager.class));

    @Test
    @DisplayName("enabled 默认 + EMF → 装配 JpaProjectionCheckpointStore")
    void registersDefaultStoreWhenEnabled() {
        base.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(ProjectionCheckpointStore.class);
            assertThat(context.getBean(ProjectionCheckpointStore.class))
                    .isInstanceOf(JpaProjectionCheckpointStore.class);
        });
    }

    @Test
    @DisplayName("orion.projection.enabled=false → 不创建 ProjectionCheckpointStore")
    void propertyDisablesJpaStore() {
        base.withPropertyValues("orion.projection.enabled=false")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(ProjectionCheckpointStore.class);
                    assertThat(context).doesNotHaveBean(JpaProjectionCheckpointStore.class);
                });
    }

    @Test
    @DisplayName("用户自定义 ProjectionCheckpointStore → 默认 JPA store 退让")
    void customStoreBacksOffDefault() {
        ProjectionCheckpointStore custom = mock(ProjectionCheckpointStore.class);
        base.withBean(ProjectionCheckpointStore.class, () -> custom)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(ProjectionCheckpointStore.class);
                    assertThat(context.getBean(ProjectionCheckpointStore.class)).isSameAs(custom);
                    assertThat(context).doesNotHaveBean(JpaProjectionCheckpointStore.class);
                });
    }
}
