package com.orion.it.arch;

import com.orion.event.bus.EventBus;
import com.orion.spring.event.EventPublisherListener;
import com.orion.spring.event.domain.DomainEventTransactionCommittedEvent;
import com.orion.spring.event.integration.IntegrationEventTransactionCommittedEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.event.TransactionalEventListener;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * U2 is an activation phase, not the U5/U6 retirement phase. These source guards make that boundary executable:
 * legacy type shapes remain available while production dispatch is snapshot-only and origin-consumer receipt logic
 * remains only a persisted/wire reserve.
 */
@DisplayName("U2 guard: phase boundaries remain closed")
class U2PhaseBoundaryGuardTest {

    private static final Pattern ORIGIN_CONSUMER_REFERENCE =
            Pattern.compile("\\boriginConsumerId\\b|\\borigin_consumer_id\\b");

    private static final List<String> RESERVED_ORIGIN_CONSUMER_SOURCES = List.of(
            "orion-core/src/main/java/com/orion/core/outbox/OutboxEventEntity.java",
            "orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/codec/KafkaReceivedEventDeserializer.java",
            "orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/codec/RedisReceivedEventDeserializer.java",
            "orion-event-core/src/main/java/com/orion/event/core/delivery/OutboxDelivery.java",
            "orion-event-core/src/main/java/com/orion/event/core/delivery/PublishedEventEnvelope.java",
            "orion-event-core/src/main/java/com/orion/event/core/receive/ReceivedEventEnvelope.java",
            "orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxEventEntity.java",
            "orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/entity/OutboxEvent.java");

    @Test
    @DisplayName("U5 compatibility types and dual-bus accessors remain until their dedicated retirement phase")
    void u5RetirementsHaveNotBeenPulledIntoU2() throws IOException {
        Path root = findRepoRoot();
        for (String source : List.of(
                "orion-api/src/main/java/com/orion/api/event/IntegrationEvent.java",
                "orion-api/src/main/java/com/orion/api/event/data/IntegrationEventData.java",
                "orion-core/src/main/java/com/orion/core/event/integration/IntegrationEvent.java",
                "orion-event-bus-inmemory/src/main/java/com/orion/eventbus/inmemory/NoOpIntegrationEventBus.java",
                "orion-event-core/src/main/java/com/orion/event/bus/IntegrationEventBus.java",
                "orion-spring/src/main/java/com/orion/spring/event/domain/DomainEventTransactionCommittedEvent.java",
                "orion-spring/src/main/java/com/orion/spring/event/integration/IntegrationEventTransactionCommittedEvent.java")) {
            assertThat(root.resolve(source)).as("U5-retired compatibility source %s", source).exists();
        }

        assertThat(Stream.of(EventBus.class.getDeclaredMethods()).map(method -> method.getName()).toList())
                .contains("domain", "integration", "publish");
    }

    @Test
    @DisplayName("legacy committed events retain only source shape and cannot reactivate an AFTER_COMMIT route")
    void legacyCommittedEventsAreNotTransactionalListenersInU2() throws NoSuchMethodException {
        assertThat(EventPublisherListener.class
                .getMethod("handle", DomainEventTransactionCommittedEvent.class)
                .isAnnotationPresent(TransactionalEventListener.class)).isFalse();
        assertThat(EventPublisherListener.class
                .getMethod("handle", IntegrationEventTransactionCommittedEvent.class)
                .isAnnotationPresent(TransactionalEventListener.class)).isFalse();
    }

    @Test
    @DisplayName("V063/U5 migration is absent while U2 owns only V062 contract activation")
    void v063IsNotIntroducedBeforeU5() throws IOException {
        Path migrations = findRepoRoot().resolve("orion-outbox/orion-outbox-jpa/src/main/resources/db/migration");
        try (Stream<Path> paths = Files.list(migrations)) {
            assertThat(paths.map(path -> path.getFileName().toString())
                    .filter(name -> name.startsWith("V2_0_0_063"))
                    .toList())
                    .as("U2 must not ship a U5/V063 migration")
                    .isEmpty();
        }
    }

    @Test
    @DisplayName("origin consumer is only a snapshot/wire reservation; receipt ownership remains configured consumerId")
    void originConsumerReceiptActivationRemainsClosedUntilU6() throws IOException {
        Path root = findRepoRoot();
        List<String> actual;
        try (Stream<Path> sources = productionJavaSources(root)) {
            actual = sources
                    .filter(path -> ORIGIN_CONSUMER_REFERENCE.matcher(readUnchecked(path)).find())
                    .map(path -> root.relativize(path).toString())
                    .sorted()
                    .toList();
        }

        assertThat(actual)
                .as("new origin-consumer production uses require the explicit U6 receipt decision")
                .containsExactlyElementsOf(RESERVED_ORIGIN_CONSUMER_SOURCES);

        String receiptInvoker = Files.readString(root.resolve(
                "orion-spring/src/main/java/com/orion/spring/event/receive/ReceivedEventHandlerInvoker.java"));
        assertThat(receiptInvoker)
                .contains("repository.save(envelope, consumerId)")
                .doesNotContain("originConsumerId");
    }

    private static Stream<Path> productionJavaSources(Path root) throws IOException {
        return Files.walk(root)
                .filter(path -> path.getFileName().toString().endsWith(".java"))
                .filter(path -> {
                    String relative = root.relativize(path).toString();
                    return !relative.contains("/src/test/")
                            && !relative.contains("/target/")
                            && !relative.startsWith(".git/");
                });
    }

    private static String readUnchecked(Path path) {
        try {
            return Files.readString(path);
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot read source " + path, exception);
        }
    }

    private static Path findRepoRoot() {
        Path current = Paths.get("").toAbsolutePath().normalize();
        while (current != null) {
            if (Files.exists(current.resolve("pom.xml"))
                    && Files.isDirectory(current.resolve("orion-integration-test"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("repository root not found");
    }
}
