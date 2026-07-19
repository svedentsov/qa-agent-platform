package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;

/** Verifies capability identity and every output artifact against authoritative stores. */
@Component
public final class DurableWorkspaceExecutionReceiptVerifier implements WorkspaceExecutionReceiptVerifier {

    private static final String VERIFIER_ID = "workspace-execution-artifact-store-v1";

    private final WorkspaceExecutionArtifactStore artifactStore;
    private final OrchestrationTimeSource timeSource;

    public DurableWorkspaceExecutionReceiptVerifier(
            WorkspaceExecutionArtifactStore artifactStore,
            OrchestrationTimeSource timeSource
    ) {
        this.artifactStore = Objects.requireNonNull(artifactStore, "artifactStore");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
    }

    @Override
    public Mono<WorkspaceExecutionContracts.VerifiedReceipt> verify(
            WorkspaceExecutionContracts.WorkerReceipt receipt,
            WorkspaceExecutionContracts.Scope scope
    ) {
        return Mono.defer(() -> {
            var capability = WorkspaceExecutionCapabilities.find(receipt.capabilityId())
                    .filter(value -> Integer.toString(value.version()).equals(receipt.capabilityVersion()))
                    .orElseThrow(() -> rejected("Workspace receipt capability is not registered at that version"));
            if (receipt.artifacts().isEmpty()) {
                return Mono.error(rejected("Workspace receipt must reference a durable result artifact"));
            }
            if (receipt.artifacts().stream().noneMatch(
                    artifact -> artifact.contentHash().equals(receipt.outputHash()))) {
                return Mono.error(rejected("Workspace output hash is not backed by a durable artifact"));
            }
            return Flux.fromIterable(receipt.artifacts())
                    .concatMap(claim -> artifactStore.find(claim.artifactId())
                            .switchIfEmpty(Mono.error(rejected("Workspace result artifact is absent")))
                            .flatMap(stored -> matches(stored, receipt, scope, claim)
                                    ? Mono.just(new WorkspaceExecutionContracts.VerifiedArtifactReference(
                                            claim.artifactId(), claim.artifactType(), claim.contentHash(), claim.size(),
                                            "workspace-artifact:" + claim.artifactId()))
                                    : Mono.error(rejected("Workspace result artifact coordinates or checksum differ"))))
                    .collectList()
                    .map(artifacts -> verified(receipt, scope, artifacts, capability.versionedId()));
        });
    }

    private boolean matches(
            WorkspaceExecutionArtifactStore.StoredArtifact stored,
            WorkspaceExecutionContracts.WorkerReceipt receipt,
            WorkspaceExecutionContracts.Scope scope,
            WorkspaceExecutionContracts.ArtifactClaim claim
    ) {
        return stored.workspaceId().equals(receipt.workspaceId())
                && stored.boardId().equals(receipt.boardId())
                && stored.runId().equals(receipt.runId())
                && stored.stepId().equals(receipt.stepId())
                && stored.taskId().equals(receipt.taskId())
                && stored.tenantId().equals(scope.tenantId())
                && stored.projectId().equals(scope.projectId())
                && stored.sessionId().equals(scope.sessionId())
                && stored.artifactId().equals(claim.artifactId())
                && stored.artifactType().equals(claim.artifactType())
                && stored.contentHash().equals(claim.contentHash())
                && stored.contentSize() == claim.size()
                && WorkspaceExecutionSnapshotHasher.sha256(stored.payloadJson()).equals(claim.contentHash());
    }

    private WorkspaceExecutionContracts.VerifiedReceipt verified(
            WorkspaceExecutionContracts.WorkerReceipt receipt,
            WorkspaceExecutionContracts.Scope scope,
            List<WorkspaceExecutionContracts.VerifiedArtifactReference> artifacts,
            String capabilityVersionedId
    ) {
        String evidence = WorkspaceExecutionSnapshotHasher.sha256(String.join("|",
                VERIFIER_ID,
                capabilityVersionedId,
                receipt.receiptId().toString(),
                receipt.workspaceId().toString(),
                receipt.boardId().toString(),
                receipt.runId().toString(),
                receipt.stepId().toString(),
                receipt.taskId().toString(),
                scope.tenantId(),
                scope.projectId().toString(),
                scope.sessionId().toString(),
                receipt.inputHash(),
                receipt.outputHash(),
                artifacts.stream().map(value -> value.artifactId() + ":" + value.contentHash())
                        .reduce((left, right) -> left + "," + right).orElse("")));
        return new WorkspaceExecutionContracts.VerifiedReceipt(
                receipt, scope, artifacts, VERIFIER_ID, evidence, timeSource.now());
    }

    private WorkspaceExecutionException rejected(String message) {
        return new WorkspaceExecutionException(
                WorkspaceExecutionFailureCode.RECEIPT_REJECTED, message);
    }
}
