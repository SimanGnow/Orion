package com.orion.core.event.integration;

import com.google.common.base.CaseFormat;
import com.orion.core.application.annotation.Subscribe;
import com.orion.core.event.Event;
import com.orion.core.uid.policy.UuidGenerator;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.time.Instant;

import static com.orion.core.constans.Constant.EVENT_TOPIC_SUFFIX;
import static com.orion.core.constans.Constant.INTEGRATION_EVENT;
import static java.time.Instant.now;

@Getter
public abstract class IntegrationEvent implements Event {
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

    private String generateTopic() {
        // 检查是否有 @Subscribe 注解
        Subscribe annotation = this.getClass().getAnnotation(Subscribe.class);
        if (annotation != null && StringUtils.isNotBlank(annotation.value())) {
            return annotation.value();
        }
        
        // 否则使用默认的 topic 生成逻辑
        return generateDefaultTopic();
    }

    private String generateDefaultTopic() {
        String className = this.getClass().getSimpleName();
        String prefix = StringUtils.substringBefore(className, INTEGRATION_EVENT);

        return CaseFormat.UPPER_CAMEL.to(CaseFormat.LOWER_UNDERSCORE, prefix) + EVENT_TOPIC_SUFFIX;
    }
}
