package com.orion.api.event;

import java.time.Instant;

/**
 * 事件基础接口——纯业务契约。
 */
public interface Event {
    String getId();

    Instant getRaisedAt();
}