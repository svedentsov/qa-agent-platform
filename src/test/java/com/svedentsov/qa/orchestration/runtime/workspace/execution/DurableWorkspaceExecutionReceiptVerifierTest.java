package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DurableWorkspaceExecutionReceiptVerifierTest {

    @Test
    void verifiesRegisteredCapabilityAndExactDurableArtifactCoordinates() {
        WorkspaceExecutionArtifactStore store = mock(WorkspaceExecutionArtifactStore.class);
        OrchestrationTimeSource time = mock(OrchestrationTimeSource.class);
        Instant now = Instant.parse("2026-07-11T12:00:00Z");
        when(time.now()).thenReturn(now);
        Fixture fixture = fixture("qa.requirements.analyze", "1");
        when(store.find(fixture.claim().artifactId())).thenReturn(Mono.just(fixture.artifact()));
        DurableWorkspaceExecutionReceiptVerifier verifier =
                new DurableWorkspaceExecutionReceiptVerifier(store, time);

        StepVerifier.create(verifier.verify(fixture.receipt(), fixture.scope()))
                .assertNext(verified -> {
                    assertThat(verified.receipt()).isEqualTo(fixture.receipt());
                    assertThat(verified.scope()).isEqualTo(fixture.scope());
                    assertThat(verified.artifacts()).hasSize(1);
                    assertThat(verified.verifierId()).isEqualTo("workspace-execution-artifact-store-v1");
                    assertThat(verified.verificationEvidenceHash()).hasSize(64);
                    assertThat(verified.verifiedAt()).isEqualTo(now);
                })
                .verifyComplete();
    }

    @Test
    void unknownCapabilityFailsBeforeArtifactLookup() {
        WorkspaceExecutionArtifactStore store = mock(WorkspaceExecutionArtifactStore.class);
        OrchestrationTimeSource time = mock(OrchestrationTimeSource.class);
        Fixture fixture = fixture("unknown.capability", "1");
        DurableWorkspaceExecutionReceiptVerifier verifier =
                new DurableWorkspaceExecutionReceiptVerifier(store, time);

        StepVerifier.create(verifier.verify(fixture.receipt(), fixture.scope()))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(WorkspaceExecutionException.class)
                        .hasMessageContaining("not registered"))
                .verify();

        verifyNoInteractions(store);
    }

    @Test
    void rejectsVersionEmptyArtifactsUnbackedOutputAndMissingArtifact() {
        for (Fixture invalid : List.of(
                fixture("qa.requirements.analyze", "999"),
                withArtifacts(fixture("qa.requirements.analyze", "1"), List.of(), "a".repeat(64)),
                withArtifacts(fixture("qa.requirements.analyze", "1"),
                        List.of(fixture("qa.requirements.analyze", "1").claim()), "f".repeat(64)))) {
            WorkspaceExecutionArtifactStore store = mock(WorkspaceExecutionArtifactStore.class);
            DurableWorkspaceExecutionReceiptVerifier verifier =
                    new DurableWorkspaceExecutionReceiptVerifier(store, Instant::now);
            StepVerifier.create(verifier.verify(invalid.receipt(), invalid.scope()))
                    .expectError(WorkspaceExecutionException.class)
                    .verify();
        }

        Fixture missing = fixture("qa.requirements.analyze", "1");
        WorkspaceExecutionArtifactStore store = mock(WorkspaceExecutionArtifactStore.class);
        when(store.find(missing.claim().artifactId())).thenReturn(Mono.empty());
        StepVerifier.create(new DurableWorkspaceExecutionReceiptVerifier(store, Instant::now)
                        .verify(missing.receipt(), missing.scope()))
                .expectErrorMatches(error -> error instanceof WorkspaceExecutionException
                        && error.getMessage().contains("absent"))
                .verify();
    }

    @Test
    void everyStoredArtifactCoordinateAndChecksumMustMatch() {
        for (String mismatch : List.of(
                "workspaceId", "boardId", "runId", "stepId", "taskId", "tenantId",
                "projectId", "sessionId", "artifactId", "artifactType", "contentHash",
                "contentSize", "payloadJson")) {
            Fixture fixture = fixture("qa.requirements.analyze", "1");
            WorkspaceExecutionArtifactStore store = mock(WorkspaceExecutionArtifactStore.class);
            when(store.find(fixture.claim().artifactId()))
                    .thenReturn(Mono.just(mismatched(fixture, mismatch)));

            StepVerifier.create(new DurableWorkspaceExecutionReceiptVerifier(store, Instant::now)
                            .verify(fixture.receipt(), fixture.scope()))
                    .expectErrorMatches(error -> error instanceof WorkspaceExecutionException
                            && error.getMessage().contains("coordinates or checksum differ"))
                    .verify();
        }
    }

    private Fixture withArtifacts(
            Fixture fixture,
            List<WorkspaceExecutionContracts.ArtifactClaim> artifacts,
            String outputHash
    ) {
        WorkspaceExecutionContracts.WorkerReceipt source = fixture.receipt();
        WorkspaceExecutionContracts.WorkerReceipt receipt = new WorkspaceExecutionContracts.WorkerReceipt(
                source.receiptId(), source.workspaceId(), source.boardId(), source.runId(),
                source.stepId(), source.taskId(), source.workerId(), source.fencingToken(),
                source.capabilityId(), source.capabilityVersion(), source.inputHash(), outputHash,
                source.outcome(), source.exitCode(), artifacts);
        return new Fixture(fixture.scope(), fixture.claim(), receipt, fixture.artifact());
    }

    private WorkspaceExecutionArtifactStore.StoredArtifact mismatched(Fixture fixture, String mismatch) {
        WorkspaceExecutionArtifactStore.StoredArtifact value = fixture.artifact();
        return new WorkspaceExecutionArtifactStore.StoredArtifact(
                "artifactId".equals(mismatch) ? UUID.randomUUID() : value.artifactId(),
                "workspaceId".equals(mismatch) ? UUID.randomUUID() : value.workspaceId(),
                "boardId".equals(mismatch) ? UUID.randomUUID() : value.boardId(),
                "runId".equals(mismatch) ? UUID.randomUUID() : value.runId(),
                "stepId".equals(mismatch) ? UUID.randomUUID() : value.stepId(),
                "taskId".equals(mismatch) ? UUID.randomUUID() : value.taskId(),
                "tenantId".equals(mismatch) ? "other" : value.tenantId(),
                "projectId".equals(mismatch) ? UUID.randomUUID() : value.projectId(),
                "sessionId".equals(mismatch) ? UUID.randomUUID() : value.sessionId(),
                "artifactType".equals(mismatch) ? "OTHER" : value.artifactType(),
                "contentHash".equals(mismatch) ? "f".repeat(64) : value.contentHash(),
                "contentSize".equals(mismatch) ? value.contentSize() + 1 : value.contentSize(),
                "payloadJson".equals(mismatch) ? "{}" : value.payloadJson(),
                value.createdAt());
    }

    private Fixture fixture(String capabilityId, String capabilityVersion) {
        UUID workspaceId = UUID.randomUUID();
        UUID boardId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID stepId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID artifactId = UUID.randomUUID();
        String payload = "{\"result\":\"verified\"}";
        String hash = WorkspaceExecutionSnapshotHasher.sha256(payload);
        WorkspaceExecutionContracts.Scope scope = new WorkspaceExecutionContracts.Scope(
                "tenant-a", UUID.randomUUID(), UUID.randomUUID());
        WorkspaceExecutionContracts.ArtifactClaim claim =
                new WorkspaceExecutionContracts.ArtifactClaim(
                        artifactId, "WORKSPACE_STEP_RESULT", hash,
                        payload.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
        WorkspaceExecutionContracts.WorkerReceipt receipt = new WorkspaceExecutionContracts.WorkerReceipt(
                UUID.randomUUID(), workspaceId, boardId, runId, stepId, taskId,
                "worker", 4, capabilityId, capabilityVersion,
                "a".repeat(64), hash, WorkspaceExecutionContracts.StepOutcome.SUCCEEDED, 0,
                List.of(claim));
        WorkspaceExecutionArtifactStore.StoredArtifact artifact =
                new WorkspaceExecutionArtifactStore.StoredArtifact(
                        artifactId, workspaceId, boardId, runId, stepId, taskId,
                        scope.tenantId(), scope.projectId(), scope.sessionId(),
                        claim.artifactType(), hash, claim.size(), payload,
                        Instant.parse("2026-07-11T11:59:00Z"));
        return new Fixture(scope, claim, receipt, artifact);
    }

    private record Fixture(
            WorkspaceExecutionContracts.Scope scope,
            WorkspaceExecutionContracts.ArtifactClaim claim,
            WorkspaceExecutionContracts.WorkerReceipt receipt,
            WorkspaceExecutionArtifactStore.StoredArtifact artifact
    ) {
    }
}
