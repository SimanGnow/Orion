package com.orion.it.event;

import com.orion.api.annotation.Subscribe;
import com.orion.core.event.integration.IntegrationEvent;

/**
 * P3-1b review followup #2 TopicResolver 测试 fixture：标注 {@code api.annotation.Subscribe}
 * 但值为纯空白字符串。验证 {@link com.orion.event.core.integration.DefaultTopicResolver}
 * 用 {@code isBlank()} 而非 {@code isEmpty()} 判定——与旧 {@code core.IntegrationEvent#resolveCustomTopic()}
 * 的 {@code StringUtils.isNotBlank()} 语义等价（验收①对拍）。
 */
@Subscribe("   ")
public class BlankTopicEvent extends IntegrationEvent {

    public BlankTopicEvent() {
        super();
    }
}