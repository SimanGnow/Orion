package com.orion.event.core.receive;

import java.util.Set;

/**
 * 提供接收适配器需要订阅的逻辑 topic。
 */
public interface EventTopicProvider {

    Set<String> getTopics();
}
