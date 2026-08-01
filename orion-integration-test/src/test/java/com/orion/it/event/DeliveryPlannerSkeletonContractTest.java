package com.orion.it.event;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.EventData;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.WildcardType;
import java.util.Arrays;
import java.util.List;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * U1/U3 contract for the pure-Java delivery planning boundary, activated by U2 through its two explicit entry
 * points only.
 *
 * <p>The public shape is tested reflectively so the initial missing-contract RED is an assertion failure,
 * not a compilation failure. The architecture rule separately limits U2 planner consumption to the durable
 * publisher and its starter wiring; capability implementations consume only immutable snapshots.</p>
 */
class DeliveryPlannerSkeletonContractTest {

    private static final String DELIVERY_PACKAGE = "com.orion.event.core.delivery";
    private static final String CHANNEL = DELIVERY_PACKAGE + ".Channel";
    private static final String OUTBOX_DELIVERY = DELIVERY_PACKAGE + ".OutboxDelivery";
    private static final String DELIVERY_PLANNER = DELIVERY_PACKAGE + ".DeliveryPlanner";
    private static final String DURABLE_PUBLISHER = "com.orion.spring.event.DefaultDurableEventPublisher";
    private static final String JPA_STARTER_AUTO_CONFIGURATION =
            "com.orion.starter.jpa.OrionJpaStarterAutoConfig";
    private static final String JPA_DURABLE_PUBLISHER_AUTO_CONFIGURATION =
            "com.orion.starter.jpa.OrionJpaStarterDurablePublisherAutoConfig";

    @Test
    void channelContainsOnlyPhysicalDeliveryChannels() {
        Class<?> channel = loadRequiredClass(CHANNEL);

        assertThat(channel.isEnum()).isTrue();
        assertThat(Arrays.stream(channel.getEnumConstants()).map(Object::toString))
                .containsExactly("LOCAL", "DISTRIBUTED");
    }

    @Test
    void outboxDeliveryIsTheImmutableExplicitSnapshot() {
        Class<?> channel = loadRequiredClass(CHANNEL);
        Class<?> delivery = loadRequiredClass(OUTBOX_DELIVERY);

        assertThat(delivery.isRecord()).isTrue();
        RecordComponent[] components = delivery.getRecordComponents();
        assertThat(Arrays.stream(components).map(RecordComponent::getName))
                .containsExactly(
                        "eventData",
                        "channel",
                        "transportTarget",
                        "topic",
                        "partitionKey",
                        "eventType",
                        "schemaVersion",
                        "originConsumerId");
        assertThat(Arrays.stream(components).map(RecordComponent::getType))
                .containsExactly(
                        EventData.class,
                        channel,
                        String.class,
                        String.class,
                        String.class,
                        String.class,
                        int.class,
                        String.class);

        ParameterizedType eventDataType = (ParameterizedType) components[0].getGenericType();
        WildcardType payloadType = (WildcardType) eventDataType.getActualTypeArguments()[0];
        assertThat(payloadType.getUpperBounds()).containsExactly(DomainEvent.class);
        assertThat(payloadType.getLowerBounds()).isEmpty();
    }

    @Test
    void deliveryPlannerIsTheSinglePurePlanningPort() {
        Class<?> delivery = loadRequiredClass(OUTBOX_DELIVERY);
        Class<?> planner = loadRequiredClass(DELIVERY_PLANNER);

        assertThat(planner.isInterface()).isTrue();
        assertThat(planner.isAnnotationPresent(FunctionalInterface.class)).isTrue();
        List<Method> abstractMethods = Arrays.stream(planner.getDeclaredMethods())
                .filter(method -> Modifier.isAbstract(method.getModifiers()))
                .toList();
        assertThat(abstractMethods).hasSize(1);

        Method plan = abstractMethods.getFirst();
        assertThat(plan.getName()).isEqualTo("plan");
        assertThat(plan.getParameterTypes()).containsExactly(EventData.class);
        assertThat(plan.getReturnType()).isEqualTo(List.class);

        ParameterizedType returnType = (ParameterizedType) plan.getGenericReturnType();
        assertThat(returnType.getActualTypeArguments()).containsExactly(delivery);
        ParameterizedType eventType = (ParameterizedType) plan.getGenericParameterTypes()[0];
        WildcardType payloadType = (WildcardType) eventType.getActualTypeArguments()[0];
        assertThat(payloadType.getUpperBounds()).containsExactly(DomainEvent.class);
    }

    @Test
    void deliveryPlannerHasOnlyTheU2DurablePublisherAndStarterWiringOutsideItsCapabilityPackage() {
        JavaClasses productionClasses = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.orion");

        assertThat(productionClasses.stream().map(javaClass -> javaClass.getName()))
                .contains(CHANNEL, OUTBOX_DELIVERY, DELIVERY_PLANNER);
        noClasses()
                .that().resideOutsideOfPackage(DELIVERY_PACKAGE + "..")
                .and().doNotHaveFullyQualifiedName(DURABLE_PUBLISHER)
                .and().doNotHaveFullyQualifiedName(JPA_STARTER_AUTO_CONFIGURATION)
                .and().doNotHaveFullyQualifiedName(JPA_DURABLE_PUBLISHER_AUTO_CONFIGURATION)
                .should().dependOnClassesThat().haveFullyQualifiedName(DELIVERY_PLANNER)
                .check(productionClasses);
    }

    private static Class<?> loadRequiredClass(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException exception) {
            throw new AssertionError("Required U1 delivery contract is missing: " + name, exception);
        }
    }
}
