package com.orion.event.core.domain;

import com.orion.api.filter.ExchangeType;
import com.orion.api.filter.Filter;
import com.orion.api.filter.FilterChain;
import com.orion.api.filter.FilterType;

/**
 * DomainEvent 分发链终结 Filter。
 */
@FilterType(ExchangeType.EVENT)
public class EventDispatcherFilter implements Filter<EventExchange> {

    private final EventHandlerInvoker eventHandlerInvoker;

    public EventDispatcherFilter(EventHandlerInvoker eventHandlerInvoker) {
        this.eventHandlerInvoker = eventHandlerInvoker;
    }

    @Override
    public void filter(EventExchange exchange, FilterChain<EventExchange> next) {
        eventHandlerInvoker.handle(exchange.request());
        exchange.setResult(null);
    }

    @Override
    public int order() {
        return 300;
    }
}
