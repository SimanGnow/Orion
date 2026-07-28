package com.orion.it.arch;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.jpa.entity.ReceivedEvent;
import com.orion.outbox.jpa.entity.OutboxEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * SR-4a guard: the approved JPA shim and deprecated-contract retirement must remain complete.
 *
 * <p>The guard covers the source manifest, active Java/resource/POM FQN references,
 * the received-event constructor shape, both public outbox contracts, and the Maven
 * edges that existed only for retired APIs. Java comments are stripped before active
 * Java-reference checks; historical documentation is checked separately.</p>
 */
@DisplayName("SR-4a guard: JPA shims and deprecated contracts are retired")
class JpaShimAndContractRetirementGuardTest {

    private static final Set<String> RETIRED_TYPES = Set.of(
            "com.orion.jpa.extension.ReadDb",
            "com.orion.jpa.extension.QueryDslHelper",
            "com.orion.query.jpa.ReadDb",
            "com.orion.query.jpa.QueryDslHelper"
    );

    private static final Set<String> RETIRED_FILES = Set.of(
            "orion-jpa/src/main/java/com/orion/jpa/extension/ReadDb.java",
            "orion-jpa/src/main/java/com/orion/jpa/extension/QueryDslHelper.java",
            "orion-query-jpa/src/main/java/com/orion/query/jpa/ReadDb.java",
            "orion-query-jpa/src/main/java/com/orion/query/jpa/QueryDslHelper.java",
            "orion-query-jpa/src/test/java/com/orion/query/jpa/ReadDbJpaTest.java",
            "orion-query-jpa/src/test/java/com/orion/query/jpa/Sample.java",
            "orion-query-jpa/src/test/resources/META-INF/persistence.xml",
            "orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/entity/OutboxEventEntityCompatTest.java"
    );

    private static final Set<String> EVENT_TYPE_CALL_SITES = Set.of(
            "orion-core/src/main/java/com/orion/core/outbox/OutboxEventEntity.java",
            "orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxEventEntity.java",
            "orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/entity/OutboxEvent.java",
            "orion-test-support-jpa/src/test/java/com/orion/test/jpa/outbox/OutboxRowFixturesTest.java"
    );

    private static final Set<String> SKIP_DIRECTORIES = Set.of(
            "target", ".git", ".idea", "graphify-out", "node_modules"
    );

    private static final String SELF =
            "orion-integration-test/src/test/java/com/orion/it/arch/JpaShimAndContractRetirementGuardTest.java";

    private static final Pattern LEGACY_EVENT_TYPE_METHOD =
            Pattern.compile("\\bgetEventType\\s*\\(");

    @Test
    @DisplayName("SR-4a manifest files are absent")
    void manifestFilesAreGone() {
        Path root = findRepoRoot();
        List<String> remaining = RETIRED_FILES.stream()
                .filter(path -> Files.exists(root.resolve(path)))
                .sorted()
                .toList();

        assertThat(remaining)
                .as("SR-4a retired files must be absent: %s", remaining)
                .isEmpty();
    }

    @Test
    @DisplayName("active Java, resources, and POMs contain no retired FQN")
    void activeJavaResourcesAndPomsContainNoRetiredFqn() throws IOException {
        List<String> violations = findRetiredFqnReferences(findRepoRoot());

        assertThat(violations)
                .as("SR-4a retired types must have no active FQN/reflection/configuration references:%n%s",
                        violations.isEmpty() ? "(none)" : String.join(System.lineSeparator(), violations))
                .isEmpty();
    }

    @Test
    @DisplayName("the old ReceivedEvent constructor is absent and the consumer-aware constructor remains")
    void oldReceivedEventConstructorIsGoneAndConsumerAwareOneRemains() throws Exception {
        assertThatThrownBy(() -> ReceivedEvent.class.getDeclaredConstructor(IntegrationEventData.class))
                .isInstanceOf(NoSuchMethodException.class);
        assertThat(ReceivedEvent.class.getDeclaredConstructor(IntegrationEventData.class, String.class))
                .isNotNull();

        String repository = stripComments(Files.readString(findRepoRoot().resolve(
                "orion-jpa/src/main/java/com/orion/jpa/repository/JpaReceivedEventRepository.java")));
        assertThat(Pattern.compile("new\\s+ReceivedEvent\\s*\\(\\s*eventData\\s*,\\s*consumerId\\s*\\)")
                .matcher(repository).find())
                .isTrue();
        assertThat(Pattern.compile("new\\s+ReceivedEvent\\s*\\(\\s*eventData\\s*\\)")
                .matcher(repository).find())
                .isFalse();
    }

