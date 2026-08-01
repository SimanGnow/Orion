package com.orion.it.arch;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class NeutralReceiveBoundaryGuardTest {

    private static final List<String> ADAPTERS = List.of(
            "orion-event-bus-redis",
            "orion-event-bus-kafka");

    @Test
    void adapterPomsAndProductionSourcesDoNotReferenceOrionCore() throws IOException {
        Path root = findRepoRoot();
        List<String> violations = new ArrayList<>();

        for (String adapter : ADAPTERS) {
            String pom = Files.readString(root.resolve(adapter).resolve("pom.xml"));
            if (pom.contains("<artifactId>orion-core</artifactId>")) {
                violations.add(adapter + "/pom.xml <- com.orion:orion-core");
            }
            try (var sources = Files.walk(root.resolve(adapter).resolve("src/main"))) {
                sources.filter(Files::isRegularFile)
                        .filter(path -> path.toString().endsWith(".java"))
                        .forEach(path -> {
                            findText(root, path, "com.orion.core", violations);
                            findText(root, path, "orion-core", violations);
                        });
            }
        }

        assertThat(violations)
                .as("U4 adapters must not depend on or mention orion-core, including legacy Javadocs:%n%s",
                        String.join(System.lineSeparator(), violations))
                .isEmpty();
    }

    @Test
    void adapterAllowListsDoNotPermitOrionCore() {
        assertThat(ArchitectureRules.EVENT_BUS_REDIS_ALLOWED_PACKAGES)
                .noneMatch(value -> value.startsWith("com.orion.core"));
        assertThat(ArchitectureRules.EVENT_BUS_KAFKA_ALLOWED_PACKAGES)
                .noneMatch(value -> value.startsWith("com.orion.core"));
    }

    @Test
    void neutralReceiveContractsDoNotImportIntegrationContracts() throws IOException {
        Path root = findRepoRoot();
        Path receivePackage = root.resolve(
                "orion-event-core/src/main/java/com/orion/event/core/receive");
        List<String> violations = new ArrayList<>();

        try (var sources = Files.walk(receivePackage)) {
            sources.filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".java"))
                    .forEach(path -> findText(root, path, "com.orion.event.core.integration", violations));
        }

        assertThat(violations)
                .as("neutral receive contracts must not import Integration contracts: %s", violations)
                .isEmpty();
    }

    private static void findText(Path root, Path file, String needle, List<String> violations) {
        try {
            if (Files.readString(file).contains(needle)) {
                violations.add(root.relativize(file).toString().replace('\\', '/') + " <- " + needle);
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot read " + file, exception);
        }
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
