package com.orion.spring.event.projection;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;
import com.orion.projection.Projection;
import com.orion.projection.ProjectionCheckpointStore;
import com.orion.projection.ProjectionReceivedEventHandler;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.ApplicationContext;
import org.springframework.core.ResolvableType;

import java.util.Map;

/**
 * U4 生产接线：扫描所有 {@link Projection} bean，构造 {@link ProjectionReceivedEventHandler}
 * 注册到 {@link ReceivedEventHandlerInvoker}，实现异步投影接入中立 broker 消费链。
 *
 * <p>异步通道的注册器（与同步通道 {@code DomainProjectionRegistrar} 对称）：
 * 扫描 Projection bean -> 构造 handler -> registerHandler(eventType, handler) ->
 * invoker consume() 内同事务调用（received_event save 后）。</p>
 *
 * <p><b>事件类型硬约束</b>（C3a 静默漏投影修复）：resolved event type 必须是<b>具体的</b>
 * {@link DomainEvent} 实现类，并显式声明 {@link Published} 为
 * {@link Delivery#DISTRIBUTED}。LOCAL_FIRST 的两条腿只能共享 payload handler，不能注册这里的
 * broker-only handler。invoker 按 payload.getClass()
 * 精确查表，非具体 DomainEvent 类型的注册永远不会被命中 -> invoker 无 handler 静默成功 ->
 * 幂等跳过 -> 丢事件。启动期 fail-fast 拒绝以下情况：
 * <ul>
 *   <li>泛型解析失败（null / Object）</li>
 *   <li>{@code Projection<DomainEvent>}（接口本身）</li>
 *   <li>未标注或仅本地 {@code @Published} 的事件</li>
 *   <li>抽象类（无法实例化为 payload）</li>
 * </ul>
 *
 * @since 2.1-C3a
 */
@Slf4j
@RequiredArgsConstructor
public class AsyncProjectionRegistrar implements SmartInitializingSingleton {

    private final ReceivedEventHandlerInvoker invoker;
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
            validateEventType(projection, eventType);

            ProjectionReceivedEventHandler handler =
                    new ProjectionReceivedEventHandler(projection, checkpointStore);
            invoker.registerHandler((Class) eventType, handler);
            log.info("注册异步投影: {} eventType={} projectionName={}",
                    projection.getClass().getSimpleName(), eventType.getSimpleName(), projection.projectionName());
        }
    }

    /**
     * 校验事件类型：必须是具体且显式发布到 broker 的 DomainEvent。
     * 非具体类型 -> 启动期 fail-fast（防 invoker 无 handler 静默成功 -> 幂等跳过 -> 丢事件）。
     */
    private void validateEventType(Projection<?> projection, Class<?> eventType) {
        if (eventType == null || eventType == Object.class) {
            throw new IllegalStateException(
                    "异步投影[" + projection.getClass().getName() + "]事件类型解析失败"
                            + "（Projection<E extends DomainEvent> 泛型 E 未解析为具体类）"
                            + " -- 启动期 fail-fast");
        }
        if (!DomainEvent.class.isAssignableFrom(eventType)) {
            throw new IllegalStateException(
                    "异步投影[" + projection.getClass().getName() + "]事件类型 " + eventType.getName()
                            + " 不是 DomainEvent（异步通道仅消费 DomainEvent）"
                            + " -- 启动期 fail-fast（invoker 按具体 DomainEvent payload 查表）");
        }
        if (eventType == DomainEvent.class || eventType.isInterface()) {
            throw new IllegalStateException(
                    "异步投影[" + projection.getClass().getName() + "]事件类型 " + eventType.getName() + " 是接口"
                            + "（需具体子类如 OrderCreatedEvent）-- 启动期 fail-fast"
                            + "（invoker 按 payload.getClass() 精确查表，接口本身不会被命中）");
        }
        if (java.lang.reflect.Modifier.isAbstract(eventType.getModifiers())) {
            throw new IllegalStateException(
                    "异步投影[" + projection.getClass().getName() + "]事件类型 " + eventType.getName()
                            + " 是抽象类（需具体子类）-- 启动期 fail-fast"
                            + "（invoker 按 payload.getClass() 精确查表，抽象类不会被命中）");
        }
        Published published = eventType.getAnnotation(Published.class);
        if (published == null) {
            throw new IllegalStateException(
                    "异步投影[" + projection.getClass().getName() + "]事件类型 " + eventType.getName()
                            + " 未声明 @Published -- 启动期 fail-fast");
        }
        if (published.delivery() == Delivery.LOCAL) {
            throw new IllegalStateException(
                    "异步投影[" + projection.getClass().getName() + "]事件类型 " + eventType.getName()
                            + " delivery=LOCAL，不能注册 broker-only handler -- 启动期 fail-fast");
        }
        if (published.delivery() == Delivery.LOCAL_FIRST) {
            throw new IllegalStateException(
                    "异步投影[" + projection.getClass().getName() + "]事件类型 " + eventType.getName()
                            + " delivery=LOCAL_FIRST，不能注册 broker-only handler -- 启动期 fail-fast");
        }
        if (published.topic().isBlank()) {
            throw new IllegalStateException(
                    "异步投影[" + projection.getClass().getName() + "]事件类型 " + eventType.getName()
                            + " @Published.topic 为空 -- 启动期 fail-fast");
        }
    }

    private Class<?> resolveEventType(Projection<?> projection) {
        Class<?> clazz = projection.getClass();
        // 从 Projection<E> 泛型参数解析事件类型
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
        // 回退：ResolvableType。
        return ResolvableType.forClass(Projection.class, projection.getClass())
                .resolveGeneric(0);
    }
}
