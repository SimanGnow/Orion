package com.orion.starter.jpa;

import com.orion.event.core.integration.IntegrationEventConsumer;
import com.orion.projection.ProjectionCheckpointStore;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
import com.orion.spring.event.projection.AsyncProjectionRegistrar;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;

/**
 * C3a/C5 异步投影自动装配（独立 AutoConfig，避免同类 @ConditionalOnBean 顺序敏感）。
 *
 * <p><b>C5 方案 A（并入 starter-jpa）</b>：不新建 {@code starter-projection}。
 * 异步通道 opt-in = 业务引入 {@code orion-projection-jpa}（提供 {@link ProjectionCheckpointStore}）
 * + 本 starter 提供的 {@link IntegrationEventConsumer}；属性 {@code orion.projection.enabled}
 * 默认 true，显式 false 关闭。</p>
 *
 * <p>Orion 流程禁止同一 AutoConfig 内 @ConditionalOnBean 引用本类 bean。
 * 排序硬约束：
 * <ul>
 *   <li>{@code after = OrionJpaStarterAutoConfig}：{@link IntegrationEventHandlerInvoker} 先装配</li>
 *   <li>{@code afterName = OrionProjectionJpaAutoConfig}：{@link ProjectionCheckpointStore}
 *       先于本类求值——否则 {@code @ConditionalOnBean(ProjectionCheckpointStore)}
 *       在 store 定义之前求值会漏装 registrar（生产静默不投影）</li>
 * </ul>
 * </p>
 *
 * <p>异步门控：{@link IntegrationEventConsumer}（消费/幂等边界，ADR-0005 §2.4 镜像）
 * + {@link ProjectionCheckpointStore} 同时存在才装 {@link AsyncProjectionRegistrar}。
 * 无 starter-jpa / 无 ReceivedEventRepository → 无 invoker → 异步不激活；同步投影仍走既有链。</p>
 *
 * @since 2.1-C3a
 */
@AutoConfiguration(
        after = OrionJpaStarterAutoConfig.class,
        afterName = "com.orion.projection.jpa.config.OrionProjectionJpaAutoConfig"
)
@ConditionalOnProperty(prefix = "orion.projection", name = "enabled", havingValue = "true", matchIfMissing = true)
public class OrionProjectionAutoConfig {

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean({IntegrationEventConsumer.class, ProjectionCheckpointStore.class})
    public AsyncProjectionRegistrar asyncProjectionRegistrar(
            IntegrationEventHandlerInvoker invoker,
            ProjectionCheckpointStore checkpointStore,
            ApplicationContext applicationContext) {
        // 方法参数用具体 invoker：AsyncProjectionRegistrar 构造需要该类型；
        // 类级门控用 IntegrationEventConsumer 接口，满足 C5 验收③ / 计划措辞。
        return new AsyncProjectionRegistrar(invoker, checkpointStore, applicationContext);
    }
}
