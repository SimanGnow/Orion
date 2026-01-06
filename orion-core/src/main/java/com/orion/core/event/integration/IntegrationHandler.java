package com.orion.core.event.integration;

public interface IntegrationHandler <E extends IntegrationEvent>{
    void handle(E integrationEvent);
}
