package com.orion.it.event;

import com.orion.core.event.integration.IntegrationEvent;

/**
 * P3-1b TopicResolver 测试 fixture：无 {@code @Subscribe} 注解，topic 走默认类名推断
 * （{@code DefaultTopicEvent} → {@code default_topic} + EVENT_TOPIC_SUFFIX）。
 */
public class DefaultTopicEvent extends IntegrationEvent {

    public DefaultTopicEvent() {
        super();
    }
}
