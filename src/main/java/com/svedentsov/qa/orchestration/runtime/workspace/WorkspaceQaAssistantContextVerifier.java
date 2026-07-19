package com.svedentsov.qa.orchestration.runtime.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionArtifactStore;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContextVerifier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;

/** Проверяет контекст J8 только по связанным неизменяемым артефакту и серверной квитанции. */
@Component
public final class WorkspaceQaAssistantContextVerifier implements QaAssistantContextVerifier {

    private final DatabaseClient databaseClient;
    private final WorkspaceExecutionArtifactStore artifactStore;
    private final WorkspaceJourneyContextArtifactValidator artifactValidator;

    @Autowired
    public WorkspaceQaAssistantContextVerifier(
            DatabaseClient databaseClient,
            WorkspaceExecutionArtifactStore artifactStore,
            WorkspaceJourneyContextArtifactValidator artifactValidator
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.artifactStore = Objects.requireNonNull(artifactStore, "artifactStore");
        this.artifactValidator = Objects.requireNonNull(artifactValidator, "artifactValidator");
    }

    public WorkspaceQaAssistantContextVerifier(DatabaseClient databaseClient) {
        this(databaseClient, new WorkspaceExecutionArtifactStore(databaseClient),
                new WorkspaceJourneyContextArtifactValidator(
                        new ObjectMapper().findAndRegisterModules()));
    }

    @Override
    public Mono<List<VerifiedContext>> verify(
            AssistantScope scope,
            List<ContextClaim> claims
    ) {
        AssistantScope exactScope = Objects.requireNonNull(scope, "scope");
        List<ContextClaim> requested = List.copyOf(claims == null ? List.of() : claims);
        return Flux.fromIterable(requested)
                .concatMap(claim -> verifyOne(exactScope, claim))
                .collectList();
    }

    private Mono<VerifiedContext> verifyOne(AssistantScope scope, ContextClaim claim) {
        UUID artifactId = uuid(claim.artifactRef(), "QA_ASSISTANT_CONTEXT_ARTIFACT_ID_INVALID");
        UUID evidenceId = uuid(
                claim.evidenceReceiptRef(), "QA_ASSISTANT_CONTEXT_RECEIPT_ID_INVALID");
        return databaseClient.sql("""
                SELECT artifact.content_hash AS artifact_hash, artifact.artifact_type,
                       evidence.verified_at, evidence.id AS evidence_id
                FROM agent_task_workspace_execution_artifacts artifact
                JOIN agent_task_workspace_step_receipts receipt
                  ON receipt.run_id = artifact.run_id
                 AND receipt.step_id = artifact.step_id
                 AND receipt.task_id = artifact.task_id
                JOIN agent_task_workspace_evidence_receipts evidence
                  ON evidence.execution_receipt_id = receipt.receipt_id
                 AND evidence.workspace_id = artifact.workspace_id
                 AND evidence.run_id = artifact.run_id
                 AND evidence.step_id = artifact.step_id
                 AND evidence.task_id = artifact.task_id
                WHERE artifact.artifact_id = :artifactId
                  AND evidence.id = :evidenceId
                  AND artifact.workspace_id = :workspaceId
                  AND artifact.tenant_id = :tenantId
                  AND artifact.project_id = :projectId
                  AND artifact.session_id = :sessionId
                  AND evidence.origin = 'EXECUTION_RECEIPT'
                  AND evidence.evidence_kind = 'CONTEXT'
                  AND evidence.integrity = 'VERIFIED'
                  AND evidence.source_receipt_digest = receipt.receipt_digest
                  AND evidence.content_hash = receipt.output_hash
                  AND evidence.content_hash = artifact.content_hash
                  AND evidence.observed_at = receipt.verified_at
                  AND evidence.verified_at = receipt.verified_at
                  AND artifact.created_at <= receipt.verified_at
                  AND EXISTS (
                      SELECT 1
                      FROM jsonb_array_elements(receipt.artifacts_json::JSONB) item
                      WHERE item->>'artifactId' = CAST(:artifactId AS TEXT)
                        AND item->>'contentHash' = artifact.content_hash
                  )
                """)
                .bind("artifactId", artifactId)
                .bind("evidenceId", evidenceId)
                .bind("workspaceId", scope.workspaceId())
                .bind("tenantId", scope.tenantId())
                .bind("projectId", scope.projectId())
                .bind("sessionId", scope.sessionId())
                .map((row, metadata) -> new VerifiedContextRow(
                        row.get("artifact_hash", String.class),
                        row.get("artifact_type", String.class),
                        row.get("verified_at", Instant.class),
                        row.get("evidence_id", UUID.class)))
                .one()
                .switchIfEmpty(Mono.error(new SecurityException(
                        "QA_ASSISTANT_CONTEXT_NOT_VERIFIED")))
                .flatMap(row -> artifactStore.find(artifactId)
                        .switchIfEmpty(Mono.error(new SecurityException(
                                "QA_ASSISTANT_CONTEXT_ARTIFACT_NOT_FOUND")))
                        .map(stored -> verified(scope, claim, evidenceId, row, stored)));
    }

    private VerifiedContext verified(
            AssistantScope scope,
            ContextClaim claim,
            UUID evidenceId,
            VerifiedContextRow row,
            WorkspaceExecutionArtifactStore.StoredArtifact stored
    ) {
        if (row.artifactHash() == null || row.artifactType() == null
                || row.verifiedAt() == null || !evidenceId.equals(row.evidenceId())
                || !stored.artifactId().equals(UUID.fromString(claim.artifactRef()))
                || !stored.workspaceId().equals(scope.workspaceId())
                || !stored.tenantId().equals(scope.tenantId())
                || !stored.projectId().equals(scope.projectId())
                || !stored.sessionId().equals(scope.sessionId())
                || !stored.contentHash().equals(row.artifactHash())
                || !stored.artifactType().equals(row.artifactType())) {
            throw new SecurityException("QA_ASSISTANT_CONTEXT_REREAD_MISMATCH");
        }
        WorkspaceJourneyContextArtifactValidator.ValidatedArtifact validated =
                artifactValidator.validate(claim.kind(), claim.schemaVersion(), stored);
        EvidenceRef evidence = new EvidenceRef(
                evidenceId, scope.scopeHash(), EvidenceKind.CONTEXT,
                stored.contentHash(), EvidenceIntegrity.VERIFIED,
                "workspace-evidence-receipt", evidenceId.toString(), row.verifiedAt()
        );
        return new VerifiedContext(
                claim.kind(), claim.artifactRef(), validated.schema().artifactType(),
                validated.schema().version(), stored.contentHash(), evidence);
    }

    private UUID uuid(String value, String code) {
        try {
            return UUID.fromString(value == null ? "" : value.trim());
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException(code, error);
        }
    }

    private record VerifiedContextRow(
            String artifactHash,
            String artifactType,
            Instant verifiedAt,
            UUID evidenceId
    ) {
    }
}
