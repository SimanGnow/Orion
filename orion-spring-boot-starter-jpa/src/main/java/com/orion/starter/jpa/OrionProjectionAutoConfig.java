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
 * + 本 starter 提供的 {@link IntegrationEventHandlerInvoker}；属性 {@code orion.projection.enabled}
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
 * <p><b>异步门控（条件与注入一致）</b>：
 * {@link IntegrationEventConsumer}（计划措辞 / ADR-0005 §2.4 消费边界）
 * + {@link IntegrationEventHandlerInvoker}（工厂方法真实依赖，{@link AsyncProjectionRegistrar} 构造需要）
 * + {@link ProjectionCheckpointStore}。
 * 仅有任意 {@code IntegrationEventConsumer} 实现、无 invoker 时：条件不命中 → 不装 registrar、启动成功
 * （不得在条件命中后因缺 invoker 启动失败）。</p>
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
    @ConditionalOnBean({
            IntegrationEventConsumer.class,
            IntegrationEventHandlerInvoker.class,
            ProjectionCheckpointStore.class
    })
    public AsyncProjectionRegistrar asyncProjectionRegistrar(
            IntegrationEventHandlerInvoker invoker,
            ProjectionCheckpointStore checkpointStore,
            ApplicationContext applicationContext) {
        return new AsyncProjectionRegistrar(invoker, checkpointStore, applicationContext);
    }
}
