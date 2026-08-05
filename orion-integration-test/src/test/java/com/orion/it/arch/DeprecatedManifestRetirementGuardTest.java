package com.orion.it.arch;

import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.test.jpa.outbox.OutboxRowFixtures;
import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ModuleTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreePathScanner;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static java.util.stream.Collectors.joining;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * SR-4d 守卫：最终的废弃契约退役必须保持完整。
 */
@DisplayName("SR-4d guard: final deprecated contracts are retired")
class DeprecatedManifestRetirementGuardTest {

    private static final Comparator<DeprecatedDeclaration> DECLARATION_ORDER =
            Comparator.comparing(DeprecatedDeclaration::path)
                    .thenComparing(DeprecatedDeclaration::declaration);

    /**
     * U5/U6 兼容窗口只允许保留这些声明；窗口关闭时应将此清单恢复为空并删除对应 API。
     */
    private static final List<DeprecatedDeclaration> EXPECTED = List.of(
            new DeprecatedDeclaration(
                    "orion-event-core/src/main/java/com/orion/event/bus/EventBus.java",
                    "EventBus"),
            new DeprecatedDeclaration(
                    "orion-spring-boot-starter-core/src/main/java/com/orion/starter/autoconfigure/EventBusConfig.java",
                    "EventBusConfig#eventBus(ObjectProvider<DurableEventPublisher>)"),
            new DeprecatedDeclaration(
                    "orion-spring/src/main/java/com/orion/spring/event/EventPublisherListener.java",
                    "EventPublisherListener#<init>(EventBus,OutboxEventService,WorkerIdGenerator)"),
            new DeprecatedDeclaration(
                    "orion-spring/src/main/java/com/orion/spring/event/EventPublisherListener.java",
                    "EventPublisherListener#<init>(EventBus,OutboxEventService,WorkerIdGenerator,OutboxDeliveryReader,OutboxChannelPublisher)"));

    private static final List<String> RETIRED_SOURCE_FILES = List.of(
            "orion-core/src/main/java/com/orion/core/event/data/EventData.java",
            "orion-core/src/main/java/com/orion/core/event/data/DomainEventData.java",
            "orion-core/src/main/java/com/orion/core/event/data/IntegrationEventData.java",
            "orion-core/src/main/java/com/orion/core/event/integration/IntegrationEventConverter.java",
            "orion-core/src/main/java/com/orion/core/event/integration/IntegrationEventConversionManager.java");

    private static final List<String> RETIRED_TYPES = List.of(
            "com.orion.core.event.data.EventData",
            "com.orion.core.event.data.DomainEventData",
            "com.orion.core.event.data.IntegrationEventData",
            "com.orion.core.event.integration.IntegrationEventConverter",
            "com.orion.core.event.integration.IntegrationEventConversionManager");

    private static final Set<String> SKIP_DIRECTORIES = Set.of(
            "target", ".git", ".idea", "graphify-out", "node_modules");

    private static final String SELF =
            "orion-integration-test/src/test/java/com/orion/it/arch/DeprecatedManifestRetirementGuardTest.java";

    @Test
    @DisplayName("production source contains only the U5/U6 compatibility deprecations")
    void productionSourceContainsNoDeprecatedAnnotations() throws Exception {
        Path root = findRepoRoot();

        assertThat(scanJavaSources(root, productionJavaSources(root)))
                .containsExactlyElementsOf(EXPECTED);
    }

    @Test
    @DisplayName("retired source files are absent")
    void retiredSourceFilesAreAbsent() {
        Path root = findRepoRoot();
        List<String> remainingFiles = RETIRED_SOURCE_FILES.stream()
                .filter(path -> Files.exists(root.resolve(path)))
                .sorted()
                .toList();

        assertThat(remainingFiles)
                .as("SR-4d retired source files must be absent: %s", remainingFiles)
                .isEmpty();
    }

    @Test
    @DisplayName("retired classes are absent")
    void retiredClassesAreAbsent() {
        RETIRED_TYPES.forEach(type -> assertThatThrownBy(() -> Class.forName(type))
                .as("SR-4d retired class must be absent: %s", type)
                .isInstanceOf(ClassNotFoundException.class));
    }

    @Test
    @DisplayName("only consumer-aware received-event repository methods remain")
    void onlyConsumerAwareReceivedEventRepositoryMethodsRemain() throws Exception {
        assertThatThrownBy(() -> ReceivedEventRepository.class
                .getDeclaredMethod("save", DomainEventEnvelope.class))
                .isInstanceOf(NoSuchMethodException.class);
        assertThatThrownBy(() -> ReceivedEventRepository.class.getDeclaredMethod("exists", String.class))
                .isInstanceOf(NoSuchMethodException.class);

        assertThat(ReceivedEventRepository.class
                .getDeclaredMethod("save", DomainEventEnvelope.class, String.class))
                .isNotNull();
        assertThat(ReceivedEventRepository.class
                .getDeclaredMethod("exists", String.class, String.class))
                .isNotNull();
    }

