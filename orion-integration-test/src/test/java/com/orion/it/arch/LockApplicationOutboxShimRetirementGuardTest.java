package com.orion.it.arch;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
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

/**
 * SR-3b guard: approved lock/application/outbox compatibility shims must not return.
 *
 * <p>The guard covers the source manifest, exact FQN and reflection/configuration
 * references, and same-package simple-name inheritance edges. Java comments are
 * stripped before the active-reference scan; documentation is recorded separately.</p>
 */
@DisplayName("SR-3b guard: lock/application/outbox shims are retired")
class LockApplicationOutboxShimRetirementGuardTest {

    private static final Set<String> RETIRED_TYPES = Set.of(
            "com.orion.core.lock.DistributedLock",
            "com.orion.core.lock.LockAdapter",
            "com.orion.core.exception.OrionLockException",
            "com.orion.core.application.Command",
            "com.orion.core.application.Query",
            "com.orion.core.application.Request",
            "com.orion.core.application.annotation.CommandHandler",
            "com.orion.core.application.annotation.QueryHandler",
            "com.orion.core.application.annotation.Subscribe",
            "com.orion.core.application.mediator.PipelineBehavior",
            "com.orion.core.domain.EntityId",
            "com.orion.core.outbox.WorkerIdGenerator",
            "com.orion.core.outbox.DefaultWorkerIdGenerator",
            "com.orion.core.outbox.OutboxRepository"
    );

    private static final Set<String> RETIRED_SOURCE_FILES = Set.of(
            "orion-core/src/main/java/com/orion/core/lock/DistributedLock.java",
            "orion-core/src/main/java/com/orion/core/lock/LockAdapter.java",
            "orion-core/src/main/java/com/orion/core/exception/OrionLockException.java",
            "orion-core/src/main/java/com/orion/core/application/Command.java",
            "orion-core/src/main/java/com/orion/core/application/Query.java",
            "orion-core/src/main/java/com/orion/core/application/Request.java",
            "orion-core/src/main/java/com/orion/core/application/annotation/CommandHandler.java",
            "orion-core/src/main/java/com/orion/core/application/annotation/QueryHandler.java",
            "orion-core/src/main/java/com/orion/core/application/annotation/Subscribe.java",
            "orion-core/src/main/java/com/orion/core/application/mediator/PipelineBehavior.java",
            "orion-core/src/main/java/com/orion/core/domain/EntityId.java",
            "orion-core/src/main/java/com/orion/core/outbox/WorkerIdGenerator.java",
            "orion-core/src/main/java/com/orion/core/outbox/DefaultWorkerIdGenerator.java",
            "orion-core/src/main/java/com/orion/core/outbox/OutboxRepository.java"
    );

    private static final Set<String> SKIP_DIRECTORIES = Set.of(
            "target", ".git", ".idea", "graphify-out", "node_modules"
    );

    private static final String SELF =
            "orion-integration-test/src/test/java/com/orion/it/arch/LockApplicationOutboxShimRetirementGuardTest.java";

    @Test
    @DisplayName("manifest contains no remaining source file")
    void manifestSourceFilesAreGone() {
        Path repoRoot = findRepoRoot();
        List<String> remaining = RETIRED_SOURCE_FILES.stream()
                .filter(relativePath -> Files.exists(repoRoot.resolve(relativePath)))
                .sorted()
                .toList();

        assertThat(remaining)
                .as("SR-3b manifest source files must be absent: %s", remaining)
                .isEmpty();
    }