    @Test
    @DisplayName("both outbox contracts expose only abstract getEventKind")
    void outboxContractsExposeOnlyAbstractGetEventKind() throws Exception {
        assertNoDeclaredMethod(com.orion.core.outbox.OutboxEventEntity.class, "getEventType");
        assertNoDeclaredMethod(com.orion.outbox.core.port.OutboxEventEntity.class, "getEventType");

        var coreEventKind = com.orion.core.outbox.OutboxEventEntity.class.getDeclaredMethod("getEventKind");
        assertThat(coreEventKind.isDefault()).isFalse();
        assertThat(Modifier.isAbstract(coreEventKind.getModifiers())).isTrue();
        assertThat(coreEventKind.getReturnType())
                .isEqualTo(com.orion.core.outbox.OutboxEventEntity.EventType.class);

        var portEventKind = com.orion.outbox.core.port.OutboxEventEntity.class.getDeclaredMethod("getEventKind");
        assertThat(portEventKind.isDefault()).isFalse();
        assertThat(Modifier.isAbstract(portEventKind.getModifiers())).isTrue();
        assertThat(portEventKind.getReturnType())
                .isEqualTo(com.orion.outbox.core.port.OutboxEventEntity.EventType.class);

        assertNoDeclaredMethod(OutboxEvent.class, "getEventType");
        assertThat(OutboxEvent.class.getMethod("getEventKind").getReturnType())
                .isEqualTo(com.orion.core.outbox.OutboxEventEntity.EventType.class);
    }

    @Test
    @DisplayName("active outbox sources no longer mention getEventType")
    void activeOutboxSourcesNoLongerMentionGetEventType() throws IOException {
        Path root = findRepoRoot();
        List<String> offenders = new ArrayList<>();
        for (String path : EVENT_TYPE_CALL_SITES) {
            if (LEGACY_EVENT_TYPE_METHOD.matcher(stripComments(Files.readString(root.resolve(path)))).find()) {
                offenders.add(path);
            }
        }
        offenders.sort(String::compareTo);

        assertThat(offenders)
                .as("active SR-4a outbox sources must not mention getEventType: %s", offenders)
                .isEmpty();
    }

    @Test
    @DisplayName("Maven edges used only by retired JPA APIs are absent")
    void obsoleteMavenEdgesAreGone() throws IOException {
        Path root = findRepoRoot();
        String jpaPom = Files.readString(root.resolve("orion-jpa/pom.xml"));
        String queryJpaPom = Files.readString(root.resolve("orion-query-jpa/pom.xml"));

        assertThat(jpaPom).doesNotContain("<artifactId>orion-query-jpa</artifactId>");
        assertThat(queryJpaPom).doesNotContain("<artifactId>h2</artifactId>");
        assertThat(queryJpaPom).doesNotContain("<include>com.h2database:h2</include>");
    }

    @Test
    @DisplayName("the retained query-JPA module and Querydsl wrapper surface remain")
    void retainedQueryJpaSurfaceRemains() throws IOException {
        Path root = findRepoRoot();

        assertThat(Files.readString(root.resolve("pom.xml")))
                .contains("<module>orion-query-jpa</module>");
        assertThat(Files.isRegularFile(root.resolve(
                "orion-query-jpa/src/main/java/com/orion/query/jpa/QuerydslWrapper.java")))
                .isTrue();
        assertThat(Files.isRegularFile(root.resolve(
                "orion-query-jpa/src/test/java/com/orion/query/jpa/QuerydslWrapperTest.java")))
                .isTrue();
    }

    private static List<String> findRetiredFqnReferences(Path root) throws IOException {
        List<String> violations = new ArrayList<>();
        Files.walkFileTree(root, Set.of(), Integer.MAX_VALUE, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                return SKIP_DIRECTORIES.contains(dir.getFileName().toString())
                        ? FileVisitResult.SKIP_SUBTREE
                        : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                String relative = root.relativize(file).toString().replace('\\', '/');
                if (SELF.equals(relative) || !isAuditedFile(relative)) {
                    return FileVisitResult.CONTINUE;
                }
                String raw = Files.readString(file);
                String scanned = isJavaSource(relative) ? stripComments(raw) : raw;
                RETIRED_TYPES.stream()
                        .filter(type -> exactTypePattern(type).matcher(scanned).find())
                        .forEach(type -> violations.add(relative + " <- " + type));
                return FileVisitResult.CONTINUE;
            }
        });
        violations.sort(String::compareTo);
        return violations;
    }

    private static void assertNoDeclaredMethod(Class<?> type, String methodName) {
        assertThatThrownBy(() -> type.getDeclaredMethod(methodName))
                .isInstanceOf(NoSuchMethodException.class);
    }

    private static boolean isAuditedFile(String relative) {
        return isJavaSource(relative)
                || relative.contains("/src/main/resources/")
                || relative.contains("/src/test/resources/")
                || relative.equals("pom.xml")
                || relative.endsWith("/pom.xml");
    }

    private static boolean isJavaSource(String relative) {
        return relative.endsWith(".java")
                && (relative.contains("/src/main/java/") || relative.contains("/src/test/java/"));
    }

    private static Pattern exactTypePattern(String type) {
        return Pattern.compile("(?<![\\w$])" + Pattern.quote(type) + "(?![\\w$])");
    }

    private static String stripComments(String source) {
        return source.replaceAll("(?s)/\\*.*?\\*/", "")
                .replaceAll("(?m)//.*$", "");
    }

    private static Path findRepoRoot() {
        Path directory = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        while (directory != null && Files.isDirectory(directory)) {
            if (Files.isDirectory(directory.resolve("orion-core"))
                    && Files.isDirectory(directory.resolve("orion-api"))) {
                return directory;
            }
            directory = directory.getParent();
        }
        throw new IllegalStateException("Repository root not found");
    }
}
