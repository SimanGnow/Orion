package com.orion.it.arch;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("U7 guard: terminal API and retirement manifests")
class U7TerminalApiManifestGuardTest {

    private final Path root = U7TerminalManifestSupport.findRepoRoot();

    @Test
    void supportedPublicApiMatchesFrozenManifest() throws Exception {
        assertThat(U7TerminalManifestSupport.readManifestHeader(
                U7TerminalManifestSupport.PUBLIC_API_MANIFEST))
                .isEqualTo(U7TerminalManifestSupport.PUBLIC_API_HEADER);
        assertThat(U7TerminalManifestSupport.supportedPublicApi(root))
                .containsExactlyElementsOf(U7TerminalManifestSupport.readManifest(
                        U7TerminalManifestSupport.PUBLIC_API_MANIFEST));
    }

    @Test
    void retiredManifestContainsEveryExistingGuardEntry() {
        List<String> records = U7TerminalManifestSupport.readManifest(
                U7TerminalManifestSupport.RETIRED_TYPES_MANIFEST);
        U7TerminalManifestSupport.RetiredManifest actual = U7TerminalManifestSupport.readRetiredManifest();
        U7TerminalManifestSupport.RetiredManifest expected =
                U7TerminalManifestSupport.expectedRetiredManifest();

        assertThat(records).isSorted().doesNotHaveDuplicates();
        assertThat(actual.types()).containsExactlyInAnyOrderElementsOf(expected.types());
        assertThat(actual.sources()).containsExactlyInAnyOrderElementsOf(expected.sources());
    }

    @Test
    void retiredSourcesAndTypesAreAbsent() {
        U7TerminalManifestSupport.RetiredManifest retired =
                U7TerminalManifestSupport.readRetiredManifest();
        List<String> remainingSources = retired.sources().stream()
                .filter(source -> Files.exists(root.resolve(source)))
                .sorted()
                .toList();
        List<String> loadableTypes = retired.types().stream()
                .filter(type -> U7TerminalManifestSupport.load(type) != null)
                .sorted()
                .toList();

        assertThat(remainingSources)
                .as("retired source paths must be absent: %s", remainingSources)
                .isEmpty();
        assertThat(loadableTypes)
                .as("retired types must not be loadable: %s", loadableTypes)
                .isEmpty();
    }

    @Test
    void activeProductionFilesContainNoRetiredFqn() throws Exception {
        U7TerminalManifestSupport.RetiredManifest retired =
                U7TerminalManifestSupport.readRetiredManifest();

        assertThat(U7TerminalManifestSupport.findActiveProductionReferences(root, retired.types()))
                .as("retired FQNs must not remain in production Java, resources, or POM files")
                .isEmpty();
    }

    @Test
    void productionSourceStillContainsNoDeprecatedDeclaration() throws Exception {
        new DeprecatedManifestRetirementGuardTest().productionSourceContainsNoDeprecatedAnnotations();
    }
}
