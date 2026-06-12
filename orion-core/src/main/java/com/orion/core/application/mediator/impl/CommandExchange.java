package com.orion.core.application.mediator.impl;

import com.orion.api.command.Request;
import com.orion.api.filter.ExchangeType;

public final class CommandExchange extends AbstractRequestExchange {

    public CommandExchange(Request request) {
        super(request);
    }

    @Override
    public ExchangeType type() {
        return ExchangeType.COMMAND;
    }
}
