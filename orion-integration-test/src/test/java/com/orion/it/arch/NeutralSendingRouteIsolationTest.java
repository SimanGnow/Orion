package com.orion.it.arch;

import com.orion.event.bus.EventBus;
import com.orion.event.core.codec.EventJsonCodec;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

class NeutralSendingRouteIsolationTest {

    private static final String DELIVERY_PLANNER =
            "com.orion.event.core.delivery.DefaultDeliveryPlanner";
    private static final String ENVELOPE =
            "com.orion.event.core.delivery.PublishedEventEnvelope";
    private static final String BUS_IMPLEMENTATION =
            "com.orion.event.bus.EventBusImplementation";
    private static final String WRITER =
            "com.orion.outbox.core.port.OutboxDeliveryWriter";
    private static final String SNAPSHOT_READER =
            "com.orion.outbox.core.port.OutboxDeliveryReader";
    private static final String JPA_SNAPSHOT_READER =
            "com.orion.outbox.jpa.reader.JpaOutboxDeliveryReader";
    private static final String JPA_OUTBOX_MAPPER =
            "com.orion.outbox.jpa.service.JpaOutboxEventMapper";
    private static final String BATCH_PROCESSOR =
            "com.orion.outbox.jpa.event.process.DomainEventBatchProcessor";
    private static final String CHANNEL_PUBLISHER =
            "com.orion.outbox.core.service.DefaultOutboxChannelPublisher";
    private static final String DURABLE_PUBLISHER =
            "com.orion.spring.event.DefaultDurableEventPublisher";
    private static final String SNAPSHOT_LISTENER =
            "com.orion.spring.event.EventPublisherListener";
    private static final String SNAPSHOT_COMPENSATOR =
            "com.orion.outbox.core.compensator.CompensationExecutor";
    private static final List<String> SNAPSHOT_ROUTE_INPUTS = List.of(
            DELIVERY_PLANNER,
            "com.orion.event.core.metadata.MetadataResolver",
            "com.orion.event.core.integration.TopicResolver");

    private static final List<String> CLOSED_ROUTE_TYPES = List.of(
            "com.orion.event.bus.EventBus",
            "com.orion.eventbus.inmemory.SimpleEventBusManager",
            "com.orion.outbox.jpa.event.process.DomainEventBatchProcessor",
            "com.orion.core.event.domain.TransactionCommittedEventPublisher",
            "com.orion.spring.event.DefaultTransactionCommittedEventPublisher",
            "com.orion.spring.event.EventPublisherListener",
            "com.orion.outbox.core.compensator.CompensationExecutor");

    private static final JavaClasses PRODUCTION_CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.orion");

    @Test
    void existingProductionRouteHasNoDependencyOnU3Capabilities() {
        assertThat(PRODUCTION_CLASSES.stream().map(javaClass -> javaClass.getName()))
                .containsAll(CLOSED_ROUTE_TYPES)
                .contains(DELIVERY_PLANNER, ENVELOPE, BUS_IMPLEMENTATION, WRITER);

        for (String routeType : CLOSED_ROUTE_TYPES) {
            for (String u3Capability : List.of(
                    DELIVERY_PLANNER, ENVELOPE, BUS_IMPLEMENTATION, WRITER)) {
                noClasses()
                        .that().haveFullyQualifiedName(routeType)
                        .should().dependOnClassesThat().haveFullyQualifiedName(u3Capability)
                        .check(PRODUCTION_CLASSES);
            }
        }
    }

