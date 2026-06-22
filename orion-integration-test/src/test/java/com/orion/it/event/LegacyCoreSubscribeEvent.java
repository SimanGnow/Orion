package com.orion.it.event;

import com.orion.core.application.annotation.Subscribe;
import com.orion.core.event.integration.IntegrationEvent;

/**
 * P3-1b TopicResolver 测试 fixture：标注 legacy {@code core.application.annotation.Subscribe} 自定义 topic。
 * <p>验证 standalone redis（无 starter-core 装饰 resolver）下 legacy 自定义 topic 不被类名覆盖（§8 #16②）。
 */
@Subscribe("legacy.core.subscribe.topic")
public class LegacyCoreSubscribeEvent extends IntegrationEvent {

    public LegacyCoreSubscribeEvent() {
        super();
    }
}
