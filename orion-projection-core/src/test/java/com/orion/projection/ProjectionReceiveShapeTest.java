package com.orion.projection;

import com.orion.api.event.DomainEvent;
import com.orion.event.core.receive.ReceivedEventHandler;
import org.junit.jupiter.api.Test;

import java.lang.reflect.ParameterizedType;

import static org.assertj.core.api.Assertions.assertThat;

class ProjectionReceiveShapeTest {

    @Test
    void neutralProjectionHandlerImplementsReceivedEventHandlerWithDomainEventBound() throws Exception {
        Class<?> handler = Class.forName("com.orion.projection.ProjectionReceivedEventHandler");

        assertThat(handler.getTypeParameters()).singleElement()
                .satisfies(type -> assertThat(type.getBounds()).containsExactly(DomainEvent.class));
        assertThat(handler.getGenericInterfaces())
                .anySatisfy(contract -> {
                    assertThat(contract).isInstanceOf(ParameterizedType.class);
                    ParameterizedType parameterized = (ParameterizedType) contract;
                    assertThat(parameterized.getRawType()).isEqualTo(ReceivedEventHandler.class);
                    assertThat(parameterized.getActualTypeArguments()).containsExactly(handler.getTypeParameters()[0]);
                });
    }
}
