package com.orion.outbox.jpa.service;

import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class OutboxEventServicePerChannelContractTest {

    @Test
    void exposesPerChannelSingleRowStateTransitions() throws Exception {
        assertBooleanMethod("claim", OutboxDeliveryKey.class, String.class);
        assertBooleanMethod("claim", OutboxDeliveryKey.class, String.class, Instant.class);
        assertBooleanMethod("markSucceed", OutboxDeliveryKey.class, String.class);
        assertBooleanMethod("markFailed", OutboxDeliveryKey.class, String.class, String.class);
        assertBooleanMethod("markParked", OutboxDeliveryKey.class, String.class, String.class);
        assertThat(Arrays.stream(OutboxEventService.class.getDeclaredMethods())
                .filter(method -> method.getName().equals("claim")
                        || method.getName().equals("markSucceed")
                        || method.getName().equals("markFailed"))
                .allMatch(method -> method.getParameterTypes()[0].equals(OutboxDeliveryKey.class)))
                .as("U2 收口后单行状态 API 必须由 OutboxDeliveryKey 唯一定位，不能保留 eventId-only 重载")
                .isTrue();
        assertThat(Arrays.stream(OutboxEventRepository.class.getDeclaredMethods())
                .map(Method::getName))
                .doesNotContain("findByEventId");
    }

    private static void assertBooleanMethod(String name, Class<?>... parameterTypes) throws Exception {
        Method method = OutboxEventService.class.getMethod(name, parameterTypes);
        assertThat(method.getReturnType()).isEqualTo(boolean.class);
    }
}
