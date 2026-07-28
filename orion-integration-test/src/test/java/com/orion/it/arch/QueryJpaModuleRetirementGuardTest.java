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
 * SR-4c guard: the retired query-JPA artifact must not return through source or Maven edges.
 *
 * <p>The guard intentionally has no compile-time dependency on query-JPA. It verifies the
 * filesystem manifest, active Java/resource/POM FQN routes, Maven ownership, and the explicit
 * projection-JPA starter dependency. Historical retirement guards are excluded from the FQN
 * scan because their string constants deliberately document retired types.</p>
 */
@DisplayName("SR-4c guard: query-JPA module is retired")
class QueryJpaModuleRetirementGuardTest {

    private static final String SELF =
            "orion-integration-test/src/test/java/com/orion/it/arch/QueryJpaModuleRetirementGuardTest.java";
    private static final String SR4A_GUARD =
            "orion-integration-test/src/test/java/com/orion/it/arch/JpaShimAndContractRetirementGuardTest.java";

    private static final Pattern DIRECT_JPA_STARTER_DEPENDENCY = Pattern.compile(
            "(?s)<dependency>\\s*<groupId>org\\.springframework\\.boot</groupId>"
                    + "\\s*<artifactId>spring-boot-starter-data-jpa</artifactId>\\s*</dependency>"
    );

    private static final Pattern QUERY_JPA_FQN =
            Pattern.compile("(?<![\\w$])com\\.orion\\.query\\.jpa(?![\\w$])");

    private static final List<String> RETIRED_FILES = List.of(
            "orion-query-jpa/pom.xml",
            "orion-query-jpa/src/main/java/com/orion/query/jpa/QuerydslWrapper.java",
            "orion-query-jpa/src/test/java/com/orion/query/jpa/QuerydslWrapperTest.java"
    );

    private static final List<String> POMS = List.of(
            "pom.xml",
            "orion-bom/pom.xml",
            "orion-spring-boot-starter-jpa/pom.xml",
            "orion-projection-jpa/pom.xml",
            "orion-integration-test/pom.xml"
    );

    private static final Set<String> SKIP_DIRECTORIES = Set.of(
            "target", ".git", ".idea", "graphify-out", "node_modules", "docs", "document"
    );

    @Test
    @DisplayName("the query-JPA module directory and tracked files are absent")
    void moduleDirectoryAndTrackedFilesAreGone() {
        Path root = findRepoRoot();
        List<String> remaining = RETIRED_FILES.stream()
                .filter(path -> Files.exists(root.resolve(path)))
                .toList();

        assertThat(Files.exists(root.resolve("orion-query-jpa")))
                .as("the SR-4c query-JPA module directory must be absent")
                .isFalse();
        assertThat(remaining)
                .as("SR-4c retired files must be absent: %s", remaining)
                .isEmpty();
    }

    @Test
    @DisplayName("active Maven POMs contain neither query-JPA coordinates nor QueryDSL management")
    void activePomsContainNoQueryJpaArtifactOrQuerydslManagement() throws IOException {
        Path root = findRepoRoot();
        List<String> violations = new ArrayList<>();
        for (String pom : POMS) {
            String content = Files.readString(root.resolve(pom));
            if (content.contains("orion-query-jpa")
                    || content.contains("com.querydsl")
                    || content.contains("querydsl.version")) {
                violations.add(pom);
            }
        }

        assertThat(violations)
                .as("SR-4c Maven POMs must not retain query-JPA or QueryDSL ownership: %s", violations)
                .isEmpty();
    }

    @Test
    @DisplayName("active Java, resources, and POMs contain no query-JPA FQN")
    void activeSourcesResourcesAndPomsContainNoQueryJpaFqn() throws IOException {
        List<String> violations = findActiveFqnReferences(findRepoRoot());

        assertThat(violations)
                .as("SR-4c must leave no active com.orion.query.jpa routes:%n%s",
                        violations.isEmpty() ? "(none)" : String.join(System.lineSeparator(), violations))
                .isEmpty();
    }

    @Test
    @DisplayName("projection-JPA directly owns its Spring Boot JPA starter")
    void projectionJpaDirectlyOwnsItsJpaStarter() throws IOException {
        String pom = Files.readString(findRepoRoot().resolve("orion-projection-jpa/pom.xml"));

        assertThat(DIRECT_JPA_STARTER_DEPENDENCY.matcher(pom).find())
                .as("projection-JPA must directly declare spring-boot-starter-data-jpa")
                .isTrue();
        assertThat(pom)
                .contains("<include>org.springframework.boot:spring-boot-starter-data-jpa</include>");
    }

    private static List<String> findActiveFqnReferences(Path root) throws IOException {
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
                if (SELF.equals(relative) || SR4A_GUARD.equals(relative) || !isAuditedFile(relative)) {
                    return FileVisitResult.CONTINUE;
                }

                String raw = Files.readString(file);
                String scanned = isJavaSource(relative) ? stripComments(raw) : raw;
                if (QUERY_JPA_FQN.matcher(scanned).find()) {
                    violations.add(relative);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        violations.sort(String::compareTo);
        return violations;
    }

    private static boolean isAuditedFile(String relative) {
        return isJavaSource(relative)
                || isResource(relative)
                || relative.equals("pom.xml")
                || relative.endsWith("/pom.xml");
    }

    private static boolean isJavaSource(String relative) {
        return relative.endsWith(".java")
                && (relative.contains("/src/main/java/") || relative.contains("/src/test/java/"));
    }

    private static boolean isResource(String relative) {
        return relative.matches("(?:.+/)?src(?:/[^/]+)*/resources/.+");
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
