package com.orion.it.arch;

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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;

import static java.util.stream.Collectors.joining;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * SR-4b-a guard: the terminal production-source {@code @Deprecated} manifest is exact.
 */
@DisplayName("SR-4b-a guard: terminal deprecated manifest is exact")
class DeprecatedManifestRetirementGuardTest {

    private static final Comparator<DeprecatedDeclaration> DECLARATION_ORDER =
            Comparator.comparing(DeprecatedDeclaration::path)
                    .thenComparing(DeprecatedDeclaration::declaration);

    private static final List<DeprecatedDeclaration> EXPECTED = List.of(
            new DeprecatedDeclaration(
                    "orion-core/src/main/java/com/orion/core/event/data/DomainEventData.java", "DomainEventData"),
            new DeprecatedDeclaration(
                    "orion-core/src/main/java/com/orion/core/event/data/EventData.java", "EventData"),
            new DeprecatedDeclaration(
                    "orion-core/src/main/java/com/orion/core/event/data/IntegrationEventData.java",
                    "IntegrationEventData"),
            new DeprecatedDeclaration(
                    "orion-core/src/main/java/com/orion/core/event/integration/IntegrationEventConversionManager.java",
                    "IntegrationEventConversionManager"),
            new DeprecatedDeclaration(
                    "orion-core/src/main/java/com/orion/core/event/integration/IntegrationEventConverter.java",
                    "IntegrationEventConverter"),
            new DeprecatedDeclaration(
                    "orion-core/src/main/java/com/orion/core/event/integration/ReceivedEventRepository.java",
                    "ReceivedEventRepository#exists(String)"),
            new DeprecatedDeclaration(
                    "orion-core/src/main/java/com/orion/core/event/integration/ReceivedEventRepository.java",
                    "ReceivedEventRepository#save(IntegrationEventData<?>)"));

    @Test
    @DisplayName("production deprecated annotations exactly match the seven-entry manifest")
    void productionDeprecatedAnnotationsExactlyMatchTheSevenEntryManifest() throws Exception {
        Path root = findRepoRoot();
        assertExpectedManifestSourcesExist(root);

        assertThat(scanJavaSources(root, productionJavaSources(root)))
                .containsExactlyElementsOf(EXPECTED);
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

                /* @Deprecated in a comment must not count */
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

    private static void assertExpectedManifestSourcesExist(Path root) {
        List<String> missing = EXPECTED.stream()
                .map(DeprecatedDeclaration::path)
                .filter(path -> !Files.isRegularFile(root.resolve(path)))
                .sorted()
                .toList();

        assertThat(missing)
                .as("all terminal deprecated-manifest source files must exist: %s", missing)
                .isEmpty();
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
