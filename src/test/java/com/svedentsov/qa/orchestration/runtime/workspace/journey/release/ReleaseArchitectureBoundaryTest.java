package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReleaseArchitectureBoundaryTest {

    @Test
    void releaseSliceUsesNeutralPortsAndDoesNotImportJourneyOrWorkspaceImplementations() throws Exception {
        Path root = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace/journey/release");
        String sources;
        try (Stream<Path> files = Files.walk(root)) {
            sources = files.filter(path -> path.toString().endsWith(".java"))
                .map(this::read)
                .reduce("", (left, right) -> left + "\n" + right);
        }

        assertTrue(sources.contains("interface ReleaseEvidencePort"));
        assertTrue(sources.contains("interface ReleaseGateReviewVerifier"));
        assertTrue(sources.contains("interface ReleaseExceptionVerifier"));
        assertFalse(sources.contains("AgentTaskWorkspaceService"));
        assertFalse(sources.contains("ReleaseGateRouteProvider"));
        assertFalse(sources.contains("runtime.workspace.execution"));
        assertFalse(sources.contains("runtime.workspace.verification"));
        assertFalse(sources.contains("runtime.workspace.readiness"));
        assertFalse(sources.contains("journey.requirement"));
        assertFalse(sources.contains("journey.regression"));
        assertFalse(sources.contains("journey.defect"));
        assertFalse(sources.contains("journey.exploratory"));
        assertFalse(sources.contains("journey.security"));
    }

    private String read(Path path) {
        try {
            return Files.readString(path);
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}
