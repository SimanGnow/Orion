package com.orion.core.event.integration;

import com.google.common.base.CaseFormat;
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
 * 本构造函数 {@link #generateTopic()} 保留 topic 字段的构造期初始化，供 resolver 未命中时的
 * {@link #getTopic()} fallback 使用。它只识别 API {@code @Subscribe}；未标注时按类名推断。
 */
@Getter
public abstract class IntegrationEvent implements com.orion.api.event.IntegrationEvent {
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
     * 本私有路径仅在构造期写 topic 字段，作为 {@link RedisEventBus} 的 fallback 兜底；解析顺序为
     * API {@code @Subscribe} → 类名。
     */
    @Deprecated
    private String generateTopic() {
        String customTopic = resolveCustomTopic();
        if (StringUtils.isNotBlank(customTopic)) {
            return customTopic;
        }
        return generateDefaultTopic();
    }

    private String resolveCustomTopic() {
        com.orion.api.annotation.Subscribe annotation =
                this.getClass().getAnnotation(com.orion.api.annotation.Subscribe.class);
        if (annotation != null && StringUtils.isNotBlank(annotation.value())) {
            return annotation.value();
        }
        return null;
    }

    private String generateDefaultTopic() {
        String className = this.getClass().getSimpleName();
        String prefix = StringUtils.substringBefore(className, INTEGRATION_EVENT);

        return CaseFormat.UPPER_CAMEL.to(CaseFormat.LOWER_UNDERSCORE, prefix) + EVENT_TOPIC_SUFFIX;
    }
}
