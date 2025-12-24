package com.orion.core.event;

import java.time.Instant;

public interface Event {
    String getId();

    Instant getRaisedAt();
}
