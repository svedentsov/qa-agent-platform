package com.svedentsov.qa.orchestration.runtime.workspace;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class J5WorkspaceJourneyExecutorConfigurationTest {

    @Test
    void productionRouteUsesStrictContextAdaptersAndKeepsActiveSandboxConditional() throws Exception {
        String source = Files.readString(Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/workspace/"
                + "J5WorkspaceJourneyExecutorConfiguration.java"));

        assertTrue(source.contains("j5-strict-context-source-v1"));
        assertTrue(source.contains("j5-strict-access-policy-model-v1"));
        assertTrue(source.contains("j5-deterministic-security-cases-v1"));
        assertTrue(source.contains("DurableSecuritySandboxGateway.class"));
        assertTrue(source.contains("J5SecurityDangerousApprovalBoundary.class"));
        assertTrue(source.contains("J5SecurityEnvironmentBoundary.class"));
        assertFalse(source.contains("RbacExtractorAgent"));
        assertFalse(source.contains("AuthTestBuilderAgent"));
        assertFalse(source.contains("FuzzingTestGeneratorAgent"));
    }
}
