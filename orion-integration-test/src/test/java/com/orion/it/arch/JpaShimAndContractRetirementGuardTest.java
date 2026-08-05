package com.orion.it.arch;

import com.orion.api.event.data.DomainEventEnvelope;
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
 * SR-4a 守卫：已批准的 JPA shim 和废弃契约退役必须保持完整。
 *
 * <p>守卫覆盖源文件清单、Java/资源/POM 中的有效 FQN 引用、已接收事件的构造器形状、两个公开
 * Outbox 契约，以及仅为已退役 API 存在的 Maven 依赖边。检查有效 Java 引用前会先剥离 Java
 * 注释；历史文档单独检查。</p>
 */
@DisplayName("SR-4a guard: JPA shims and deprecated contracts are retired")
class JpaShimAndContractRetirementGuardTest {

    private static final Set<String> RETIRED_TYPES = Set.of(
            "com.orion.jpa.extension.ReadDb",
            "com.orion.jpa.extension.QueryDslHelper",
            "com.orion.query.jpa.ReadDb",
            "com.orion.query.jpa.QueryDslHelper",
            "com.orion.outbox.core.port.OutboxEventEntity",
            "com.orion.outbox.core.port.OutboxEventFactory",
            "com.orion.outbox.core.port.OutboxRepository"
    );

    private static final Set<String> RETIRED_FILES = Set.of(
            "orion-jpa/src/main/java/com/orion/jpa/extension/ReadDb.java",
            "orion-jpa/src/main/java/com/orion/jpa/extension/QueryDslHelper.java",
            "orion-query-jpa/src/main/java/com/orion/query/jpa/ReadDb.java",
            "orion-query-jpa/src/main/java/com/orion/query/jpa/QueryDslHelper.java",
            "orion-query-jpa/src/test/java/com/orion/query/jpa/ReadDbJpaTest.java",
            "orion-query-jpa/src/test/java/com/orion/query/jpa/Sample.java",
            "orion-query-jpa/src/test/resources/META-INF/persistence.xml",
            "orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/entity/OutboxEventEntityCompatTest.java",
            "orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxEventEntity.java",
            "orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxEventFactory.java",
            "orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxRepository.java"
    );

    private static final Set<String> EVENT_TYPE_CALL_SITES = Set.of(
            "orion-core/src/main/java/com/orion/core/outbox/OutboxEventEntity.java",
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
        assertThatThrownBy(() -> ReceivedEvent.class.getDeclaredConstructor(DomainEventEnvelope.class))
                .isInstanceOf(NoSuchMethodException.class);
        assertThat(ReceivedEvent.class.getDeclaredConstructor(DomainEventEnvelope.class, String.class))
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
    @DisplayName("the canonical outbox contract exposes only abstract getEventKind")
    void canonicalOutboxContractExposesOnlyAbstractGetEventKind() throws Exception {
        assertNoDeclaredMethod(com.orion.core.outbox.OutboxEventEntity.class, "getEventType");

        var coreEventKind = com.orion.core.outbox.OutboxEventEntity.class.getDeclaredMethod("getEventKind");
        assertThat(coreEventKind.isDefault()).isFalse();
        assertThat(Modifier.isAbstract(coreEventKind.getModifiers())).isTrue();
        assertThat(coreEventKind.getReturnType())
                .isEqualTo(com.orion.core.outbox.OutboxEventEntity.EventType.class);

        assertNoDeclaredMethod(OutboxEvent.class, "getEventType");
        assertThat(OutboxEvent.class.getMethod("getEventKind").getReturnType())
                .isEqualTo(com.orion.core.outbox.OutboxEventEntity.EventType.class);
    }

    @Test
    @DisplayName("retired port outbox contracts are absent from the runtime classpath")
    void retiredPortOutboxContractsAreAbsent() {
        for (String typeName : Set.of(
                "com.orion.outbox.core.port.OutboxEventEntity",
                "com.orion.outbox.core.port.OutboxEventFactory",
                "com.orion.outbox.core.port.OutboxRepository")) {
            assertThatThrownBy(() -> Class.forName(typeName))
                    .as("retired type must not load: %s", typeName)
                    .isInstanceOf(ClassNotFoundException.class);
        }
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
    @DisplayName("the obsolete JPA API Maven edge is absent")
    void obsoleteMavenEdgeIsGone() throws IOException {
        Path root = findRepoRoot();
        String jpaPom = Files.readString(root.resolve("orion-jpa/pom.xml"));

        assertThat(jpaPom).doesNotContain("<artifactId>orion-query-jpa</artifactId>");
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
