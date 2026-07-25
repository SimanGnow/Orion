package com.orion.projection.jpa.config;

import com.orion.projection.ProjectionCheckpointStore;
import com.orion.projection.jpa.JpaProjectionCheckpointStore;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Bean;

/**
 * C3a/C5 投影 JPA 自动装配：{@code ProjectionCheckpointEntity} 扫描 + {@link JpaProjectionCheckpointStore}。
 *
 * <p><b>C5 opt-in（方案 A）</b>：
 * <ul>
 *   <li>主门：classpath 含 {@code orion-projection-jpa}（本模块 imports 自激活；
 *       {@code starter-jpa} <b>不</b>传递本依赖，2.0-GA 仅 starter-jpa 不受影响）</li>
 *   <li>属性：{@code orion.projection.enabled} 默认 true（matchIfMissing）；显式 false 关闭</li>
 *   <li>运行：须有 {@link EntityManagerFactory}</li>
 *   <li>兜让：{@code @ConditionalOnMissingBean(ProjectionCheckpointStore)}</li>
 * </ul>
 * {@code afterName=HibernateJpaAutoConfiguration} 保证 EMF 先于本类求值。
 * starter-jpa 的 {@code OrionProjectionAutoConfig} 须 {@code afterName} 本类。</p>
 *
 * @since 2.1-C3a
 */
@AutoConfiguration(afterName = {
        "org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration"
})
@ConditionalOnClass({EntityManager.class, JpaProjectionCheckpointStore.class})
@ConditionalOnProperty(prefix = "orion.projection", name = "enabled", havingValue = "true", matchIfMissing = true)
@EntityScan(basePackages = "com.orion.projection.jpa")
public class OrionProjectionJpaAutoConfig {

    @Bean
    @ConditionalOnMissingBean(ProjectionCheckpointStore.class)
    @ConditionalOnBean(EntityManagerFactory.class)
    public ProjectionCheckpointStore jpaProjectionCheckpointStore(EntityManager entityManager) {
        return new JpaProjectionCheckpointStore(entityManager);
    }
}
