package com.orion.core.application.mediator.impl;

import com.orion.api.command.Request;
import com.orion.api.filter.Exchange;
import com.orion.api.filter.ExchangeType;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

abstract class AbstractRequestExchange implements Exchange<Request> {

    private final Request request;
    private final Map<String, Object> attributes = new ConcurrentHashMap<>();
    private Object result;

    AbstractRequestExchange(Request request) {
        this.request = request;
    }

    @Override
    public Request request() {
        return request;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <V> V attribute(String key) {
        return (V) attributes.get(key);
    }

    @Override
    public void setAttribute(String key, Object value) {
        if (value == null) {
            attributes.remove(key);
            return;
        }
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

    @Override
    public abstract ExchangeType type();
}
