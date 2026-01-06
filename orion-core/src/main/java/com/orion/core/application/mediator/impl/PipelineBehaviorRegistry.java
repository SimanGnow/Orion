package com.orion.core.application.mediator.impl;

import com.orion.core.application.mediator.PipelineBehavior;
import lombok.extern.slf4j.Slf4j;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Pipeline Behavior 注册器
 *
 * @author Orion Framework
 * @since 1.0
 */
@Slf4j
public class PipelineBehaviorRegistry {

    /**
     * 存储已注册的 Pipeline Behaviors
     */
    private final CopyOnWriteArrayList<PipelineBehavior<?, ?>> behaviors;

    /**
     * 构造函数
     */
    public PipelineBehaviorRegistry() {
        this.behaviors = new CopyOnWriteArrayList<>();
        log.debug("PipelineBehaviorRegistry initialized");
    }

    /**
     * 添加一个 Pipeline Behavior
     *
     * <p>Behaviors 按添加顺序执行。
     *
     * @param behavior 要添加的行为
     * @return 当前注册器实例，支持链式调用
     */
    public PipelineBehaviorRegistry addBehavior(PipelineBehavior<?, ?> behavior) {
        if (behavior == null) {
            throw new IllegalArgumentException("Pipeline behavior cannot be null");
        }

        behaviors.add(behavior);
        log.debug("Registered pipeline behavior: {} (total: {})",
                behavior.getClass().getSimpleName(),
                behaviors.size());

        return this;
    }

    /**
     * 获取所有已注册的 Pipeline Behaviors
     *
     * <p>返回不可变列表，防止外部修改。
     * 如需添加 Behavior，请使用 {@link #addBehavior(PipelineBehavior)}。
     *
     * @return 不可变的 Behavior 列表
     */
    public List<PipelineBehavior<?, ?>> getBehaviors() {
        return Collections.unmodifiableList(behaviors);
    }

    /**
     * 获取已注册的 Behavior 数量
     *
     * @return Behavior 数量
     */
    public int size() {
        return behaviors.size();
    }

    /**
     * 判断是否有已注册的 Behavior
     *
     * @return 如果没有任何 Behavior 返回 true
     */
    public boolean isEmpty() {
        return behaviors.isEmpty();
    }
}
