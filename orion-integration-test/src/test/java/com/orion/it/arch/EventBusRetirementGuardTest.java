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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * U6-S4b 终态守卫：生产发布只保留 DurableEventPublisher，EventBus 兼容面全部退役。
 */
@DisplayName("U6-S4b 守卫：EventBus 兼容窗口已关闭")
class EventBusRetirementGuardTest {

    private static final String EVENT_BUS_FQN = "com.orion.event.bus.EventBus";
    private static final String OLD_TRANSPORT_FQN = "com.orion.event.bus.EventBusImplementation";
    private static final String OLD_MISMATCH_FQN = "com.orion.event.bus.TransportTargetMismatchException";

    private static final String EVENT_BUS_SOURCE =
            "orion-event-core/src/main/java/com/orion/event/bus/EventBus.java";
    private static final String EVENT_BUS_CONFIG_SOURCE =
            "orion-spring-boot-starter-core/src/main/java/com/orion/starter/autoconfigure/EventBusConfig.java";
    private static final String LISTENER_SOURCE =
            "orion-spring/src/main/java/com/orion/spring/event/EventPublisherListener.java";
    private static final String GUARD_SOURCE =
            "orion-integration-test/src/test/java/com/orion/it/arch/EventBusRetirementGuardTest.java";
    private static final String U7_MANIFEST_SUPPORT_SOURCE =
            "orion-integration-test/src/test/java/com/orion/it/arch/U7TerminalManifestSupport.java";

    private static final Set<String> SKIP_DIRECTORIES = Set.of(
            "target", ".git", ".idea", "graphify-out", "node_modules"
    );

    @Test
    @DisplayName("旧中性传输类型已移除，新 EventTransport 已落位")
    void transportTypesAreMigrated() {
        Path repoRoot = findRepoRoot();

        assertThat(Files.exists(repoRoot.resolve(
                "orion-event-core/src/main/java/com/orion/event/transport/EventTransport.java")))
                .as("新 EventTransport 源文件必须存在")
                .isTrue();
        assertThat(Files.exists(repoRoot.resolve(
                "orion-event-core/src/main/java/com/orion/event/transport/TransportTargetMismatchException.java")))
                .as("新 TransportTargetMismatchException 源文件必须存在")
                .isTrue();
        assertThat(Files.exists(repoRoot.resolve(
                "orion-event-core/src/main/java/com/orion/event/bus/EventBusImplementation.java")))
                .as("旧 EventBusImplementation 源文件必须删除")
                .isFalse();
        assertThat(Files.exists(repoRoot.resolve(
                "orion-event-core/src/main/java/com/orion/event/bus/TransportTargetMismatchException.java")))
                .as("旧 TransportTargetMismatchException 源文件必须删除")
                .isFalse();
    }

    @Test
    @DisplayName("EventTransport 只暴露目标名与快照发送操作")
    void eventTransportHasTheNarrowContract() throws IOException {
        Path repoRoot = findRepoRoot();
        String source = stripComments(Files.readString(repoRoot.resolve(
                "orion-event-core/src/main/java/com/orion/event/transport/EventTransport.java")));

        assertThat(source).contains("package com.orion.event.transport;");
        assertThat(source).contains("public interface EventTransport");
        assertThat(source).contains("String transportTarget()");
        assertThat(source).contains("void send(OutboxDelivery delivery)");
        assertThat(source).doesNotContain("String type()");
        assertThat(source).doesNotContain("void publish(OutboxDelivery delivery)");
    }

    @Test
    @DisplayName("活跃 Java 源码不再引用旧传输类型")
    void noRetiredTransportReferencesRemain() throws IOException {
        Path repoRoot = findRepoRoot();
        List<String> violations = findJavaViolations(repoRoot, source ->
                source.content().contains(OLD_TRANSPORT_FQN)
                        || source.content().contains(OLD_MISMATCH_FQN)
                        || Pattern.compile("\\bEventBusImplementation\\b").matcher(source.content()).find());

        assertThat(violations)
                .as("旧 EventBusImplementation/TransportTargetMismatchException 不得仍被 Java 源码引用：\n%s",
                        violations.isEmpty() ? "(none)" : String.join("\n", violations))
                .isEmpty();
    }

    @Test
    @DisplayName("全部 Java 源码不再使用 EventBus 发布端口")
    void noActiveEventBusReferencesRemain() throws IOException {
        Path repoRoot = findRepoRoot();
        List<String> violations = findJavaViolations(repoRoot, source ->
                source.content().contains(EVENT_BUS_FQN)
                        || Pattern.compile("import\\s+com\\.orion\\.event\\.bus\\.EventBus\\s*;")
                        .matcher(source.content()).find());

        assertThat(violations)
                .as("EventBus FQN/import 必须从全部 Java 源码移除：\n%s",
                        violations.isEmpty() ? "(none)" : String.join("\n", violations))
                .isEmpty();
    }

    @Test
    @DisplayName("旧 EventBus fake 已替换为 DurableEventPublisher fake")
    void durablePublisherFakeIsTheOnlyTestFake() {
        Path repoRoot = findRepoRoot();

        assertThat(Files.exists(repoRoot.resolve(
                "orion-test-support-core/src/main/java/com/orion/test/eventbus/FakeDurableEventPublisher.java")))
                .as("FakeDurableEventPublisher 源文件必须存在")
                .isTrue();
        assertThat(Files.exists(repoRoot.resolve(
                "orion-test-support-core/src/main/java/com/orion/test/eventbus/FakeEventBus.java")))
                .as("FakeEventBus 源文件必须删除")
                .isFalse();
    }

    @Test
    @DisplayName("EventBus 源文件、运行时 FQN、starter bean 与兼容构造器全部不存在")
    void eventBusCompatibilitySurfaceIsAbsent() throws IOException {
        Path repoRoot = findRepoRoot();
        String config = stripComments(Files.readString(repoRoot.resolve(EVENT_BUS_CONFIG_SOURCE)));
        String listener = stripComments(Files.readString(repoRoot.resolve(LISTENER_SOURCE)));

        assertThat(repoRoot.resolve(EVENT_BUS_SOURCE)).doesNotExist();
        assertThatThrownBy(() -> Class.forName(EVENT_BUS_FQN))
                .isInstanceOf(ClassNotFoundException.class);
        assertThat(config)
                .doesNotContain("import com.orion.event.bus.EventBus;")
                .doesNotContain("public EventBus eventBus(")
                .doesNotContain("com.orion.event.bus.EventBus.class");
        assertThat(listener)
                .doesNotContain("import com.orion.event.bus.EventBus;")
                .doesNotContainPattern(
                        "public EventPublisherListener\\s*\\(\\s*EventBus\\s+eventBus");
    }

    private static List<String> findJavaViolations(Path repoRoot, java.util.function.Predicate<SourceFile> predicate)
            throws IOException {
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
                        if (!relativePath.endsWith(".java")
                                || GUARD_SOURCE.equals(relativePath)
                                || U7_MANIFEST_SUPPORT_SOURCE.equals(relativePath)) {
                            return FileVisitResult.CONTINUE;
                        }
                        String content = stripComments(Files.readString(file));
                        SourceFile source = new SourceFile(relativePath, content);
                        if (predicate.test(source)) {
                            violations.add(relativePath);
                        }
                        return FileVisitResult.CONTINUE;
                    }
                });
        return violations.stream().sorted().toList();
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

    private record SourceFile(String relativePath, String content) {
    }
}
