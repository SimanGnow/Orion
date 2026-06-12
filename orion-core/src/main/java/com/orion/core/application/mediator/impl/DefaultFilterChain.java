package com.orion.core.application.mediator.impl;

import com.orion.api.filter.Exchange;
import com.orion.api.filter.Filter;
import com.orion.api.filter.FilterChain;

import java.util.List;

final class DefaultFilterChain<T extends Exchange<?>> implements FilterChain<T> {

    private final List<Filter<T>> filters;
    private final FilterChain<T> terminal;
    private final int index;

    DefaultFilterChain(List<Filter<T>> filters, FilterChain<T> terminal) {
        this(filters, terminal, 0);
    }

    private DefaultFilterChain(List<Filter<T>> filters, FilterChain<T> terminal, int index) {
        this.filters = filters;
        this.terminal = terminal;
        this.index = index;
    }

    @Override
    public void next(T exchange) throws Exception {
        if (index >= filters.size()) {
            terminal.next(exchange);
            return;
        }
        Filter<T> filter = filters.get(index);
        filter.filter(exchange, new DefaultFilterChain<>(filters, terminal, index + 1));
    }
}
