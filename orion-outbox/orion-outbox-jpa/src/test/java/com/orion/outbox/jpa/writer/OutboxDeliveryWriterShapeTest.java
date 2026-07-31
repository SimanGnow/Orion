package com.orion.outbox.jpa.writer;

import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OutboxDeliveryWriterShapeTest {

    private static final String WRITER_PORT = "com.orion.outbox.core.port.OutboxDeliveryWriter";
    private static final String JPA_WRITER = "com.orion.outbox.jpa.writer.JpaOutboxDeliveryWriter";

    @Test
    void exposesCallerTransactionBoundWriterShapes() throws Exception {
        Class<?> port = loadRequiredClass(WRITER_PORT);
        Class<?> implementation = loadRequiredClass(JPA_WRITER);

        assertThat(port.isInterface()).isTrue();
        List<Method> abstractMethods = java.util.Arrays.stream(port.getDeclaredMethods())
                .filter(method -> Modifier.isAbstract(method.getModifiers()))
                .toList();
        assertThat(abstractMethods).hasSize(1);
        Method appendAll = abstractMethods.getFirst();
        assertThat(appendAll.getName()).isEqualTo("appendAll");
        assertThat(appendAll.getReturnType()).isEqualTo(void.class);
        assertThat(appendAll.getParameterTypes()).containsExactly(List.class);
        ParameterizedType deliveries = (ParameterizedType) appendAll.getGenericParameterTypes()[0];
        assertThat(deliveries.getActualTypeArguments()).containsExactly(OutboxDelivery.class);

        assertThat(port).isAssignableFrom(implementation);
        assertThat(implementation.getConstructor(OutboxEventRepository.class)).isNotNull();
    }

    private static Class<?> loadRequiredClass(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException exception) {
            throw new AssertionError("Required U3 Outbox writer type is missing: " + name, exception);
        }
    }
}
