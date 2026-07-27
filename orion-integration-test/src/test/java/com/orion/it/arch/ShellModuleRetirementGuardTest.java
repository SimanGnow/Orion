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
 * SR-2 守卫：{@code orion-redis} / {@code orion-infrastructure} 两个 P1 兼容壳模块已整模块退役。
 *
 * <p>裁决基线：[ADR-0007](../doc/project-refactor-plan/adr/0007-shim-retirement.md) +
 * [09-2.x §SR-2](../doc/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md)。
 * 能力已分别由 {@code orion-lock-redis} / {@code orion-event-bus-redis}（P1-6 拆出）与
 * {@code orion-event-bus-inmemory} / {@code orion-query-mongo}（P1-4 拆出）承担。</p>
 *
 * <p><b>扫描范围</b>（对齐 09-2.x §SR-2 验收标准①）：全仓 {@code pom.xml} +
 * 各模块 {@code src/main}（含 {@code src/main/resources} 的
 * {@code AutoConfiguration.imports}）。doc / acceptance / migration 的历史记述不在范围——
 * 它们记录的是「曾经存在过」的事实，不是活引用。</p>
 *
 * <p><b>为何源码扫描而非 ArchUnit</b>：退役后两模块的 class 不再进 classpath，ArchUnit 只会
 * 扫到空集而恒绿，无法区分「已退役」与「扫错了包」；构建接线（pom / imports 资源）本就在
 * classpath 之外。</p>
 */
@DisplayName("SR-2 守卫：orion-redis / orion-infrastructure 壳模块已退役")
class ShellModuleRetirementGuardTest {

    /**
     * 退役对象：旧包名与旧 artifactId。
     *
     * <p>artifactId 用<b>明文</b>词边界匹配而非 {@code <artifactId>} 标签形式（followup #1）：
     * 验收标准①的字面口径是「两 artifactId 零命中」，标签形式只抓构建接线，抓不到 javadoc /
     * pom {@code <description>} 里指向已退役模块的悬空提及——那类文本会成为后续 SR-3a
     * 判断「谁还在用旧构造器」的错误输入。词边界排除 {@code orion-lock-redis} /
     * {@code orion-event-bus-redis} 等承载模块（它们不含 {@code orion-redis} 子串）。</p>
     */
    private static final List<Pattern> RETIRED_PATTERNS = List.of(
            Pattern.compile("com\\.orion\\.redis\\b"),
            Pattern.compile("com\\.orion\\.infrastructure\\b"),
            Pattern.compile("(?<![\\w-])orion-redis(?![\\w-])"),
            Pattern.compile("(?<![\\w-])orion-infrastructure(?![\\w-])")
    );

    private static final Set<String> SKIP_DIRS = Set.of("target", ".git", ".idea", "graphify-out", "node_modules");

    @Test
    @DisplayName("两壳模块目录不存在")
    void shellModuleDirectoriesAreGone() {
        Path repoRoot = findRepoRoot();
        assertThat(Files.exists(repoRoot.resolve("orion-redis")))
                .as("orion-redis 壳模块目录应已删除")
                .isFalse();
        assertThat(Files.exists(repoRoot.resolve("orion-infrastructure")))
                .as("orion-infrastructure 壳模块目录应已删除")
                .isFalse();
    }

    @Test
    @DisplayName("pom.xml 与 src/main 零旧包名/旧坐标引用")
    void noRetiredShellReferencesInCodeAndBuild() throws IOException {
        Path repoRoot = findRepoRoot();
        List<String> violations = new ArrayList<>();
        Files.walkFileTree(repoRoot, Set.of(FileVisitOption.FOLLOW_LINKS), Integer.MAX_VALUE, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                return SKIP_DIRS.contains(dir.getFileName().toString())
                        ? FileVisitResult.SKIP_SUBTREE
                        : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                String rel = repoRoot.relativize(file).toString().replace('\\', '/');
                if (!inScanScope(rel)) {
                    return FileVisitResult.CONTINUE;
                }
                String content = Files.readString(file);
                for (Pattern p : RETIRED_PATTERNS) {
                    if (p.matcher(content).find()) {
                        violations.add(rel + "  <-  " + p);
                        break;
                    }
                }
                return FileVisitResult.CONTINUE;
            }
        });
        assertThat(violations)
                .as("SR-2 守卫：pom.xml 与 src/main 不得残留 orion-redis / orion-infrastructure 引用。违例：\n"
                        + (violations.isEmpty() ? "(none)" : String.join("\n", violations)))
                .isEmpty();
    }

    private static boolean inScanScope(String relPath) {
        return relPath.equals("pom.xml")
                || relPath.endsWith("/pom.xml")
                || relPath.contains("/src/main/");
    }

    /** 从 user.dir 向上找仓根（含 orion-core + orion-api 子目录）。 */
    private static Path findRepoRoot() {
        Path dir = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        while (dir != null && Files.isDirectory(dir)) {
            if (Files.isDirectory(dir.resolve("orion-core")) && Files.isDirectory(dir.resolve("orion-api"))) {
                return dir;
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("未找到仓根（期望含 orion-core 与 orion-api 的目录）");
    }
}
