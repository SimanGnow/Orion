package com.orion.projection.jpa.config;

import com.orion.projection.ProjectionCheckpointStore;
import com.orion.projection.jpa.JpaProjectionCheckpointStore;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Bean;

/**
 * C3a 投影 JPA 自动装配：{@code ProjectionCheckpointEntity} 扫描 + {@link JpaProjectionCheckpointStore}。
 *
 * <p>opt-in：classpath 含 {@code orion-projection-jpa} 且存在 {@link EntityManagerFactory} 时装配。
 * starter-jpa 的 {@code OrionProjectionAutoConfig} 在 {@link ProjectionCheckpointStore} bean 出现后
 * 才装配 {@code AsyncProjectionRegistrar}。</p>
 *
 * @since 2.1-C3a
 */
@AutoConfiguration
@ConditionalOnClass({EntityManager.class, JpaProjectionCheckpointStore.class})
@EntityScan(basePackages = "com.orion.projection.jpa")
public class OrionProjectionJpaAutoConfig {

    @Bean
    @ConditionalOnMissingBean(ProjectionCheckpointStore.class)
    @ConditionalOnBean(EntityManagerFactory.class)
    public ProjectionCheckpointStore jpaProjectionCheckpointStore(EntityManager entityManager) {
        return new JpaProjectionCheckpointStore(entityManager);
    }
}