    @Test
    @DisplayName("active Java, resources, and Maven descriptors contain no retired FQN")
    void noRetiredTypeReferencesOnActiveRoutes() throws IOException {
        Path repoRoot = findRepoRoot();
        List<String> violations = new ArrayList<>();

        Files.walkFileTree(repoRoot, Set.of(), Integer.MAX_VALUE,
                new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                        return SKIP_DIRECTORIES.contains(dir.getFileName().toString())
                                ? FileVisitResult.SKIP_SUBTREE
                                : FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                        String relativePath = repoRoot.relativize(file).toString().replace('\\', '/');
                        if (SELF.equals(relativePath) || !isAuditedFile(relativePath)) {
                            return FileVisitResult.CONTINUE;
                        }
                        String content = Files.readString(file);
                        String scanned = isJavaSource(relativePath) ? stripComments(content) : content;
                        RETIRED_TYPES.stream()
                                .filter(type -> exactTypePattern(type).matcher(scanned).find())
                                .forEach(type -> violations.add(relativePath + " <- " + type));
                        return FileVisitResult.CONTINUE;
                    }
                });

        assertThat(violations)
                .as("SR-3b retired types must have no active FQN/reflection/configuration references:%n%s",
                        violations.isEmpty() ? "(none)" : String.join(System.lineSeparator(), violations))
                .isEmpty();
    }

    @Test
    @DisplayName("same-package simple-name inheritance edges no longer resolve to retired types")
    void noRetiredSimpleNameEdgesInFormerPackages() throws IOException {
        Path repoRoot = findRepoRoot();
        List<String> violations = new ArrayList<>();

        for (String retiredType : RETIRED_TYPES) {
            int separator = retiredType.lastIndexOf('.');
            String packagePath = retiredType.substring(0, separator).replace('.', '/');
            String simpleName = retiredType.substring(separator + 1);
            Path sourcePackage = repoRoot.resolve("orion-core/src/main/java").resolve(packagePath);
            if (!Files.isDirectory(sourcePackage)) {
                continue;
            }
            try (var files = Files.list(sourcePackage)) {
                files.filter(path -> path.getFileName().toString().endsWith(".java"))
                        .forEach(path -> findSimpleNameEdges(repoRoot, path, simpleName, violations));
            }
        }

        assertThat(violations)
                .as("SR-3b same-package simple-name edges must be gone:%n%s",
                        violations.isEmpty() ? "(none)" : String.join(System.lineSeparator(), violations))
                .isEmpty();
    }

    @Test
    @DisplayName("runtime compatibility branches for PipelineBehavior and legacy Subscribe are absent")
    void runtimeCompatibilityBranchesAreGone() throws IOException {
        Path repoRoot = findRepoRoot();
        List<String> violations = new ArrayList<>();

        assertNoMatch(repoRoot,
                "orion-core/src/main/java/com/orion/core/application/mediator/impl/PipelineBehaviorRegistry.java",
                Pattern.compile("\\b(addBehavior|getBehaviors|PipelineBehavior)\\b"), violations);
        assertNoMatch(repoRoot,
                "orion-core/src/main/java/com/orion/core/event/integration/IntegrationEvent.java",
                Pattern.compile("core\\.application\\.annotation\\.Subscribe"), violations);
        assertNoMatch(repoRoot,
                "orion-spring/src/main/java/com/orion/spring/event/integration/TopicRegistry.java",
                Pattern.compile("core\\.application\\.annotation\\.Subscribe"), violations);

        assertThat(violations)
                .as("SR-3b compatibility branches must be absent:%n%s",
                        violations.isEmpty() ? "(none)" : String.join(System.lineSeparator(), violations))
                .isEmpty();
    }

    private static void findSimpleNameEdges(Path repoRoot, Path file, String simpleName, List<String> violations) {
        try {
            String code = stripComments(Files.readString(file));
            if (importsSimpleName(code, simpleName)) {
                return;
            }
            Pattern reference = Pattern.compile("(?s)(?:\\b(?:extends|implements)\\b[^\\{;]*?(?<![.$\\w])"
                    + Pattern.quote(simpleName) + "\\b)|(?:<[^>]*\\bextends\\s+(?<![.$\\w])"
                    + Pattern.quote(simpleName) + "\\b)");
            if (reference.matcher(code).find()) {
                String relativePath = repoRoot.relativize(file).toString().replace('\\', '/');
                violations.add(relativePath + " <- " + simpleName);
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot read " + file, exception);
        }
    }

    private static boolean importsSimpleName(String code, String simpleName) {
        return Pattern.compile("(?m)^\\s*import\\s+[\\w.]+\\." + Pattern.quote(simpleName) + "\\s*;")
                .matcher(code)
                .find();
    }

    private static void assertNoMatch(Path repoRoot, String relativePath, Pattern pattern, List<String> violations)
            throws IOException {
        Path file = repoRoot.resolve(relativePath);
        if (Files.exists(file) && pattern.matcher(stripComments(Files.readString(file))).find()) {
            violations.add(relativePath + " <- " + pattern);
        }
    }

    private static Pattern exactTypePattern(String type) {
        return Pattern.compile("(?<![\\w$])" + Pattern.quote(type) + "(?![\\w$])");
    }

    private static boolean isAuditedFile(String relativePath) {
        return isJavaSource(relativePath)
                || relativePath.contains("/src/main/resources/")
                || relativePath.contains("/src/test/resources/")
                || relativePath.equals("pom.xml")
                || relativePath.endsWith("/pom.xml");
    }

    private static boolean isJavaSource(String relativePath) {
        return relativePath.endsWith(".java")
                && (relativePath.contains("/src/main/java/") || relativePath.contains("/src/test/java/"));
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
