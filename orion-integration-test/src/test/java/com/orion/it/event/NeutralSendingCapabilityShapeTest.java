package com.orion.it.event;

import com.orion.api.event.DomainEvent;
import com.orion.event.core.delivery.DeliveryPlanner;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.transport.EventTransport;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.TypeVariable;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

class NeutralSendingCapabilityShapeTest {

    private static final String DEFAULT_PLANNER =
            "com.orion.event.core.delivery.DefaultDeliveryPlanner";
    private static final String PUBLISHED_ENVELOPE =
            "com.orion.event.core.delivery.PublishedEventEnvelope";
    private static final String EVENT_TRANSPORT =
            "com.orion.event.transport.EventTransport";
    private static final String TARGET_MISMATCH =
            "com.orion.event.transport.TransportTargetMismatchException";

    @Test
    void exposesApprovedNeutralSendingShapes() throws Exception {
        Class<?> planner = loadRequiredClass(DEFAULT_PLANNER);
        Class<?> envelope = loadRequiredClass(PUBLISHED_ENVELOPE);
        Class<?> eventTransport = loadRequiredClass(EVENT_TRANSPORT);
        Class<?> mismatch = loadRequiredClass(TARGET_MISMATCH);

        assertThat(DeliveryPlanner.class).isAssignableFrom(planner);
        assertThat(planner.getConstructor(String.class)).isNotNull();

        assertThat(envelope.isRecord()).isTrue();
        RecordComponent[] components = envelope.getRecordComponents();
        assertThat(Arrays.stream(components).map(RecordComponent::getName))
                .containsExactly(
                        "eventId",
                        "timestamp",
                        "eventType",
                        "schemaVersion",
                        "topic",
                        "partitionKey",
                        "originConsumerId",
                        "payload");
        assertThat(Arrays.stream(components).map(RecordComponent::getType))
                .containsExactly(
                        String.class,
                        Instant.class,
                        String.class,
                        int.class,
                        String.class,
                        String.class,
                        String.class,
                        DomainEvent.class);
        TypeVariable<?> envelopePayload = (TypeVariable<?>) components[7].getGenericType();
        assertThat(envelopePayload.getBounds()).containsExactly(DomainEvent.class);

        Method factory = envelope.getDeclaredMethod("from", OutboxDelivery.class, String.class);
        assertThat(Modifier.isStatic(factory.getModifiers())).isTrue();
        assertThat(factory.getReturnType()).isEqualTo(envelope);

        assertThat(eventTransport.isInterface()).isTrue();
        List<Method> abstractMethods = Arrays.stream(eventTransport.getDeclaredMethods())
                .filter(method -> Modifier.isAbstract(method.getModifiers()))
                .toList();
        assertThat(abstractMethods).extracting(Method::getName)
                .containsExactlyInAnyOrder("transportTarget", "send");
        Method transportTarget = eventTransport.getDeclaredMethod("transportTarget");
        Method send = eventTransport.getDeclaredMethod("send", OutboxDelivery.class);
        assertThat(transportTarget.getReturnType()).isEqualTo(String.class);
        assertThat(send.getReturnType()).isEqualTo(void.class);
        assertThat(send.getGenericParameterTypes()).containsExactly(OutboxDelivery.class);

        assertThat(RuntimeException.class).isAssignableFrom(mismatch);
        assertThat(mismatch.getConstructor(String.class)).isNotNull();
    }

    @Test
    void eventCoreNeutralSendingTypesRemainInfrastructureFree() {
        JavaClasses productionClasses = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.orion.event");

        assertThat(productionClasses.stream().map(javaClass -> javaClass.getName()))
                .contains(DEFAULT_PLANNER, PUBLISHED_ENVELOPE, EVENT_TRANSPORT, TARGET_MISMATCH);

        noClasses()
                .that().haveFullyQualifiedName(DEFAULT_PLANNER)
                .or().haveFullyQualifiedName(PUBLISHED_ENVELOPE)
                .or().haveFullyQualifiedName(EVENT_TRANSPORT)
                .or().haveFullyQualifiedName(TARGET_MISMATCH)
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..",
                        "com.google.gson..",
                        "jakarta.persistence..",
                        "org.apache.kafka..",
                        "org.springframework.kafka..",
                        "org.springframework.data.redis..")
                .check(productionClasses);
    }

    private static Class<?> loadRequiredClass(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException exception) {
            throw new AssertionError("Required U3 neutral sending type is missing: " + name, exception);
        }
    }
}
