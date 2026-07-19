package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecurityJourneyArchitectureBoundaryTest {

    @Test
    void sliceUsesStrictPortsWithoutReachingLegacyAgentsOrSharedWorkspaceServices() throws Exception {
        Path root = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace/journey/security"
        );
        String sources;
        try (Stream<Path> files = Files.walk(root)) {
            sources = files.filter(path -> path.toString().endsWith(".java"))
                .map(this::read)
                .reduce("", (left, right) -> left + "\n" + right);
        }

        assertTrue(sources.contains("interface SecuritySourcePort"));
        assertTrue(sources.contains("interface SecuritySandboxGateway"));
        assertTrue(sources.contains("interface AccessRuleModelPort"));
        assertFalse(sources.contains("RbacExtractorAgent"));
        assertFalse(sources.contains("AuthTestBuilderAgent"));
        assertFalse(sources.contains("FuzzingTestGeneratorAgent"));
        assertFalse(sources.contains("SecurityReviewRouteProvider"));
        assertFalse(sources.contains("AgentTaskWorkspaceService"));
        assertFalse(sources.contains("runtime.workspace.execution"));
        assertFalse(sources.contains("runtime.workspace.verification"));
        assertFalse(sources.contains("runtime.workspace.readiness"));
    }

    private String read(Path path) {
        try {
            return Files.readString(path);
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}
