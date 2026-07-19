package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserArtifactClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.ExplorationRun;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryHashing;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.SanitizedExploratoryArtifactStore;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class J4UiAuditExecutorBoundaryTest {
    private final J4WorkspaceArtifactSupport support = new J4WorkspaceArtifactSupport(
        mock(WorkspaceExecutionArtifactStore.class),
        mock(WorkspaceJourneyContextArtifactReader.class),
        new ObjectMapper().findAndRegisterModules());
    private final J4UiAuditExecutor executor = new J4UiAuditExecutor(
        support, mock(SanitizedExploratoryArtifactStore.class), mock(ExploratoryHashing.class));

    @Test
    void candidateGenerationCoversPositiveZeroAndManualOnlyFindings() {
        ExplorationRun run = mock(ExplorationRun.class);
        BrowserArtifactClaim artifact = mock(BrowserArtifactClaim.class);
        UUID runId = UUID.randomUUID();
        UUID artifactId = UUID.randomUUID();
        UUID actionId = UUID.randomUUID();
        when(run.runId()).thenReturn(runId);
        when(artifact.artifactId()).thenReturn(artifactId);

        List<J4AuditCandidate> absent = candidates(run, artifact, actionId, Map.of(
            "imagesWithoutAlt", 0,
            "inputsWithoutLabel", 0,
            "buttonsWithoutName", 0,
            "headings", 0,
            "landmarks", 0));
        assertThat(absent).hasSize(3);

        List<J4AuditCandidate> present = candidates(run, artifact, actionId, Map.of(
            "imagesWithoutAlt", 2,
            "inputsWithoutLabel", 3,
            "buttonsWithoutName", 4,
            "headings", 1,
            "landmarks", 1));
        assertThat(present).hasSize(4);
        assertThat(present).allMatch(candidate -> candidate.actionId().equals(actionId));
    }

    @SuppressWarnings("unchecked")
    private List<J4AuditCandidate> candidates(
        ExplorationRun run, BrowserArtifactClaim artifact, UUID actionId,
        Map<String, Integer> counts
    ) {
        try {
            Method method = J4UiAuditExecutor.class.getDeclaredMethod(
                "candidates", ExplorationRun.class, BrowserArtifactClaim.class, UUID.class, Map.class);
            method.setAccessible(true);
            return (List<J4AuditCandidate>) method.invoke(executor, run, artifact, actionId, counts);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof RuntimeException runtime) throw runtime;
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
