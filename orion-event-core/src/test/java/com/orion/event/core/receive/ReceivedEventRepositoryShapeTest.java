package com.orion.event.core.receive;

import com.orion.api.event.data.DomainEventEnvelope;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class ReceivedEventRepositoryShapeTest {

    private static final String REPOSITORY_FQN =
            "com.orion.event.core.receive.ReceivedEventRepository";

    @Test
    void exposesOnlyNeutralReceiptOperations() {
        assertThatCode(() -> {
            Class<?> repository = Class.forName(REPOSITORY_FQN);
            Method save = repository.getMethod("save", DomainEventEnvelope.class, String.class);
            Method exists = repository.getMethod("exists", String.class, String.class);

            assertThat(save.getReturnType()).isEqualTo(void.class);
            assertThat(save.toGenericString())
                    .contains("DomainEventEnvelope<? extends com.orion.api.event.DomainEvent>")
                    .doesNotContain("Integration");
            assertThat(exists.getReturnType()).isEqualTo(boolean.class);
            assertThat(Arrays.stream(repository.getDeclaredMethods()).map(Method::getName))
                    .containsExactlyInAnyOrder("save", "exists");
        }).doesNotThrowAnyException();
    }
}
