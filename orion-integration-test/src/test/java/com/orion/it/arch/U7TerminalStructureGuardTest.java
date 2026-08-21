package com.orion.it.arch;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("U7 guard: terminal Gson codec structure")
class U7TerminalStructureGuardTest {

    private static final String REDIS_LEGACY_CODEC =
            "orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/codec/GsonEventJsonCodec.java";
    private static final String KAFKA_LEGACY_CODEC =
            "orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/codec/GsonEventJsonCodec.java";
    private static final String REDIS_LEGACY_FQN = "com.orion.eventbus.redis.codec.GsonEventJsonCodec";
    private static final String KAFKA_LEGACY_FQN = "com.orion.eventbus.kafka.codec.GsonEventJsonCodec";

    private final Path root = U7TerminalManifestSupport.findRepoRoot();

    @Test
    void sharedGsonCodecModuleExists() {
        assertThat(root.resolve("orion-event-codec-gson/pom.xml")).exists();
        assertThat(U7TerminalManifestSupport.read(root.resolve("pom.xml")))
                .contains("<module>orion-event-codec-gson</module>");
    }

    @Test
    void adapterSpecificGsonCodecsAreRetired() {
        assertThat(root.resolve(REDIS_LEGACY_CODEC)).doesNotExist();
        assertThat(root.resolve(KAFKA_LEGACY_CODEC)).doesNotExist();
        assertThat(U7TerminalManifestSupport.load(REDIS_LEGACY_FQN)).isNull();
        assertThat(U7TerminalManifestSupport.load(KAFKA_LEGACY_FQN)).isNull();
    }

    @Test
    void adaptersContainNoGsonOrCanonicalRootHelpers() throws IOException {
        assertThat(adapterPoms()).allSatisfy(pom ->
                assertThat(U7TerminalManifestSupport.read(pom))
                        .doesNotContain("<artifactId>gson</artifactId>"));
        assertThat(adapterJavaSources()).allSatisfy(source ->
                assertThat(U7TerminalManifestSupport.stripComments(U7TerminalManifestSupport.read(source)))
                        .doesNotContain("com.google.gson")
                        .doesNotContain("JsonParser.parseString")
                        .doesNotContain("requiredText(JsonObject")
                        .doesNotContain("optionalText(JsonObject"));
    }

    private List<Path> adapterPoms() {
        return List.of(
                root.resolve("orion-event-bus-redis/pom.xml"),
                root.resolve("orion-event-bus-kafka/pom.xml"));
    }

    private List<Path> adapterJavaSources() throws IOException {
        List<Path> sourceRoots = List.of(
                root.resolve("orion-event-bus-redis/src/main/java"),
                root.resolve("orion-event-bus-kafka/src/main/java"));
        List<Path> sources = new java.util.ArrayList<>();
        for (Path sourceRoot : sourceRoots) {
            try (var paths = Files.walk(sourceRoot)) {
                sources.addAll(paths.filter(Files::isRegularFile)
                        .filter(path -> path.getFileName().toString().endsWith(".java"))
                        .toList());
            }
        }
        return sources.stream().sorted().toList();
    }
}
