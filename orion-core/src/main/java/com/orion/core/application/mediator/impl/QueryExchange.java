package com.orion.core.application.mediator.impl;

import com.orion.api.command.Request;
import com.orion.api.filter.ExchangeType;

public final class QueryExchange extends AbstractRequestExchange {

    public QueryExchange(Request request) {
        super(request);
    }

    @Override
    public ExchangeType type() {
        return ExchangeType.QUERY;
    }
}
