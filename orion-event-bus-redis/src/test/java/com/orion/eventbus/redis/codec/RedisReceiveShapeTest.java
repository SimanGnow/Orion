package com.orion.eventbus.redis.codec;

import com.orion.event.core.receive.ReceivedEventConsumer;
import com.orion.eventbus.redis.RedisStreamListener;
import com.orion.eventbus.redis.RedisStreamPendingRecoveryScheduler;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class RedisReceiveShapeTest {

    @Test
    void exposesNeutralDeserializer() {
        assertThat(load("com.orion.eventbus.redis.codec.RedisReceivedEventDeserializer"))
                .isNotNull();
    }

    @Test
    void listenerAndRecoveryDependOnNeutralConsumerPort() {
        assertThat(hasConstructorParameter(RedisStreamListener.class, ReceivedEventConsumer.class))
                .as("Redis listener constructor must use ReceivedEventConsumer")
                .isTrue();
        assertThat(hasConstructorParameter(RedisStreamPendingRecoveryScheduler.class, ReceivedEventConsumer.class))
                .as("Redis recovery constructor must use ReceivedEventConsumer")
                .isTrue();
    }

    private static Class<?> load(String className) {
        try {
            return Class.forName(className);
        } catch (ClassNotFoundException ignored) {
            return null;
        }
    }

    private static boolean hasConstructorParameter(Class<?> type, Class<?> parameterType) {
        return Arrays.stream(type.getDeclaredConstructors())
                .flatMap(constructor -> Arrays.stream(constructor.getParameterTypes()))
                .anyMatch(parameterType::equals);
    }
}
