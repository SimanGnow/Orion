package com.orion.it.arch;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.event.core.delivery.DomainEventDataSnapshot;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.jpa.GenericDomainEventData;
import com.orion.projection.LocalProjectionRegistrar;
import com.orion.projection.Projection;
import com.orion.projection.ProjectionRegistrar;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.TypeVariable;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * U6-S2 守卫：运行时事件模型只能以 DomainEvent + DomainEventEnvelope 为公共契约。
 */
@DisplayName("U6 guard: domain event model has one event contract")
class DomainEventModelConvergenceGuardTest {

    private static final String RETIRED_EVENT_DATA_FQN = "com.orion.api.event.data.EventData";
    private static final String RETIRED_EVENT_DATA_SOURCE =
            "orion-api/src/main/java/com/orion/api/event/data/EventData.java";
    private static final String SELF =
            "orion-integration-test/src/test/java/com/orion/it/arch/DomainEventModelConvergenceGuardTest.java";
    private static final Set<String> SKIP_DIRECTORIES = Set.of(
            "target", ".git", ".idea", "graphify-out", "node_modules");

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
    void domainEventEnvelopeIsBoundToDomainEventAndOwnsAggregateIdentity()
            throws ClassNotFoundException, NoSuchMethodException {
        assertThatCode(() -> Class.forName("com.orion.api.event.data.DomainEventEnvelope"))
                .doesNotThrowAnyException();
        Class<?> envelope = Class.forName("com.orion.api.event.data.DomainEventEnvelope");
        assertThat(envelope.getTypeParameters()).hasSize(1);
        TypeVariable<?> eventType = envelope.getTypeParameters()[0];

        assertThat(eventType.getBounds()).containsExactly(DomainEvent.class);
        assertThat(envelope.getDeclaredMethods())
                .extracting(Method::getName)
                .containsExactlyInAnyOrder("getEventId", "getPayload", "getTimestamp", "getArId");
        assertThat(envelope.getDeclaredMethod("getEventId").getReturnType())
                .isEqualTo(String.class);
        assertThat(envelope.getDeclaredMethod("getPayload").getReturnType())
                .isEqualTo(DomainEvent.class);
        assertThat(envelope.getDeclaredMethod("getTimestamp").getReturnType())
                .isEqualTo(Instant.class);
        assertThat(envelope.getDeclaredMethod("getArId").getReturnType())
                .isEqualTo(String.class);
        assertThat(Modifier.isAbstract(envelope.getDeclaredMethod("getArId").getModifiers()))
                .as("DomainEventEnvelope#getArId must remain abstract")
                .isTrue();
    }

    @Test
    void domainEventEnvelopeIsAnInterfaceImplementedByCanonicalWrappers() {
        assertThat(DomainEventEnvelope.class.isInterface())
                .as("DomainEventEnvelope must remain an interface")
                .isTrue();

        assertThat(List.of(
                ReceivedEventEnvelope.class,
                DomainEventDataSnapshot.class,
                GenericDomainEventData.class))
                .allSatisfy(implementation -> {
                    assertThat(DomainEventEnvelope.class.isAssignableFrom(implementation))
                            .as("%s must implement DomainEventEnvelope", implementation.getName())
                            .isTrue();
                    assertThat(implementation.getInterfaces())
                            .as("%s must directly implement DomainEventEnvelope", implementation.getName())
                            .contains(DomainEventEnvelope.class);
                });
    }

    @Test
    void eventDataIsRetired() {
        assertThatThrownBy(() -> Class.forName("com.orion.api.event.data.EventData"))
                .isInstanceOf(ClassNotFoundException.class);
    }

    @Test
    void eventDataSourceAndActiveFqnReferencesAreRetired() throws IOException {
        Path repoRoot = findRepoRoot();

        assertThat(repoRoot.resolve(RETIRED_EVENT_DATA_SOURCE))
                .as("retired EventData source must remain absent")
                .doesNotExist();
        assertThat(findActiveEventDataReferences(repoRoot))
                .as("active Java sources must not reference %s", RETIRED_EVENT_DATA_FQN)
                .isEmpty();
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

    private static List<String> findActiveEventDataReferences(Path repoRoot) throws IOException {
        List<String> violations = new ArrayList<>();
        Files.walkFileTree(repoRoot, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                return SKIP_DIRECTORIES.contains(dir.getFileName().toString())
                        ? FileVisitResult.SKIP_SUBTREE
                        : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                String relativePath = repoRoot.relativize(file).toString().replace('\\', '/');
                if (relativePath.endsWith(".java")
                        && !SELF.equals(relativePath)
                        && Files.readString(file).contains(RETIRED_EVENT_DATA_FQN)) {
                    violations.add(relativePath);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return violations.stream().sorted().toList();
    }

    private static Path findRepoRoot() {
        Path current = Path.of("").toAbsolutePath().normalize();
        while (current != null) {
            if (Files.isDirectory(current.resolve("orion-api"))
                    && Files.isDirectory(current.resolve("orion-integration-test"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("Orion repository root not found");
    }
}