    @Test
    @DisplayName("active Java resources and POMs contain no retired FQN")
    void activeJavaResourcesAndPomsContainNoRetiredFqn() throws IOException {
        List<String> violations = findRetiredFqnReferences(findRepoRoot());

        assertThat(violations)
                .as("SR-4d retired types must have no active FQN/reflection/configuration references:%n%s",
                        violations.isEmpty() ? "(none)" : String.join(System.lineSeparator(), violations))
                .isEmpty();
    }

    @Test
    @DisplayName("parser recognizes qualified, multiline, and same-line annotations")
    void parserRecognizesQualifiedMultilineAndSameLineAnnotations(@TempDir Path tempDir) throws Exception {
        Path packageDir = Files.createDirectories(tempDir.resolve("sample"));
        Path source = packageDir.resolve("Forms.java");
        Path packageInfo = packageDir.resolve("package-info.java");
        Path moduleInfo = tempDir.resolve("module-info.java");

        Files.writeString(source, """
                package sample;

                /* 注释中的 @Deprecated 不应计入 */
                @java.lang.Deprecated class Qualified {}
                @Deprecated(
                    forRemoval = true
                ) class Multiline {}
                @Deprecated @SuppressWarnings("unused") class SameLine {}
                class Forms {
                    @Deprecated int field;
                    @Deprecated Forms() {}
                    @Deprecated void method(@Deprecated String argument) {
                        @Deprecated String local = "@Deprecated";
                    }
                }
                class Literal { String text = "@Deprecated"; }
                """);
        Files.writeString(packageInfo, "@Deprecated package sample;");
        Files.writeString(moduleInfo, "@Deprecated module sample {}");

        List<DeprecatedDeclaration> actual = new ArrayList<>();
        actual.addAll(scanJavaSources(tempDir, List.of(source, packageInfo)));
        actual.addAll(scanJavaSources(tempDir, List.of(moduleInfo)));
        actual.sort(DECLARATION_ORDER);

        assertThat(actual).containsExactly(
                new DeprecatedDeclaration("module-info.java", "<module>"),
                new DeprecatedDeclaration("sample/Forms.java", "Forms#<init>()"),
                new DeprecatedDeclaration("sample/Forms.java", "Forms#field:field"),
                new DeprecatedDeclaration("sample/Forms.java", "Forms#method(String)"),
                new DeprecatedDeclaration("sample/Forms.java", "Forms#method(String)#field:argument"),
                new DeprecatedDeclaration("sample/Forms.java", "Forms#method(String)#field:local"),
                new DeprecatedDeclaration("sample/Forms.java", "Multiline"),
                new DeprecatedDeclaration("sample/Forms.java", "Qualified"),
                new DeprecatedDeclaration("sample/Forms.java", "SameLine"),
                new DeprecatedDeclaration("sample/package-info.java", "<package>"));
    }

    @Test
    @DisplayName("parser retains two nested methods with the same simple signature")
    void parserRetainsTwoNestedMethodsWithTheSameSimpleSignature(@TempDir Path tempDir) throws Exception {
        Path packageDir = Files.createDirectories(tempDir.resolve("sample"));
        Path source = packageDir.resolve("Collision.java");
        Files.writeString(source, """
                package sample;

                class Outer {
                    static class First {
                        @Deprecated void repeated() {}
                    }
                    static class Second {
                        @Deprecated void repeated() {}
                    }
                }
                """);

        assertThat(scanJavaSources(tempDir, List.of(source))).containsExactly(
                new DeprecatedDeclaration("sample/Collision.java", "Outer.First#repeated()"),
                new DeprecatedDeclaration("sample/Collision.java", "Outer.Second#repeated()"));
    }

    @Test
    @DisplayName("the preparedRow compatibility method is absent")
    void preparedRowCompatibilityMethodIsAbsent() {
        assertThatThrownBy(() -> OutboxRowFixtures.class.getDeclaredMethod("preparedRow", String.class))
                .isInstanceOf(NoSuchMethodException.class);
    }

    @Test
    @DisplayName("the CheckpointedProjectionStore source file is absent")
    void checkpointedProjectionStoreSourceFileIsAbsent() {
        assertThat(findRepoRoot().resolve(
                "orion-projection-core/src/main/java/com/orion/projection/CheckpointedProjectionStore.java"))
                .doesNotExist();
    }

