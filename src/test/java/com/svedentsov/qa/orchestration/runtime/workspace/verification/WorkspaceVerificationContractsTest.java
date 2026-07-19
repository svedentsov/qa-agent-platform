package com.svedentsov.qa.orchestration.runtime.workspace.verification;

import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.time.Instant;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspaceVerificationContractsTest {

    @Test
    void mutationCommandsDoNotAcceptWorkerLeaseFencingOrExecutionScopeFromCaller() {
        Set<String> forbidden = Set.of(
            "workspaceId", "runId", "stepId", "taskId", "workerId", "leaseId", "fencingToken"
        );
        assertNoForbiddenContext(WorkspaceVerificationCommands.RecordVerifiedCheck.class, forbidden);
        assertNoForbiddenContext(WorkspaceVerificationCommands.RecordVerifiedFinding.class, forbidden);
        assertNoForbiddenContext(WorkspaceVerificationCommands.CompleteRetest.class, forbidden);
        assertNoForbiddenContext(WorkspaceVerificationCommands.CloseDefect.class, forbidden);
    }

    @Test
    void manualCheckAndFindingCannotBeConstructedAsPassed() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");

        assertThatThrownBy(() -> new WorkspaceCheck(
            UUID.randomUUID(), UUID.randomUUID(), null, null, null, "MANUAL",
            VerificationStatus.PASSED, EvidenceOrigin.MANUAL_NOTE, EvidenceIntegrity.MANUAL_UNVERIFIED,
            null, 0, null, null, now, now, now
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WorkspaceFinding(
            UUID.randomUUID(), UUID.randomUUID(), null, null, null, "UI", "HIGH", "Наблюдение",
            VerificationStatus.PASSED, EvidenceOrigin.MANUAL_OBSERVATION, EvidenceIntegrity.MANUAL_UNVERIFIED,
            null, 0, null, null, now, now, now
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void retestMustUseAnotherRunAndPassedRetestNeedsReceipts() {
        UUID runId = UUID.randomUUID();
        Instant now = Instant.parse("2026-01-01T00:00:00Z");

        assertThatThrownBy(() -> new RetestRun(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), runId, runId, "fix-1",
            VerificationStatus.READY, null, null, 0, now, null, null, now, now
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RetestRun(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), runId, UUID.randomUUID(), "fix-1",
            VerificationStatus.PASSED, null, null, 0, now, now, now, now, now
        )).isInstanceOf(IllegalArgumentException.class);
    }

    private void assertNoForbiddenContext(Class<?> commandType, Set<String> forbidden) {
        Set<String> components = Arrays.stream(commandType.getRecordComponents())
            .map(RecordComponent::getName)
            .collect(Collectors.toSet());
        assertThat(components).doesNotContainAnyElementsOf(forbidden);
    }
}
