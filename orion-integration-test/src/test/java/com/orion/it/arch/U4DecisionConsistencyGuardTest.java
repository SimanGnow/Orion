package com.orion.it.arch;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * U4 guard: owner decisions for neutral receipts and LOCAL_FIRST projection safety stay aligned.
 */
@DisplayName("U4 guard: neutral receipt and projection decisions are consistent")
class U4DecisionConsistencyGuardTest {

    private static final String REPOSITORY_FQN =
            "com.orion.event.core.receive.ReceivedEventRepository";
    private static final String SAVE_SIGNATURE =
            "save(EventData<? extends DomainEvent>, String consumerId)";
    private static final String BROKER_ONLY_RULE =
            "LOCAL_FIRST + broker-only ReceivedEventHandler => U6 startup fail-fast";

    private static final List<String> AUTHORITATIVE_DOCUMENTS = List.of(
            "document/project-refactor-plan/adr/0008-unified-event-model-and-bus.md",
            "document/project-refactor-plan/migration/2.3-unified-event-bus-upgrade.md",
            "docs/superpowers/specs/2026-07-30-unified-event-bus-merge-kickoff-design.md",
            "document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md");

    @Test
    @DisplayName("ADR-0006 explicitly supersedes its old LOCAL_FIRST asynchronous-projection rule")
    void adr0006SupersedesOldLocalFirstProjectionRule() throws IOException {
        String adr = read("document/project-refactor-plan/adr/0006-cqrs-projection-abstraction.md");

        assertThat(adr)
                .contains("ADR-0008/U4 supersedes §2.6")
                .contains(BROKER_ONLY_RULE);
    }

    @Test
    @DisplayName("authoritative documents agree on repository FQN, signature, phase boundary, and U6 restriction")
    void authoritativeDocumentsAgreeOnU4Boundary() throws IOException {
        for (String path : AUTHORITATIVE_DOCUMENTS) {
            String document = read(path);
            assertThat(document)
                    .as(path)
                    .contains(REPOSITORY_FQN)
                    .contains(SAVE_SIGNATURE)
                    .contains("U4")
                    .contains("U5")
                    .contains(BROKER_ONLY_RULE);
        }
    }

    @Test
    @DisplayName("U4 is recorded as capability delivery and never as U2/V062 activation")
    void u4DoesNotClaimRoutingOrContractMigrationActivation() throws IOException {
        Pattern falseActivation = Pattern.compile(
                "(?is)U4.{0,120}(V2_0_0_062|V062|DISTRIBUTED 路由).{0,80}(已执行|已激活|开闸)");
        Map<String, String> documents = Map.of(
                "migration", read("document/project-refactor-plan/migration/2.3-unified-event-bus-upgrade.md"),
                "adr", read("document/project-refactor-plan/adr/0008-unified-event-model-and-bus.md"),
                "umbrella", read("docs/superpowers/specs/2026-07-30-unified-event-bus-merge-kickoff-design.md"));

        documents.forEach((name, document) -> assertThat(falseActivation.matcher(document).find())
                .as("%s must not claim U2/V062 activation in U4", name)
                .isFalse());
        assertThat(documents.get("migration"))
                .contains("U4 中性消费能力已交付")
                .contains("U2/V2_0_0_062 尚未执行");
    }

    private static String read(String relativePath) throws IOException {
        return Files.readString(findRepoRoot().resolve(relativePath));
    }

    private static Path findRepoRoot() {
        Path current = Paths.get("").toAbsolutePath().normalize();
        while (current != null) {
            if (Files.exists(current.resolve("pom.xml"))
                    && Files.isDirectory(current.resolve("orion-integration-test"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("repository root not found");
    }
}
