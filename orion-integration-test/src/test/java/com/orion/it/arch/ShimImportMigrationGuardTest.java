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
 * SR-1 守卫：仓内非载体源文件不得 import §0.2 旧别名（SR-1 迁移范围）。
 *
 * <p>裁决基线：[ADR-0007](../doc/project-refactor-plan/adr/0007-shim-retirement.md) +
 * [09-2.x §SR-1](../doc/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md)。
 * SR-1 把仓内对 §0.2 别名的<strong>非载体</strong> import 切到新包；兼容语义载体
 * （RedisEventBus / Fake*EventBus / SimpleEventBusManager / StarterAllAggregationShellIT /
 * ExternalApiIntegrationEventIT / RedisEventBusTopicResolver*IT / LegacyCoreSubscribeEvent）
 * 留 SR-2 / SR-3a / SR-3b 摘 implements / 删除，故白名单。
 *
 * <p><b>为何源码扫描而非 ArchUnit</b>：orion-integration-test 不依赖 orion-example，
 * ArchUnit（classpath）扫不到 {@code com.orion.example.*}；SR-1 范围恰含 orion-example 的
 * 11 处旧 import，故用源码扫描守卫覆盖全仓。
 *
 * <p><b>SR-1 范围旧别名</b> = {@code core.domain.EntityId} / {@code core.event.bus.*} /
 * {@code core.event.DomainEventHandler} / {@code core.application.{Command,Query,Request}} /
 * {@code core.application.annotation.{CommandHandler,QueryHandler,Subscribe}} /
 * 旧 {@code @Subscribe} FQN 注解。
 *
 * <p>本测试即 SR-1 的<strong>可复现 RED</strong>：迁移前 orion-example 11 处旧 import 命中（RED）；
 * 迁移后仅载体白名单剩余（GREEN）。
 */
@DisplayName("SR-1 守卫：非载体源文件不得 import §0.2 旧别名")
class ShimImportMigrationGuardTest {

    /** SR-1 范围旧别名 import / 注解模式。 */
    private static final List<Pattern> OLD_ALIAS_PATTERNS = List.of(
            Pattern.compile("import\\s+com\\.orion\\.core\\.domain\\.EntityId\\s*;"),
            Pattern.compile("import\\s+com\\.orion\\.core\\.event\\.bus\\.(EventBus|DomainEventBus|IntegrationEventBus)\\s*;"),
            Pattern.compile("import\\s+com\\.orion\\.core\\.event\\.DomainEventHandler\\s*;"),
            Pattern.compile("import\\s+com\\.orion\\.core\\.application\\.(Command|Query|Request)\\s*;"),
            Pattern.compile("import\\s+com\\.orion\\.core\\.application\\.annotation\\.(CommandHandler|QueryHandler|Subscribe)\\s*;"),
            Pattern.compile("@com\\.orion\\.core\\.application\\.annotation\\.Subscribe")
    );

    /** 兼容语义载体白名单（留 SR-2 / SR-3a / SR-3b，路径相对仓根，/ 分隔）。 */
    private static final Set<String> CARRIER_WHITELIST = Set.of(
            "orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/RedisEventBus.java",
            "orion-infrastructure/src/main/java/com/orion/infrastructure/event/bus/SimpleEventBusManager.java",
            "orion-integration-test/src/test/java/com/orion/it/starter/StarterAllAggregationShellIT.java",
            "orion-integration-test/src/test/java/com/orion/it/event/RedisEventBusTopicResolverStubIT.java",
            "orion-integration-test/src/test/java/com/orion/it/event/RedisEventBusTopicResolverStandaloneIT.java",
            "orion-integration-test/src/test/java/com/orion/it/event/RedisEventBusTopicResolverStarterCoreIT.java",
            "orion-integration-test/src/test/java/com/orion/it/event/ExternalApiIntegrationEventIT.java",
            "orion-test-support-core/src/main/java/com/orion/test/eventbus/FakeDomainEventBus.java",
            "orion-test-support-core/src/main/java/com/orion/test/eventbus/FakeIntegrationEventBus.java",
            "orion-integration-test/src/test/java/com/orion/it/event/LegacyCoreSubscribeEvent.java"
    );

    /** 跳过的目录名（不扫描）。 */
    private static final Set<String> SKIP_DIRS = Set.of("target", ".git", ".idea", "graphify-out", "node_modules");

    @Test
    @DisplayName("仓内非载体源文件零 SR-1 范围旧别名 import")
    void noNonCarrierOldAliasImports() throws IOException {
        Path repoRoot = findRepoRoot();
        List<String> violations = new ArrayList<>();
        Files.walkFileTree(repoRoot, Set.of(FileVisitOption.FOLLOW_LINKS), Integer.MAX_VALUE, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                if (SKIP_DIRS.contains(dir.getFileName().toString())) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (!file.getFileName().toString().endsWith(".java")) {
                    return FileVisitResult.CONTINUE;
                }
                String rel = repoRoot.relativize(file).toString().replace('\\', '/');
                if (CARRIER_WHITELIST.contains(rel)) {
                    return FileVisitResult.CONTINUE;
                }
                String content = Files.readString(file);
                for (Pattern p : OLD_ALIAS_PATTERNS) {
                    if (p.matcher(content).find()) {
                        violations.add(rel + "  <-  " + p);
                        break;
                    }
                }
                return FileVisitResult.CONTINUE;
            }
        });
        assertThat(violations)
                .as("SR-1 守卫：非载体源文件不得 import §0.2 旧别名（载体白名单除外）。违例文件：\n"
                        + (violations.isEmpty() ? "(none)" : String.join("\n", violations)))
                .isEmpty();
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
        throw new IllegalStateException("repo root not found from user.dir=" + System.getProperty("user.dir"));
    }
}
