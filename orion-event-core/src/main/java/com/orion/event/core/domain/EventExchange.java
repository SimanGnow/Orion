package com.orion.event.core.domain;

import com.orion.api.event.EventProcessingMode;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.api.filter.Exchange;
import com.orion.api.filter.ExchangeType;

import java.util.HashMap;
import java.util.Map;

/**
 * DomainEvent 进程内分发链的交换上下文。
 */
public final class EventExchange implements Exchange<DomainEventEnvelope<?>> {

    private final EventProcessingMode mode;
    private final DomainEventEnvelope<?> eventData;
    private final Map<String, Object> attributes = new HashMap<>();
    private Object result;

    public EventExchange(EventProcessingMode mode, DomainEventEnvelope<?> eventData) {
        this.mode = mode;
        this.eventData = eventData;
    }

    @Override
    public ExchangeType type() {
        return ExchangeType.EVENT;
    }

    public EventProcessingMode mode() {
        return mode;
    }

    @Override
    public DomainEventEnvelope<?> request() {
        return eventData;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <V> V attribute(String key) {
        return (V) attributes.get(key);
    }

    @Override
    public void setAttribute(String key, Object value) {
        attributes.put(key, value);
    }

    @Override
    public Object result() {
        return result;
    }

    @Override
    public void setResult(Object result) {
        this.result = result;
    }
}