    private static List<DeprecatedDeclaration> scanJavaSources(Path root, List<Path> sources) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler)
                .as("the JDK compiler is required to parse the deprecated manifest")
                .isNotNull();

        Path normalizedRoot = root.toAbsolutePath().normalize();
        List<Path> normalizedSources = sources.stream()
                .map(path -> path.toAbsolutePath().normalize())
                .sorted()
                .toList();
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        List<DeprecatedDeclaration> declarations = new ArrayList<>();

        try (StandardJavaFileManager fileManager = compiler.getStandardFileManager(
                diagnostics, null, StandardCharsets.UTF_8)) {
            Iterable<? extends JavaFileObject> sourceFiles = fileManager.getJavaFileObjectsFromPaths(normalizedSources);
            JavacTask task = (JavacTask) compiler.getTask(
                    null,
                    fileManager,
                    diagnostics,
                    List.of("--release", "21", "-proc:none"),
                    null,
                    sourceFiles);

            for (CompilationUnitTree unit : task.parse()) {
                Path source = Path.of(unit.getSourceFile().toUri()).toAbsolutePath().normalize();
                String relativePath = normalizedRoot.relativize(source).toString().replace('\\', '/');
                new DeprecatedAnnotationScanner(relativePath).scan(unit, declarations);
            }
        }

        List<Diagnostic<? extends JavaFileObject>> errors = diagnostics.getDiagnostics().stream()
                .filter(diagnostic -> diagnostic.getKind() == Diagnostic.Kind.ERROR)
                .toList();
        assertThat(errors)
                .as("the JDK parser must report no errors: %s", errors)
                .isEmpty();
        declarations.sort(DECLARATION_ORDER);
        return List.copyOf(declarations);
    }

    private static List<Path> productionJavaSources(Path root) throws IOException {
        try (var paths = Files.walk(root)) {
            return paths.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".java"))
                    .filter(path -> {
                        String relativePath = root.relativize(path).toString().replace('\\', '/');
                        return relativePath.startsWith("orion-")
                                && relativePath.contains("/src/main/java/");
                    })
                    .sorted()
                    .toList();
        }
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

    private static boolean isJavaLangDeprecated(AnnotationTree annotation) {
        String type = annotation.getAnnotationType().toString();
        return type.equals("Deprecated") || type.equals("java.lang.Deprecated");
    }

    private static String methodSignature(MethodTree method) {
        return method.getName() + "(" + method.getParameters().stream()
                .map(parameter -> parameter.getType().toString())
                .collect(joining(",")) + ")";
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

    private record DeprecatedDeclaration(String path, String declaration) {
    }

    private static final class DeprecatedAnnotationScanner
            extends TreePathScanner<Void, List<DeprecatedDeclaration>> {

        private final String sourcePath;
        private final Deque<String> classOwners = new ArrayDeque<>();
        private final Deque<String> executableOwners = new ArrayDeque<>();

        private DeprecatedAnnotationScanner(String sourcePath) {
            this.sourcePath = sourcePath;
        }

        @Override
        public Void visitClass(ClassTree node, List<DeprecatedDeclaration> declarations) {
            String simpleName = node.getSimpleName().toString();
            String owner = classOwner(simpleName);
            recordIfDeprecated(node.getModifiers().getAnnotations(), owner, declarations);
            classOwners.addLast(simpleName);
            try {
                return super.visitClass(node, declarations);
            } finally {
                classOwners.removeLast();
            }
        }

        @Override
        public Void visitMethod(MethodTree node, List<DeprecatedDeclaration> declarations) {
            String owner = currentClassOwner() + "#" + methodSignature(node);
            recordIfDeprecated(node.getModifiers().getAnnotations(), owner, declarations);
            executableOwners.addLast(owner);
            try {
                return super.visitMethod(node, declarations);
            } finally {
                executableOwners.removeLast();
            }
        }

        @Override
        public Void visitVariable(VariableTree node, List<DeprecatedDeclaration> declarations) {
            String owner = executableOwners.isEmpty()
                    ? currentClassOwner()
                    : executableOwners.getLast();
            recordIfDeprecated(node.getModifiers().getAnnotations(),
                    owner + "#field:" + node.getName(), declarations);
            return super.visitVariable(node, declarations);
        }

        @Override
        public Void visitCompilationUnit(CompilationUnitTree node, List<DeprecatedDeclaration> declarations) {
            recordIfDeprecated(node.getPackageAnnotations(), "<package>", declarations);
            return super.visitCompilationUnit(node, declarations);
        }

        @Override
        public Void visitModule(ModuleTree node, List<DeprecatedDeclaration> declarations) {
            recordIfDeprecated(node.getAnnotations(), "<module>", declarations);
            return super.visitModule(node, declarations);
        }

        private String classOwner(String simpleName) {
            return classOwners.isEmpty() ? simpleName : currentClassOwner() + "." + simpleName;
        }

        private String currentClassOwner() {
            return String.join(".", classOwners);
        }

        private void recordIfDeprecated(
                List<? extends AnnotationTree> annotations,
                String declaration,
                List<DeprecatedDeclaration> declarations) {
            if (annotations.stream().anyMatch(DeprecatedManifestRetirementGuardTest::isJavaLangDeprecated)) {
                declarations.add(new DeprecatedDeclaration(sourcePath, declaration));
            }
        }
    }
}
