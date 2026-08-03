package com.orion.it.arch;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * U5 guard: the legacy Integration model and the dual-bus surface must be physically retired.
 */
@DisplayName("U5 guard: Integration family and dual bus are retired")
class U5IntegrationRetirementGuardTest {

    private static final Set<String> RETIRED_SOURCE_FILES = Set.of(
            "orion-api/src/main/java/com/orion/api/event/IntegrationEvent.java",
            "orion-api/src/main/java/com/orion/api/event/data/IntegrationEventData.java",
            "orion-core/src/main/java/com/orion/core/event/data/GenericIntegrationEventData.java",
            "orion-core/src/main/java/com/orion/core/event/integration/IntegrationEvent.java",
            "orion-core/src/main/java/com/orion/core/event/integration/IntegrationHandler.java",
            "orion-event-core/src/main/java/com/orion/event/bus/DomainEventBus.java",
            "orion-event-core/src/main/java/com/orion/event/bus/IntegrationEventBus.java",
            "orion-event-core/src/main/java/com/orion/event/core/integration/BrokerPosition.java",
            "orion-event-core/src/main/java/com/orion/event/core/integration/IntegrationEventConsumer.java",
            "orion-event-core/src/main/java/com/orion/event/core/integration/IntegrationEventDataHandler.java",
            "orion-event-core/src/main/java/com/orion/event/core/integration/IntegrationEventTopicProvider.java",
            "orion-event-core/src/main/java/com/orion/event/core/integration/IntegrationEventTypeResolver.java",
            "orion-event-core/src/main/java/com/orion/event/core/integration/PositionedIntegrationEventData.java",
            "orion-event-core/src/main/java/com/orion/event/core/integration/SimpleBrokerPosition.java",
            "orion-event-core/src/main/java/com/orion/event/core/integration/TopicResolver.java",
            "orion-spring/src/main/java/com/orion/spring/event/domain/DomainEventTransactionCommittedEvent.java",
            "orion-spring/src/main/java/com/orion/spring/event/integration/IntegrationEventHandlerInvoker.java",
            "orion-spring/src/main/java/com/orion/spring/event/integration/IntegrationEventTransactionCommittedEvent.java",
            "orion-spring/src/main/java/com/orion/spring/event/integration/TopicRegistry.java",
            "orion-event-bus-inmemory/src/main/java/com/orion/eventbus/inmemory/NoOpIntegrationEventBus.java",
            "orion-event-bus-inmemory/src/main/java/com/orion/eventbus/inmemory/SimpleEventBusManager.java",
            "orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/KafkaIntegrationEventConsumptionException.java",
            "orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/KafkaIntegrationEventListener.java",
            "orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/codec/KafkaIntegrationEventDeserializer.java",
            "orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/codec/KafkaReceivedIntegrationEventData.java",
            "orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/codec/IntegrationEventDeserializer.java",
            "orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/codec/ReceivedIntegrationEventData.java",
            "orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/codec/RedisReceivedIntegrationEventData.java"
    );

    private static final Set<String> RETIRED_TYPES = Set.of(
            "com.orion.api.event.IntegrationEvent",
            "com.orion.api.event.data.IntegrationEventData",
            "com.orion.core.event.data.GenericIntegrationEventData",
            "com.orion.core.event.integration.IntegrationEvent",
            "com.orion.core.event.integration.IntegrationHandler",
            "com.orion.event.bus.DomainEventBus",
            "com.orion.event.bus.IntegrationEventBus",
            "com.orion.event.core.integration.IntegrationEventConsumer",
            "com.orion.event.core.integration.IntegrationEventDataHandler",
            "com.orion.event.core.integration.IntegrationEventTopicProvider",
            "com.orion.event.core.integration.IntegrationEventTypeResolver",
            "com.orion.event.core.integration.PositionedIntegrationEventData",
            "com.orion.event.core.integration.TopicResolver",
            "com.orion.spring.event.integration.IntegrationEventHandlerInvoker",
            "com.orion.spring.event.integration.IntegrationEventTransactionCommittedEvent",
            "com.orion.spring.event.integration.TopicRegistry",
            "com.orion.eventbus.inmemory.SimpleEventBusManager",
            "com.orion.eventbus.kafka.KafkaIntegrationEventConsumptionException",
            "com.orion.eventbus.kafka.KafkaIntegrationEventListener",
            "com.orion.eventbus.kafka.codec.KafkaIntegrationEventDeserializer",
            "com.orion.eventbus.kafka.codec.KafkaReceivedIntegrationEventData",
            "com.orion.eventbus.redis.codec.IntegrationEventDeserializer",
            "com.orion.eventbus.redis.codec.ReceivedIntegrationEventData",
            "com.orion.eventbus.redis.codec.RedisReceivedIntegrationEventData"
    );

    private static final Set<String> SKIP_DIRECTORIES = Set.of("target", ".git", ".idea", "node_modules");
    private static final String SELF =
            "orion-integration-test/src/test/java/com/orion/it/arch/U5IntegrationRetirementGuardTest.java";

    @Test
    void retiredSourceFilesAreAbsent() {
        Path root = findRepoRoot();
        List<String> remaining = RETIRED_SOURCE_FILES.stream()
                .filter(path -> Files.exists(root.resolve(path)))
                .sorted()
                .toList();

        assertThat(remaining).as("U5 source deletion set must be absent: %s", remaining).isEmpty();
    }

    @Test
    void retiredTypesAreAbsent() {
        List<String> present = RETIRED_TYPES.stream()
                .filter(U5IntegrationRetirementGuardTest::isLoadable)
                .sorted()
                .toList();

        assertThat(present).as("U5 retired types must not be loadable: %s", present).isEmpty();
    }

    @Test
    void activeJavaAndPomFilesContainNoRetiredFqn() throws IOException {
        Path root = findRepoRoot();
        List<String> violations = new ArrayList<>();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                return SKIP_DIRECTORIES.contains(dir.getFileName().toString())
                        ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                String relative = root.relativize(file).toString().replace('\\', '/');
                if (SELF.equals(relative)
                        || relative.startsWith("src/test/")
                        || relative.contains("/src/test/")
                        || !(relative.endsWith(".java") || relative.endsWith("pom.xml"))) {
                    return FileVisitResult.CONTINUE;
                }
                String source = Files.readString(file)
                        .replaceAll("(?s)/\\*.*?\\*/", "")
                        .replaceAll("(?m)//.*$", "");
                RETIRED_TYPES.stream()
                        .filter(type -> source.contains(type))
                        .forEach(type -> violations.add(relative + " <- " + type));
                return FileVisitResult.CONTINUE;
            }
        });

        assertThat(violations)
                .as("U5 retired FQNs must not remain in active sources or POMs:%n%s",
                        violations.isEmpty() ? "(none)" : String.join("\n", violations))
                .isEmpty();
    }

    private static boolean isLoadable(String type) {
        try {
            Class.forName(type);
            return true;
        } catch (ClassNotFoundException ignored) {
            return false;
        }
    }

    private static Path findRepoRoot() {
        Path current = Path.of("").toAbsolutePath().normalize();
        while (current != null && !Files.exists(current.resolve(".git"))) {
            current = current.getParent();
        }
        if (current == null) {
            throw new IllegalStateException("Cannot locate repository root");
        }
        return current;
    }
}
