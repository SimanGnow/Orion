package com.orion.core.application.mediator.impl;

import com.orion.api.filter.Exchange;
import com.orion.api.filter.Filter;
import com.orion.api.filter.FilterChain;

import java.util.List;

public class FilterChainBuilder {

    public <T extends Exchange<?>> FilterChain<T> build(List<Filter<T>> filters, FilterChain<T> terminal) {
        return new DefaultFilterChain<>(filters, terminal);
    }
}
