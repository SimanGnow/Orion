package com.orion.core.event;

public interface IntegrationHandler <E extends IntegrationEvent>{
    void handle(E integrationEvent);
}
