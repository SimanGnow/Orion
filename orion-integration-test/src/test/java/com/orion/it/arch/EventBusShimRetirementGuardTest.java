package com.orion.it.arch;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.FileVisitOption;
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
 * SR-3a 守卫：ADR-0007 与 09-2.x §SR-3a 中冻结的 core event/bus shim 必须彻底退役。
 *
 * <p>此守卫覆盖 manifest 文件、精确 FQN 编译/字符串引用以及 §0.5(a3) 同包简单名边；
 * 注释和文档不作为零命中门禁，验收时另行记录。</p>
 */
@DisplayName("SR-3a 守卫：core event/bus shim 已退役")
class EventBusShimRetirementGuardTest {

    private static final Set<String> RETIRED_TYPES = Set.of(
            "com.orion.core.event.Event",
            "com.orion.core.event.EventProcessingStrategy",
            "com.orion.core.event.EventProcessingMode",
            "com.orion.core.event.DomainEventHandler",
            "com.orion.core.event.bus.EventBus",
            "com.orion.core.event.bus.DomainEventBus",
            "com.orion.core.event.bus.IntegrationEventBus",
            "com.orion.core.event.integration.IntegrationEventConsumer",
            "com.orion.core.event.integration.IntegrationEventTopicProvider",
            "com.orion.core.event.integration.IntegrationEventTypeResolver",
            "com.orion.core.event.domain.EventHandlerInvoker"
    );

    private static final Set<String> RETIRED_SOURCE_FILES = Set.of(
            "orion-core/src/main/java/com/orion/core/event/Event.java",
            "orion-core/src/main/java/com/orion/core/event/EventProcessingStrategy.java",
            "orion-core/src/main/java/com/orion/core/event/EventProcessingMode.java",
            "orion-core/src/main/java/com/orion/core/event/DomainEventHandler.java",
            "orion-core/src/main/java/com/orion/core/event/bus/EventBus.java",
            "orion-core/src/main/java/com/orion/core/event/bus/DomainEventBus.java",
            "orion-core/src/main/java/com/orion/core/event/bus/IntegrationEventBus.java",
            "orion-core/src/main/java/com/orion/core/event/integration/IntegrationEventConsumer.java",
            "orion-core/src/main/java/com/orion/core/event/integration/IntegrationEventTopicProvider.java",
            "orion-core/src/main/java/com/orion/core/event/integration/IntegrationEventTypeResolver.java",
            "orion-core/src/main/java/com/orion/core/event/domain/EventHandlerInvoker.java"
    );

    private static final Set<String> SKIP_DIRECTORIES = Set.of(
            "target", ".git", ".idea", "graphify-out", "node_modules"
    );

    private static final String SELF =
            "orion-integration-test/src/test/java/com/orion/it/arch/EventBusShimRetirementGuardTest.java";

    @Test
    @DisplayName("manifest 中的十一份 shim 源文件均不存在")
    void manifestSourceFilesAreGone() {
        Path repoRoot = findRepoRoot();
        List<String> remaining = RETIRED_SOURCE_FILES.stream()
                .filter(relativePath -> Files.exists(repoRoot.resolve(relativePath)))
                .sorted()
                .toList();

        assertThat(remaining)
                .as("SR-3a 删除集不应保留源文件：%s", remaining)
                .isEmpty();
    }

