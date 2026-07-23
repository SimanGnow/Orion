package com.orion.spring.event.projection;

import com.orion.api.event.IntegrationEvent;
import com.orion.projection.Projection;
import com.orion.projection.ProjectionCheckpointStore;
import com.orion.projection.ProjectionIntegrationEventDataHandler;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.ApplicationContext;

import java.util.Map;

/**
 * C3a 生产接线：扫描所有 {@link Projection} bean，构造 {@link ProjectionIntegrationEventDataHandler}
 * 注册到 {@link IntegrationEventHandlerInvoker}（envelope-aware handler），实现异步投影接入集成消费链。
 *
 * <p>异步通道的注册器（与同步通道 {@code DomainProjectionRegistrar} 对称）：
 * 扫描 Projection bean -> 构造 handler -> registerEventDataHandler(eventType, handler) ->
 * invoker consume() 内同事务调用（received_event save 后）。</p>
 *
 * <p>opt-in：仅当 {@link ProjectionCheckpointStore} bean 存在时激活（无 checkpoint store -> 异步通道不装配）。
 * 镜像 ADR-0005 §2.4 消费能力边界。</p>
 *
 * @since 2.1-C3a
 */
@Slf4j
@RequiredArgsConstructor
public class AsyncProjectionRegistrar implements SmartInitializingSingleton {

    private final IntegrationEventHandlerInvoker invoker;
    private final ProjectionCheckpointStore checkpointStore;
    private final ApplicationContext applicationContext;

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void afterSingletonsInstantiated() {
        Map<String, Projection> projections = applicationContext.getBeansOfType(Projection.class);
        if (projections.isEmpty()) {
            log.debug("无 Projection bean，异步投影通道不注册");
            return;
        }

        for (Projection<?> projection : projections.values()) {
            Class<?> eventType = resolveEventType(projection);
            if (eventType == null || eventType == Object.class) {
                // 启动期 fail-fast：解析不到具体 IntegrationEvent -> 投影不会被命中，
                // invoker 会保存 received_event 后无 handler 返回 -> 事件被误判成功 -> 重投幂等跳过 -> 静默丢事件
                throw new IllegalStateException(
                        "异步投影[" + projection.getClass().getName() + "]事件类型解析失败"
                                + "（Projection<E extends IntegrationEvent> 泛型 E 未解析为具体类）"
                                + " -- 启动期 fail-fast（防 invoker 无 handler 静默成功 -> 幂等跳过 -> 丢事件）");
            }

            ProjectionIntegrationEventDataHandler handler =
                    new ProjectionIntegrationEventDataHandler(projection, checkpointStore);
            invoker.registerEventDataHandler((Class) eventType, handler);
            log.info("注册异步投影: {} eventType={} projectionName={}",
                    projection.getClass().getSimpleName(), eventType.getSimpleName(), projection.projectionName());
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Class<?> resolveEventType(Projection<?> projection) {
        // 从 Projection<E> 泛型参数解析事件类型
        Class<?> clazz = projection.getClass();
        java.lang.reflect.Type[] interfaces = clazz.getGenericInterfaces();
        for (java.lang.reflect.Type type : interfaces) {
            if (type instanceof java.lang.reflect.ParameterizedType pt) {
                if (pt.getRawType() == Projection.class) {
                    java.lang.reflect.Type arg = pt.getActualTypeArguments()[0];
                    if (arg instanceof Class) {
                        return (Class<?>) arg;
                    }
                }
            }
        }
        // fallback: 尝试 ResolvableType
        return org.springframework.core.ResolvableType.forClass(Projection.class, projection.getClass())
                .resolveGeneric(0);
    }
}
