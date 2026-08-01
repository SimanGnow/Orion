package com.orion.eventbus.kafka.codec;

import com.orion.event.core.receive.ReceivedEventConsumer;
import com.orion.eventbus.kafka.KafkaIntegrationEventListener;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class KafkaReceiveShapeTest {

    @Test
    void exposesNeutralDeserializer() {
        assertThat(load("com.orion.eventbus.kafka.codec.KafkaReceivedEventDeserializer"))
                .isNotNull();
    }

    @Test
    void listenerDependsOnNeutralConsumerPort() {
        assertThat(Arrays.stream(KafkaIntegrationEventListener.class.getDeclaredConstructors())
                .flatMap(constructor -> Arrays.stream(constructor.getParameterTypes()))
                .anyMatch(ReceivedEventConsumer.class::equals))
                .isTrue();
    }

    private static Class<?> load(String className) {
        try {
            return Class.forName(className);
        } catch (ClassNotFoundException ignored) {
            return null;
        }
    }
}
