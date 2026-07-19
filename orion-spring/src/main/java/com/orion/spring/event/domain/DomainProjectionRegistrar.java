package com.orion.spring.event.domain;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.Event;
import com.orion.api.event.IntegrationEvent;
import com.orion.core.event.annotation.ProjectionProcess;
import com.orion.event.core.domain.DomainEventHandler;
import com.orion.event.core.domain.EventHandlerInvoker;
import com.orion.projection.LocalProjectionRegistrar;
import com.orion.projection.Projection;
import com.orion.projection.ProjectionDispatchPhase;
import com.orion.spring.event.projection.InTransactionProjectionDispatcher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 扫描 {@code @ProjectionProcess} bean，注册为领域投影（C2 重构为 {@link LocalProjectionRegistrar} 适配器）。
 *
 * <p>C2（ADR-0006 §2.6）：实现 {@link LocalProjectionRegistrar}。{@code @ProjectionProcess} 自动扫描经
 * {@link #register(Class, Projection)}（默认 {@link ProjectionDispatchPhase#AFTER_COMMIT}）路由到
 * {@link EventHandlerInvoker}（向后兼容，零行为变更）；同事务经
 * {@link #register(Class, Projection, ProjectionDispatchPhase)} 显式 {@link ProjectionDispatchPhase#IN_TRANSACTION}
 * opt-in 路由到 {@link InTransactionProjectionDispatcher}（独立注册表，命令事务内派发）。</p>
 *
 * <p><b>gate 1</b>：同 (eventType, projectionName) 不允许双 phase 绑定，注册期 fail-fast。</p>
 *
 * <p>P3-1a-2（ADR-0004 §2.4 #1，N1 收口）：{@code IntegrationEvent} 合并为 {@link DomainEvent} 子接口后，
 * {@code DomainEvent.class.isAssignableFrom(IntegrationEvent子类)} 变 true--本注册器在判定后加
 * {@code !IntegrationEvent.class.isAssignableFrom(paramType)} 优先排除集成事件，维持「领域投影仅注册领域事件」。
 * 集成事件投递仍由 {@code IntegrationEventData} 包装链走 {@code IntegrationEventHandlerInvoker}。</p>
 */
@Slf4j
@RequiredArgsConstructor
public class DomainProjectionRegistrar implements LocalProjectionRegistrar, SmartInitializingSingleton, ApplicationContextAware {

    private final EventHandlerInvoker eventHandlerInvoker;
    private final InTransactionProjectionDispatcher inTransactionDispatcher;
    private ApplicationContext applicationContext;

    /** gate 1: (eventType, projectionName) -> phase，原子检测双 phase 绑定（ConcurrentHashMap.putIfAbsent） */
    private final Map<String, ProjectionDispatchPhase> bindingRegistry = new ConcurrentHashMap<>();

    @Override
    public void setApplicationContext(ApplicationContext applicationContext) throws BeansException {
        this.applicationContext = applicationContext;
    }

    @Override
    public <E extends Event> void register(Class<E> eventType, Projection<E> projection, ProjectionDispatchPhase phase) {
        // 守卫（统一入口，覆盖两 phase）：同步投影仅注册领域事件，IntegrationEvent 子类型禁止
        // （站点 #1，ADR-0004 §2.4）。自动扫描已排除集成事件；本守卫拦编程式 IN_TRANSACTION/AFTER_COMMIT 绕过。
        if (IntegrationEvent.class.isAssignableFrom(eventType)) {
            throw new IllegalStateException(
                    "同步投影仅注册领域事件，IntegrationEvent 子类型禁止（站点 #1，ADR-0004 §2.4）："
                            + eventType.getName());
        }
        String key = bindingKey(eventType, projection.projectionName());
        // 原子 gate 1：putIfAbsent--首注册返回 null（追加）；同 key 同 phase 返回 existing=phase（幂等不追加）；
        // 同 key 异 phase 返回 existing≠phase（fail-fast）。并发相反 phase 不会同时通过（原子）。
        ProjectionDispatchPhase existing = bindingRegistry.putIfAbsent(key, phase);
        if (existing != null) {
            if (existing != phase) {
                throw new IllegalStateException(
                        "同 (eventType, projectionName) 不允许双 phase（gate 1 fail-fast）："
                                + key + " 已绑定 " + existing + "，尝试绑定 " + phase
                                + "（ADR-0006 §2.6 ProjectionDispatchPhase）");
            }
            // 同 key 同 phase：幂等，不重复追加（防重复执行）
            return;
        }
        // 首次注册：追加到 dispatcher/invoker
        if (phase == ProjectionDispatchPhase.IN_TRANSACTION) {
            inTransactionDispatcher.register(eventType, projection);
        } else {
            // AFTER_COMMIT -> EventHandlerInvoker（向后兼容，零行为变更）
            eventHandlerInvoker.registerHandler(eventType, toDomainEventHandler(projection));
        }
        log.info("注册投影: {} phase={} eventType={}", projection.projectionName(), phase, eventType.getSimpleName());
    }

    @Override
    public void afterSingletonsInstantiated() {
        String[] beanNames = applicationContext.getBeanNamesForAnnotation(ProjectionProcess.class);
        for (String beanName : beanNames) {
            Object bean = applicationContext.getBean(beanName);
            // 兼容 CGLIB 代理类，使用用户类
            Class<?> userClass = AopUtils.getTargetClass(bean);

            for (Method method : userClass.getDeclaredMethods()) {
                if (!method.getName().equals("on")) continue;
                if (method.getParameterCount() != 1) continue;
                if (!Modifier.isPublic(method.getModifiers())) continue;

                Class<?> paramType = method.getParameterTypes()[0];
                // P3-1a-2 N1 收口（站点 #1）：仅注册领域事件子类型，集成事件优先排除（合并后 IntegrationEvent IS-A DomainEvent）
                if (!DomainEvent.class.isAssignableFrom(paramType)) continue;
                if (IntegrationEvent.class.isAssignableFrom(paramType)) continue;

                Method invokable;
                try {
                    invokable = userClass.getMethod(method.getName(), method.getParameterTypes());
                } catch (NoSuchMethodException e) {
                    log.warn("跳过无法访问的方法: {}.{}", userClass.getSimpleName(), method.getName());
                    continue;
                }
                invokable.setAccessible(true);

                // C2: 构造 Projection 适配器，经 register 默认 AFTER_COMMIT 路由到 EventHandlerInvoker（向后兼容）
                registerProjectionAdapter(userClass, bean, invokable, paramType);
            }
        }
    }

    /**
     * 构造 {@link Projection} 适配器（on(Event) -> 反射调用原 on(DomainEvent) 方法），经
     * {@link #register(Class, Projection)} 默认 {@link ProjectionDispatchPhase#AFTER_COMMIT} 注册。
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private void registerProjectionAdapter(Class<?> userClass, Object bean, Method invokable, Class<?> paramType) {
        Projection adapter = new Projection() {
            @Override
            public void on(Event event) {
                try {
                    invokable.invoke(bean, event);
                } catch (ReflectiveOperationException ex) {
                    throw new RuntimeException("调用投影方法失败: " + invokable, ex);
                }
            }

            @Override
            public String projectionName() {
                return userClass.getSimpleName();
            }

            @Override
            public String toString() {
                return "OnMethodProjection{" + userClass.getSimpleName() + "::on("
                        + paramType.getSimpleName() + ")}";
            }
        };
        register((Class) paramType, adapter);
    }

    /**
     * 把 {@link Projection} 适配为 {@link DomainEventHandler}（AFTER_COMMIT 经 EventHandlerInvoker 派发）。
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static DomainEventHandler<DomainEvent> toDomainEventHandler(Projection projection) {
        return event -> projection.on(event);
    }

    private static String bindingKey(Class<?> eventType, String projectionName) {
        return eventType.getName() + "#" + projectionName;
    }
}
