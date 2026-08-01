package com.orion.event.core.receive;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.EventData;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class NeutralReceiveContractShapeTest {

    private static final String RECEIVE_PACKAGE = "com.orion.event.core.receive.";

    @Test
    void exposesNeutralReceiveContracts() {
        assertThatCode(() -> {
            Class<?> position = Class.forName(RECEIVE_PACKAGE + "BrokerPosition");
            Class<?> envelope = Class.forName(RECEIVE_PACKAGE + "ReceivedEventEnvelope");
            Class<?> consumer = Class.forName(RECEIVE_PACKAGE + "ReceivedEventConsumer");
            Class<?> handler = Class.forName(RECEIVE_PACKAGE + "ReceivedEventHandler");
            Class<?> topicProvider = Class.forName(RECEIVE_PACKAGE + "EventTopicProvider");

            assertThat(position.isRecord()).isTrue();
            assertThat(envelope.isRecord()).isTrue();
            assertThat(EventData.class.isAssignableFrom(envelope)).isTrue();
            assertThat(consumer.isInterface()).isTrue();
            assertThat(handler.isInterface()).isTrue();
            assertThat(topicProvider.isInterface()).isTrue();

            Set<String> components = Arrays.stream(envelope.getRecordComponents())
                    .map(component -> component.getName())
                    .collect(Collectors.toSet());
            assertThat(components).containsExactlyInAnyOrder(
                    "eventId",
                    "timestamp",
                    "eventType",
                    "schemaVersion",
                    "topic",
                    "partitionKey",
                    "originConsumerId",
                    "payload",
                    "brokerPosition");

            assertSingleDomainEventBound(envelope);
            assertSingleDomainEventBound(handler);
        }).doesNotThrowAnyException();
    }

    @Test
    void makesAggregateMetadataOptionalAtTheApiBoundary() throws Exception {
        Method getArId = DomainEvent.class.getMethod("getArId");
        Method getVersion = DomainEvent.class.getMethod("getVersion");

        assertThat(getArId.isDefault()).isTrue();
        assertThat(getVersion.isDefault()).isTrue();
    }

    @Test
    void legacyTopicProviderDoesNotImplementTheNeutralSubscriptionPort() {
        assertThat(EventTopicProvider.class.isAssignableFrom(IntegrationEventTopicProvider.class))
                .isFalse();
    }

    private static void assertSingleDomainEventBound(Class<?> type) {
        assertThat(type.getTypeParameters()).hasSize(1);
        assertThat(type.getTypeParameters()[0].getBounds()).hasSize(1);
        assertThat(type.getTypeParameters()[0].getBounds()[0]).isEqualTo(DomainEvent.class);
    }
}
