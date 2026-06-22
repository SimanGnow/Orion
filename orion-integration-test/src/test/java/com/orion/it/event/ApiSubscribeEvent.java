package com.orion.it.event;

import com.orion.api.annotation.Subscribe;
import com.orion.core.event.integration.IntegrationEvent;

/**
 * P3-1b TopicResolver 测试 fixture：标注 {@code api.annotation.Subscribe}（新路径）自定义 topic。
 */
@Subscribe("api.subscribe.topic")
public class ApiSubscribeEvent extends IntegrationEvent {

    public ApiSubscribeEvent() {
        super();
    }
}
