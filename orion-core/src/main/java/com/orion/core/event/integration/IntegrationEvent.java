package com.orion.core.event.integration;

import com.google.common.base.CaseFormat;
import com.orion.core.event.Event;
import com.orion.core.uid.policy.UuidGenerator;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.time.Instant;

import static com.orion.core.constans.Constant.EVENT_TOPIC_SUFFIX;
import static com.orion.core.constans.Constant.INTEGRATION_EVENT;
import static java.time.Instant.now;

/**
 * 集成事件基类
 *
 * <p>P3-1b：topic 解析已迁出为 {@link com.orion.event.core.integration.TopicResolver}（event-core），
 * 发布路径由 {@code RedisEventBus} 优先走 resolver、不命中再 fallback {@link #getTopic()}（ADR-0003 §2.2 裁决二）。
 * 本构造函数 {@link #generateTopic()} 保留为 legacy 兼容路径——旧子类构造期仍写 topic 字段，供 fallback 与
 * 不支持 resolver 注入的旧调用点使用。下一个大版本随类型合并（§7.1 受控步骤）退役。
 */
@Getter
public abstract class IntegrationEvent implements com.orion.api.event.IntegrationEvent, Event {
    /** 事件ID，不能为空 */
    private final String id;

    /** 主题/队列名称 */
    private final String topic;

    /** 事件产生时间 */
    private final Instant raisedAt;

    protected IntegrationEvent() {
        this.raisedAt = now();
        this.id = "iEvent-" + UuidGenerator.newShortUuid();
        this.topic = generateTopic();
    }

    /**
     * P3-1b @Deprecated：topic 解析已迁出到 {@link com.orion.event.core.integration.TopicResolver}。
     * 本私有路径仅在构造期写 topic 字段，作为 {@link RedisEventBus} 的 fallback 兜底维持旧子类行为等价
     * （api {@code @Subscribe} → legacy {@code core.@Subscribe} → 类名，类名最内层）。
     * 下一个大版本随类型合并退役；不要新写依赖此方法的代码。
     */
    @Deprecated
    private String generateTopic() {
        // P1-2: 同时检查新旧两套 @Subscribe（兼容期）
        String customTopic = resolveCustomTopic();
        if (StringUtils.isNotBlank(customTopic)) {
            return customTopic;
        }
        return generateDefaultTopic();
    }

    /**
     * P1-2: 优先使用新路径 {@code com.orion.api.annotation.Subscribe}，
     * 回退到旧路径 {@code com.orion.core.application.annotation.Subscribe}。
     */
    private String resolveCustomTopic() {
        com.orion.api.annotation.Subscribe newAnno =
                this.getClass().getAnnotation(com.orion.api.annotation.Subscribe.class);
        if (newAnno != null && StringUtils.isNotBlank(newAnno.value())) {
            return newAnno.value();
        }
        com.orion.core.application.annotation.Subscribe oldAnno =
                this.getClass().getAnnotation(com.orion.core.application.annotation.Subscribe.class);
        if (oldAnno != null && StringUtils.isNotBlank(oldAnno.value())) {
            return oldAnno.value();
        }
        return null;
    }

    private String generateDefaultTopic() {
        String className = this.getClass().getSimpleName();
        String prefix = StringUtils.substringBefore(className, INTEGRATION_EVENT);

        return CaseFormat.UPPER_CAMEL.to(CaseFormat.LOWER_UNDERSCORE, prefix) + EVENT_TOPIC_SUFFIX;
    }
}