    @Test
    @DisplayName("生产与测试源码不再有精确删除集 FQN 编译或字符串引用")
    void noRetiredTypeReferencesInJavaSources() throws IOException {
        Path repoRoot = findRepoRoot();
        List<String> violations = new ArrayList<>();

        Files.walkFileTree(repoRoot, Set.of(FileVisitOption.FOLLOW_LINKS), Integer.MAX_VALUE,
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
                        if (!isJavaSource(relativePath) || SELF.equals(relativePath)) {
                            return FileVisitResult.CONTINUE;
                        }
                        String code = stripComments(Files.readString(file));
                        RETIRED_TYPES.stream()
                                .filter(type -> exactTypePattern(type).matcher(code).find())
                                .forEach(type -> violations.add(relativePath + "  <-  " + type));
                        return FileVisitResult.CONTINUE;
                    }
                });

        assertThat(violations)
                .as("SR-3a 删除集类型不得仍被 Java 源码引用（注释已剥离）：\n%s",
                        violations.isEmpty() ? "(none)" : String.join("\n", violations))
                .isEmpty();
    }

    @Test
    @DisplayName("同包简单名 extends、implements 与泛型边界不再指向删除集")
    void noRetiredSimpleNameEdgesInManifestPackages() throws IOException {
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
                .as("SR-3a §0.5(a3) 同包简单名边不得指向删除集：\n%s",
                        violations.isEmpty() ? "(none)" : String.join("\n", violations))
                .isEmpty();
    }

    @Test
    @DisplayName("保留类型已摘除 core.event.Event 的三条依赖边")
    void retainedEventTypesNoLongerDependOnRetiredEvent() throws IOException {
        Path repoRoot = findRepoRoot();
        List<String> violations = new ArrayList<>();

        assertNoMatch(repoRoot, "orion-core/src/main/java/com/orion/core/event/DomainEvent.java",
                Pattern.compile("\\bimplements\\b[^\\{;]*\\bEvent\\b"), violations);
        assertNoMatch(repoRoot, "orion-core/src/main/java/com/orion/core/event/integration/IntegrationEvent.java",
                Pattern.compile("import\\s+com\\.orion\\.core\\.event\\.Event\\s*;"), violations);
        assertNoMatch(repoRoot, "orion-core/src/main/java/com/orion/core/event/integration/IntegrationEvent.java",
                Pattern.compile("\\bimplements\\b[^\\{;]*\\bEvent\\b"), violations);
        assertNoMatch(repoRoot, "orion-core/src/main/java/com/orion/core/event/data/EventData.java",
                Pattern.compile("import\\s+com\\.orion\\.core\\.event\\.Event\\s*;"), violations);
        String eventData = stripComments(Files.readString(repoRoot.resolve(
                "orion-core/src/main/java/com/orion/core/event/data/EventData.java")));
        if (!eventData.contains("import com.orion.api.event.Event;")
                || !eventData.contains("EventData<T extends Event>")) {
            violations.add("orion-core/src/main/java/com/orion/core/event/data/EventData.java"
                    + "  <-  应以 api.event.Event 作为泛型边界");
        }

        assertThat(violations)
                .as("DomainEvent、IntegrationEvent、EventData 必须全部摘除旧 Event 边：\n%s",
                        violations.isEmpty() ? "(none)" : String.join("\n", violations))
                .isEmpty();
    }

    private static void findSimpleNameEdges(Path repoRoot, Path file, String simpleName, List<String> violations) {
        try {
            String code = stripComments(Files.readString(file));
            Pattern reference = Pattern.compile("(?s)(?:\\b(?:extends|implements)\\b[^\\{;]*?\\b"
                    + Pattern.quote(simpleName) + "\\b)|(?:<[^>]*\\bextends\\s+"
                    + Pattern.quote(simpleName) + "\\b)");
            if (reference.matcher(code).find()) {
                String relativePath = repoRoot.relativize(file).toString().replace('\\', '/');
                violations.add(relativePath + "  <-  " + simpleName);
            }
        } catch (IOException exception) {
            throw new IllegalStateException("无法读取 " + file, exception);
        }
    }

    private static void assertNoMatch(Path repoRoot, String relativePath, Pattern pattern, List<String> violations)
            throws IOException {
        Path file = repoRoot.resolve(relativePath);
        if (Files.exists(file) && pattern.matcher(stripComments(Files.readString(file))).find()) {
            violations.add(relativePath + "  <-  " + pattern);
        }
    }

    private static Pattern exactTypePattern(String type) {
        return Pattern.compile("(?<![\\w$])" + Pattern.quote(type) + "(?![\\w$])");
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
        throw new IllegalStateException("未找到仓根（期望含 orion-core 与 orion-api 的目录）");
    }
}
