package com.orion.event.core.delivery;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class LocalFirstDeliveryCapabilityShapeTest {

    @Test
    void exposesImmutableFailClosedCapabilityContract() throws Exception {
        Optional<Class<?>> capabilityType = loadCapabilityType();

        assertThat(capabilityType)
                .as("LOCAL_FIRST capability type must exist")
                .isPresent();

        Class<?> type = capabilityType.orElseThrow();
        assertThat(type.isRecord()).isTrue();
        assertThat(Modifier.isFinal(type.getModifiers())).isTrue();
        assertThat(type.getRecordComponents())
                .extracting(component -> component.getName())
                .containsExactly("enabled", "consumerId", "disabledReason");
        assertThat(type.getDeclaredMethod("enabled", String.class)).isNotNull();
        assertThat(type.getDeclaredMethod("disabled", String.class)).isNotNull();
        assertThat(type.getDeclaredMethod("requireConsumerId")).isNotNull();
    }

    @Test
    void enabledCapabilityRequiresExactConsumerIdentity() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> LocalFirstDeliveryCapability.enabled(" "))
                .withMessageContaining("consumerId");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> LocalFirstDeliveryCapability.enabled("__default__"))
                .withMessageContaining("consumerId");

        LocalFirstDeliveryCapability capability =
                LocalFirstDeliveryCapability.enabled("orders-consumer");
        assertThat(capability.enabled()).isTrue();
        assertThat(capability.requireConsumerId()).isEqualTo("orders-consumer");
        assertThat(capability.disabledReason()).isNull();
    }

    @Test
    void disabledCapabilityRequiresPreciseReasonAndFailsClosed() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> LocalFirstDeliveryCapability.disabled(" "))
                .withMessageContaining("disabledReason");

        LocalFirstDeliveryCapability capability =
                LocalFirstDeliveryCapability.disabled("exactly one EventTransport is required; found 0");
        assertThat(capability.enabled()).isFalse();
        assertThat(capability.consumerId()).isNull();
        assertThat(capability.disabledReason())
                .isEqualTo("exactly one EventTransport is required; found 0");
        org.assertj.core.api.Assertions.assertThatIllegalStateException()
                .isThrownBy(capability::requireConsumerId)
                .withMessageContaining("exactly one EventTransport is required; found 0");
    }

    private static Optional<Class<?>> loadCapabilityType() {
        try {
            return Optional.of(Class.forName(
                    "com.orion.event.core.delivery.LocalFirstDeliveryCapability"));
        } catch (ClassNotFoundException ignored) {
            return Optional.empty();
        }
    }
}
