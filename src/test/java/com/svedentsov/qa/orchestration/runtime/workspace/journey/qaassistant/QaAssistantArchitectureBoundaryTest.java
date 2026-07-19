package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QaAssistantArchitectureBoundaryTest {

    @Test
    void publicSliceUsesJourneyPortsAndDoesNotReachSharedWorkspaceServices() throws Exception {
        Path root = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace/journey/qaassistant"
        );
        String sources;
        try (Stream<Path> files = Files.walk(root)) {
            sources = files.filter(path -> path.toString().endsWith(".java"))
                .map(this::read)
                .reduce("", (left, right) -> left + "\n" + right);
        }

        assertTrue(sources.contains("interface QaJourneyLauncherPort"));
        assertTrue(sources.contains("interface QaAssistantContextVerifier"));
        assertTrue(sources.contains("interface QaAssistantApprovalVerifier"));
        assertFalse(sources.contains("AgentTaskWorkspaceService"));
        assertFalse(sources.contains("runtime.workspace.execution"));
        assertFalse(sources.contains("runtime.workspace.verification"));
        assertFalse(sources.contains("runtime.workspace.readiness"));
        assertFalse(sources.contains("autonomous-developer"));
        assertFalse(sources.contains("test-quality-gate"));
    }

    @Test
    void workspaceLauncherDelegatesVerifiedContextEncodingToItsBoundaryCodec() throws Exception {
        Path workspace = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace"
        );
        String launcher = Files.readString(
            workspace.resolve("WorkspaceQaJourneyLauncherAdapter.java"));
        String codec = Files.readString(
            workspace.resolve("WorkspaceQaJourneyAuthorityCodec.java"));

        assertTrue(launcher.contains("WorkspaceQaJourneyAuthorityCodec authorityCodec"));
        assertFalse(launcher.contains("VERIFIED_CONTEXT_LIST"));
        assertFalse(launcher.contains("private List<VerifiedContext> readContext"));
        assertTrue(codec.contains("TypeReference<List<VerifiedContext>>"));
        assertTrue(codec.contains("boolean matchesPlan"));
    }

    private String read(Path path) {
        try {
            return Files.readString(path);
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}
