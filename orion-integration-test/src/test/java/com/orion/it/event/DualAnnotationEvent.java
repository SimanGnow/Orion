package com.orion.it.event;

import com.orion.api.annotation.Subscribe;
import com.orion.core.event.integration.IntegrationEvent;

/**
 * P3-1b TopicResolver 测试 fixture：同时标注 {@code api.@Subscribe}（自定义）+ 类名含 {@code IntegrationEvent} 后缀。
 * <p>验证 {@code api.@Subscribe} 优先于类名推断，且类名去除 {@code IntegrationEvent} 后缀的默认逻辑不误触发。
 */
@Subscribe("dual.api.first")
public class DualAnnotationEvent extends IntegrationEvent {

    public DualAnnotationEvent() {
        super();
    }
}
