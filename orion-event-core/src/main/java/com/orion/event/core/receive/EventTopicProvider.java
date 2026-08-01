package com.orion.event.core.receive;

import java.util.Set;

/**
 * Provides logical topics that receive adapters subscribe to.
 */
public interface EventTopicProvider {

    Set<String> getTopics();
}