    @Test
    void onlyTheChannelPublisherBrokerAdaptersAndU2CompositionRootsUseTheNeutralBrokerSpiAndEnvelope() {
        noClasses()
                .that().resideOutsideOfPackages(
                        "com.orion.event.bus..",
                        "com.orion.outbox.core.service..",
                        "com.orion.eventbus.redis..",
                        "com.orion.eventbus.kafka..",
                        "com.orion.outbox.jpa.config..",
                        "com.orion.starter.autoconfigure..",
                        "com.orion.starter.jpa..")
                .should().dependOnClassesThat().haveFullyQualifiedName(BUS_IMPLEMENTATION)
                .check(PRODUCTION_CLASSES);

        noClasses()
                .that().resideInAPackage("com.orion.outbox.core.service..")
                .and().doNotHaveFullyQualifiedName(CHANNEL_PUBLISHER)
                .should().dependOnClassesThat().haveFullyQualifiedName(BUS_IMPLEMENTATION)
                .check(PRODUCTION_CLASSES);

        noClasses()
                .that().resideOutsideOfPackages(
                        "com.orion.event.core.delivery..",
                        "com.orion.eventbus.redis..",
                        "com.orion.eventbus.kafka..")
                .should().dependOnClassesThat().haveFullyQualifiedName(ENVELOPE)
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void plannerAndWriterRemainOwnedByTheTransactionalPublishPath() {
        noClasses()
                .that().resideOutsideOfPackages(
                        "com.orion.event.core.delivery..",
                        "com.orion.starter.jpa..")
                .should().dependOnClassesThat().haveFullyQualifiedName(DELIVERY_PLANNER)
                .check(PRODUCTION_CLASSES);

        noClasses()
                .that().resideOutsideOfPackages(
                        "com.orion.outbox.core.port..",
                        "com.orion.outbox.jpa.writer..",
                        "com.orion.outbox.jpa.config..",
                        "com.orion.spring.event..",
                        "com.orion.starter.jpa..")
                .should().dependOnClassesThat().haveFullyQualifiedName(WRITER)
                .check(PRODUCTION_CLASSES);

        noClasses()
                .that().resideInAPackage("com.orion.spring.event..")
                .and().doNotHaveFullyQualifiedName(DURABLE_PUBLISHER)
                .should().dependOnClassesThat().haveFullyQualifiedName(WRITER)
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void durablePublisherOnlyPlansWritesAndSignalsKeysBeforeCommit() {
        assertThat(PRODUCTION_CLASSES.stream().map(javaClass -> javaClass.getName()))
                .contains(DURABLE_PUBLISHER, CHANNEL_PUBLISHER);

        for (String dispatchType : List.of(
                CHANNEL_PUBLISHER,
                "com.orion.outbox.core.port.OutboxChannelPublisher",
                BUS_IMPLEMENTATION,
                "com.orion.event.bus.DomainEventBus")) {
            noClasses()
                    .that().haveFullyQualifiedName(DURABLE_PUBLISHER)
                    .should().dependOnClassesThat().haveFullyQualifiedName(dispatchType)
                    .check(PRODUCTION_CLASSES);
        }
    }

    @Test
    void aggregateBatchProcessorOnlyUsesTheNeutralDurablePublishingPort() {
        assertThat(PRODUCTION_CLASSES.stream().map(javaClass -> javaClass.getName()))
                .contains(BATCH_PROCESSOR);

        for (String legacyDependency : List.of(
                "com.orion.core.outbox.OutboxEventFactory",
                "com.orion.outbox.jpa.entity.OutboxEvent",
                "com.orion.outbox.jpa.repository.OutboxEventRepository",
                "com.orion.core.event.domain.TransactionCommittedEventPublisher")) {
            noClasses()
                    .that().haveFullyQualifiedName(BATCH_PROCESSOR)
                    .should().dependOnClassesThat().haveFullyQualifiedName(legacyDependency)
                    .check(PRODUCTION_CLASSES);
        }
    }

    @Test
    void durableAndSnapshotListenerPathsCannotReresolveOrUseLegacyPayloadEvents() {
        for (String routeType : List.of(DURABLE_PUBLISHER, SNAPSHOT_LISTENER)) {
            for (String routeInput : SNAPSHOT_ROUTE_INPUTS) {
                noClasses()
                        .that().haveFullyQualifiedName(routeType)
                        .should().dependOnClassesThat().haveFullyQualifiedName(routeInput)
                        .check(PRODUCTION_CLASSES);
            }
        }

        for (String legacyPayloadEvent : List.of(
                "com.orion.spring.event.domain.DomainEventTransactionCommittedEvent",
                "com.orion.spring.event.integration.IntegrationEventTransactionCommittedEvent")) {
            noClasses()
                    .that().haveFullyQualifiedName(DURABLE_PUBLISHER)
                    .should().dependOnClassesThat().haveFullyQualifiedName(legacyPayloadEvent)
                    .check(PRODUCTION_CLASSES);
        }
    }

    @Test
    void compensationUsesOnlyThePersistedSnapshotPath() {
        assertThat(PRODUCTION_CLASSES.stream().map(javaClass -> javaClass.getName()))
                .contains(SNAPSHOT_COMPENSATOR);

        for (String routeInput : SNAPSHOT_ROUTE_INPUTS) {
            noClasses()
                    .that().haveFullyQualifiedName(SNAPSHOT_COMPENSATOR)
                    .should().dependOnClassesThat().haveFullyQualifiedName(routeInput)
                    .check(PRODUCTION_CLASSES);
        }

        for (String legacyDispatchType : List.of(
                "com.orion.event.bus.EventBus",
                "com.orion.event.bus.DomainEventBus",
                "com.orion.event.bus.IntegrationEventBus",
                "com.orion.outbox.core.service.OutboxEventMapper")) {
            noClasses()
                    .that().haveFullyQualifiedName(SNAPSHOT_COMPENSATOR)
                    .should().dependOnClassesThat().haveFullyQualifiedName(legacyDispatchType)
                    .check(PRODUCTION_CLASSES);
        }
    }

    @Test
    void snapshotReaderAndMapperCannotReresolveRoutes() {
        assertThat(PRODUCTION_CLASSES.stream().map(javaClass -> javaClass.getName()))
                .contains(SNAPSHOT_READER, JPA_SNAPSHOT_READER, JPA_OUTBOX_MAPPER);

        for (String snapshotType : List.of(SNAPSHOT_READER, JPA_SNAPSHOT_READER, JPA_OUTBOX_MAPPER)) {
            for (String routeInput : SNAPSHOT_ROUTE_INPUTS) {
                noClasses()
                        .that().haveFullyQualifiedName(snapshotType)
                        .should().dependOnClassesThat().haveFullyQualifiedName(routeInput)
                        .check(PRODUCTION_CLASSES);
            }
        }
    }

    @Test
    void eventBusAndCodecShapesStaySerializerAndRouteNeutral() {
        assertThat(Arrays.stream(EventBus.class.getDeclaredMethods()).map(Method::getName))
                .containsExactlyInAnyOrder("domain", "integration", "publish");
        assertThat(Arrays.stream(EventJsonCodec.class.getDeclaredMethods())
                .flatMap(method -> Arrays.stream(method.getParameterTypes())))
                .noneMatch(type -> type.getName().startsWith("com.google.gson"));
        assertThat(Arrays.stream(EventJsonCodec.class.getDeclaredMethods()).map(Method::getReturnType))
                .noneMatch(type -> type.getName().startsWith("com.google.gson"));

        noClasses()
                .that().resideInAPackage("com.orion.event..")
                .should().dependOnClassesThat().resideInAnyPackage("com.google.gson..")
                .check(PRODUCTION_CLASSES);
    }
}
