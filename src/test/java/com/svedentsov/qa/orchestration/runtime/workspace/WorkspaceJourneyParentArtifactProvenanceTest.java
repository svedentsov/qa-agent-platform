package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore.StoredArtifact;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ParentArtifactReference;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Scope;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkspaceJourneyParentArtifactProvenanceTest {

    @Test
    void acceptsOnlyTheExactStoredArtifactCoordinates() {
        Fixture fixture = fixture();

        assertThatCode(() -> WorkspaceJourneyParentArtifactProvenance.requireExact(
                fixture.command(), fixture.reference(), fixture.stored(), "PARENT_INVALID"))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsAnArtifactFromAnotherDirectParentStep() {
        Fixture fixture = fixture();
        when(fixture.stored().stepId()).thenReturn(UUID.randomUUID());

        assertThatThrownBy(() -> WorkspaceJourneyParentArtifactProvenance.requireExact(
                fixture.command(), fixture.reference(), fixture.stored(), "PARENT_INVALID"))
                .isInstanceOf(SecurityException.class)
                .hasMessage("PARENT_INVALID");
    }

    @Test
    void rejectsAnArtifactCreatedAfterTheVerifiedReceipt() {
        Fixture fixture = fixture();
        Instant createdAfterReceipt = fixture.reference().verifiedAt().plusNanos(1);
        when(fixture.stored().createdAt()).thenReturn(createdAfterReceipt);

        assertThatThrownBy(() -> WorkspaceJourneyParentArtifactProvenance.requireExact(
                fixture.command(), fixture.reference(), fixture.stored(), "PARENT_INVALID"))
                .isInstanceOf(SecurityException.class)
                .hasMessage("PARENT_INVALID");
    }

    private Fixture fixture() {
        UUID workspaceId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID stepId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID artifactId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        Instant verifiedAt = Instant.parse("2026-07-13T10:00:01Z");
        String artifactType = "j3.normalized-run";
        String contentHash = "a".repeat(64);
        long contentSize = 42L;
        Command command = mock(Command.class);
        ParentArtifactReference reference = mock(ParentArtifactReference.class);
        StoredArtifact stored = mock(StoredArtifact.class);
        Scope scope = new Scope("tenant-one", projectId, sessionId);
        when(command.workspaceId()).thenReturn(workspaceId);
        when(command.runId()).thenReturn(runId);
        when(command.scope()).thenReturn(scope);
        when(reference.artifactId()).thenReturn(artifactId);
        when(reference.parentStepId()).thenReturn(stepId);
        when(reference.parentTaskId()).thenReturn(taskId);
        when(reference.artifactType()).thenReturn(artifactType);
        when(reference.contentHash()).thenReturn(contentHash);
        when(reference.size()).thenReturn(contentSize);
        when(reference.verifiedAt()).thenReturn(verifiedAt);
        when(stored.artifactId()).thenReturn(artifactId);
        when(stored.workspaceId()).thenReturn(workspaceId);
        when(stored.runId()).thenReturn(runId);
        when(stored.stepId()).thenReturn(stepId);
        when(stored.taskId()).thenReturn(taskId);
        when(stored.tenantId()).thenReturn(scope.tenantId());
        when(stored.projectId()).thenReturn(projectId);
        when(stored.sessionId()).thenReturn(sessionId);
        when(stored.artifactType()).thenReturn(artifactType);
        when(stored.contentHash()).thenReturn(contentHash);
        when(stored.contentSize()).thenReturn(contentSize);
        when(stored.createdAt()).thenReturn(verifiedAt.minusSeconds(1));
        return new Fixture(command, reference, stored);
    }

    private record Fixture(
            Command command,
            ParentArtifactReference reference,
            StoredArtifact stored
    ) {
    }
}
