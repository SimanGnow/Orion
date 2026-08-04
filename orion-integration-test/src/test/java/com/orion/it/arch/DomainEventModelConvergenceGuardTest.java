package com.orion.it.arch;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.EventData;
import com.orion.projection.LocalProjectionRegistrar;
import com.orion.projection.Projection;
import com.orion.projection.ProjectionRegistrar;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.TypeVariable;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * U6-S1 守卫：运行时事件模型只能以 DomainEvent + EventData 为公共契约。
 */
@DisplayName("U6 guard: domain event model has one event contract")
class DomainEventModelConvergenceGuardTest {

    @Test
    void obsoleteEventContractsAreNotLoadable() {
        assertThatThrownBy(() -> Class.forName("com.orion.api.event.Event"))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> Class.forName("com.orion.api.event.data.DomainEventData"))
                .isInstanceOf(ClassNotFoundException.class);
    }

    @Test
    void domainEventDeclaresEventIdentityAndTime() throws NoSuchMethodException {
        assertThat(DomainEvent.class.getDeclaredMethod("getId").getReturnType())
                .isEqualTo(String.class);
        assertThat(DomainEvent.class.getDeclaredMethod("getRaisedAt").getReturnType())
                .isEqualTo(Instant.class);
    }

    @Test
    void eventDataIsBoundToDomainEventAndOwnsAggregateIdentity() throws NoSuchMethodException {
        TypeVariable<?> eventType = EventData.class.getTypeParameters()[0];

        assertThat(eventType.getBounds()).containsExactly(DomainEvent.class);
        assertThat(EventData.class.getDeclaredMethod("getArId").getReturnType())
                .isEqualTo(String.class);
    }

    @Test
    void projectionContractsAreBoundToDomainEvent() throws NoSuchMethodException {
        assertThat(Projection.class.getTypeParameters()[0].getBounds())
                .containsExactly(DomainEvent.class);
        assertThat(methodTypeParameter(ProjectionRegistrar.class, "register", Class.class, Projection.class)
                .getBounds()).containsExactly(DomainEvent.class);
        assertThat(methodTypeParameter(LocalProjectionRegistrar.class, "register", Class.class, Projection.class)
                .getBounds()).containsExactly(DomainEvent.class);
        assertThat(methodTypeParameter(
                LocalProjectionRegistrar.class, "register", Class.class, Projection.class,
                com.orion.projection.ProjectionDispatchPhase.class).getBounds())
                .containsExactly(DomainEvent.class);
    }

    private static TypeVariable<?> methodTypeParameter(
            Class<?> declaringType, String methodName, Class<?>... parameterTypes) throws NoSuchMethodException {
        Method method = declaringType.getDeclaredMethod(methodName, parameterTypes);
        assertThat(method.getTypeParameters()).hasSize(1);
        return method.getTypeParameters()[0];
    }
}
