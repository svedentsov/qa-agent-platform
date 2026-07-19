package com.svedentsov.qa.orchestration.retirement;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class LegacyRetirementPrerequisiteEvidenceTest {

    private static final List<Path> EXTERNAL_SOURCE_ROOTS = List.of(
        Path.of("src/main/java/com/svedentsov/qa/agent"),
        Path.of("src/main/java/com/svedentsov/qa/chat"),
        Path.of("src/main/java/com/svedentsov/qa/rag"),
        Path.of("src/main/java/com/svedentsov/qa/skills"),
        Path.of("src/main/java/com/svedentsov/qa/web"));

    @Test
    void completeRegistryMatchesCurrentExternalBoundary() throws Exception {
        assertEquals(LegacyRetirementContracts.RegistryCompleteness.COMPLETE,
            LegacyEntrypointRegistry.current().completeness());
        for (Path root : EXTERNAL_SOURCE_ROOTS) {
            try (var files = Files.walk(root)) {
                assertFalse(files
                    .filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".java"))
                    .anyMatch(this::referencesOrchestration),
                    () -> "ORCH-601 external reference returned under " + root);
            }
        }
    }

    private boolean referencesOrchestration(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8)
                .contains("com.svedentsov.qa.orchestration");
        } catch (Exception error) {
            throw new IllegalStateException("Cannot verify " + path, error);
        }
    }

}
