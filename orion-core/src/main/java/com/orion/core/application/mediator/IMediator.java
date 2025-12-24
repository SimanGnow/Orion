package com.orion.core.application.mediator;

import com.orion.core.application.Request;

public interface IMediator {
    <T> T send(Request request);
}