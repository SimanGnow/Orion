package com.orion.starter.jpa;

import com.orion.projection.ProjectionCheckpointStore;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
import com.orion.spring.event.projection.AsyncProjectionRegistrar;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;

/**
 * C3a 异步投影自动装配（独立 AutoConfig，避免同类 @ConditionalOnBean 顺序敏感）。
 *
 * <p>Orion 流程禁止同一 AutoConfig 内 @ConditionalOnBean 引用本类 bean。
 * 本类 {@code @AutoConfiguration(after = OrionJpaStarterAutoConfig.class)} 确保
 * {@link IntegrationEventHandlerInvoker}（由 OrionJpaStarterAutoConfig 定义）先于本类装配。</p>
 *
 * <p>opt-in：仅当 {@link IntegrationEventHandlerInvoker}（有 ReceivedEventRepository）+
 * {@link ProjectionCheckpointStore} 同时存在时装配 {@link AsyncProjectionRegistrar}。</p>
 *
 * @since 2.1-C3a
 */
@AutoConfiguration(after = OrionJpaStarterAutoConfig.class)
public class OrionProjectionAutoConfig {

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean({IntegrationEventHandlerInvoker.class, ProjectionCheckpointStore.class})
    public AsyncProjectionRegistrar asyncProjectionRegistrar(
            IntegrationEventHandlerInvoker invoker,
            ProjectionCheckpointStore checkpointStore,
            ApplicationContext applicationContext) {
        return new AsyncProjectionRegistrar(invoker, checkpointStore, applicationContext);
    }
}
