package com.orion.it.outbox;

import com.orion.api.event.DomainEvent;

import java.time.Instant;

/** 启动恢复 fixture 使用的测试专用 canonical 事件。 */
public final class TestRecoveredDomainEvent implements DomainEvent {

    @Override
    public String getId() {
        return "iEvent-startup";
    }

    @Override
    public Instant getRaisedAt() {
        return Instant.parse("2024-01-01T00:00:30Z");
    }
}
