package com.orion.outbox.jpa.service;

import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.outbox.core.service.OutboxEventService;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class OutboxEventServicePerChannelContractTest {

    @Test
    void exposesPerChannelSingleRowStateTransitions() throws Exception {
        assertBooleanMethod("claim", OutboxDeliveryKey.class, String.class);
        assertBooleanMethod("claim", OutboxDeliveryKey.class, String.class, Instant.class);
        assertBooleanMethod("markSucceed", OutboxDeliveryKey.class, String.class);
        assertBooleanMethod("markFailed", OutboxDeliveryKey.class, String.class, String.class);
        assertBooleanMethod("markParked", OutboxDeliveryKey.class, String.class, String.class);

    }

    private static void assertBooleanMethod(String name, Class<?>... parameterTypes) throws Exception {
        Method method = OutboxEventService.class.getMethod(name, parameterTypes);
        assertThat(method.getReturnType()).isEqualTo(boolean.class);
    }
}
