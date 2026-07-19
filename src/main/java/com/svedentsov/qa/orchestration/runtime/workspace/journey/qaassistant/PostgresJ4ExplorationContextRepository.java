package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextKind;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J4ExplorationContextContracts.*;

/** PostgreSQL-backed, append-only J4 context capture. */
@Component
public final class PostgresJ4ExplorationContextRepository
        implements J4ExplorationContextRepository {

    private final DatabaseClient database;
    private final ObjectMapper mapper;

    public PostgresJ4ExplorationContextRepository(DatabaseClient database, ObjectMapper mapper) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    @Override
    public Mono<CaptureView> create(CreateCommand command) {
        CreateCommand value = Objects.requireNonNull(command, "command");
        return database.sql("""
                        SELECT capture_id
                        FROM create_agent_j4_exploration_context_capture(
                            :captureId, :runId,
                            :charterStepId, :charterTaskId, :charterArtifactId,
                            :charterReceiptId, :charterEvidenceId,
                            :environmentStepId, :environmentTaskId, :environmentArtifactId,
                            :environmentReceiptId, :environmentEvidenceId,
                            :workspaceId, :tenantId, :projectId, :sessionId,
                            :objective, :startUrl, :allowedOrigin,
                            CAST(:expectedChecks AS JSONB), CAST(:stopConditions AS JSONB),
                            :timeboxMinutes, CAST(:allowedActions AS JSONB),
                            :environmentLabel, :policyVersion,
                            :deploymentRevision, :deploymentEvidenceHash,
                            :requestedBy, :idempotencyKey
                        )
                        """)
                .bind("captureId", value.captureId())
                .bind("runId", value.runId())
                .bind("charterStepId", value.charterStepId())
                .bind("charterTaskId", value.charterTaskId())
                .bind("charterArtifactId", value.charterArtifactId())
                .bind("charterReceiptId", value.charterReceiptId())
                .bind("charterEvidenceId", value.charterEvidenceId())
                .bind("environmentStepId", value.environmentStepId())
                .bind("environmentTaskId", value.environmentTaskId())
                .bind("environmentArtifactId", value.environmentArtifactId())
                .bind("environmentReceiptId", value.environmentReceiptId())
                .bind("environmentEvidenceId", value.environmentEvidenceId())
                .bind("workspaceId", value.scope().workspaceId())
                .bind("tenantId", value.scope().tenantId())
                .bind("projectId", value.scope().projectId())
                .bind("sessionId", value.scope().sessionId())
                .bind("objective", value.objective())
                .bind("startUrl", value.startUrl())
                .bind("allowedOrigin", value.allowedOrigin())
                .bind("expectedChecks", json(value.expectedChecks()))
                .bind("stopConditions", json(value.stopConditions()))
                .bind("timeboxMinutes", value.timeboxMinutes())
                .bind("allowedActions", json(value.allowedActions()))
                .bind("environmentLabel", value.environmentLabel())
                .bind("policyVersion", value.policyVersion())
                .bind("deploymentRevision", value.deploymentProof().deploymentRevision())
                .bind("deploymentEvidenceHash", value.deploymentProof().deploymentEvidenceHash())
                .bind("requestedBy", value.requestedBy())
                .bind("idempotencyKey", value.idempotencyKey())
                .map((row, metadata) -> required(row.get("capture_id", UUID.class), "capture_id"))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException("J4_CONTEXT_CAPTURE_NOT_CREATED")))
                .flatMap(captureId -> find(value.scope(), captureId));
    }

    @Override
    public Mono<CaptureView> find(AssistantScope scope, UUID captureId) {
        AssistantScope exactScope = Objects.requireNonNull(scope, "scope");
        UUID exactCaptureId = Objects.requireNonNull(captureId, "captureId");
        return database.sql("""
                        SELECT capture.capture_id, capture.workspace_id, capture.start_uri,
                               capture.environment_label, capture.allowed_origin,
                               capture.timebox_minutes, capture.requested_by,
                               capture.charter_artifact_id, capture.charter_evidence_id,
                               capture.environment_artifact_id, capture.environment_evidence_id,
                               capture.created_at, capture.completed_at,
                               charter.artifact_type AS charter_type,
                               charter.content_hash AS charter_hash,
                               environment.artifact_type AS environment_type,
                               environment.content_hash AS environment_hash,
                               charter_evidence.evidence_kind AS charter_evidence_kind,
                               charter_evidence.integrity AS charter_integrity,
                               charter_evidence.content_hash AS charter_evidence_hash,
                               environment_evidence.evidence_kind AS environment_evidence_kind,
                               environment_evidence.integrity AS environment_integrity,
                               environment_evidence.content_hash AS environment_evidence_hash
                        FROM agent_j4_exploration_context_captures capture
                        JOIN agent_task_workspace_execution_artifacts charter
                          ON charter.artifact_id = capture.charter_artifact_id
                         AND charter.workspace_id = capture.workspace_id
                         AND charter.tenant_id = capture.tenant_id
                         AND charter.project_id = capture.project_id
                         AND charter.session_id = capture.session_id
                        JOIN agent_task_workspace_evidence_receipts charter_evidence
                          ON charter_evidence.id = capture.charter_evidence_id
                         AND charter_evidence.execution_receipt_id = capture.charter_receipt_id
                         AND charter_evidence.workspace_id = capture.workspace_id
                        JOIN agent_task_workspace_execution_artifacts environment
                          ON environment.artifact_id = capture.environment_artifact_id
                         AND environment.workspace_id = capture.workspace_id
                         AND environment.tenant_id = capture.tenant_id
                         AND environment.project_id = capture.project_id
                         AND environment.session_id = capture.session_id
                        JOIN agent_task_workspace_evidence_receipts environment_evidence
                          ON environment_evidence.id = capture.environment_evidence_id
                         AND environment_evidence.execution_receipt_id = capture.environment_receipt_id
                         AND environment_evidence.workspace_id = capture.workspace_id
                        WHERE capture.capture_id = :captureId
                          AND capture.workspace_id = :workspaceId
                          AND capture.tenant_id = :tenantId
                          AND capture.project_id = :projectId
                          AND capture.session_id = :sessionId
                        """)
                .bind("captureId", exactCaptureId)
                .bind("workspaceId", exactScope.workspaceId())
                .bind("tenantId", exactScope.tenantId())
                .bind("projectId", exactScope.projectId())
                .bind("sessionId", exactScope.sessionId())
                .map((row, metadata) -> view(new CaptureRow(
                        required(row.get("capture_id", UUID.class), "capture_id"),
                        required(row.get("workspace_id", UUID.class), "workspace_id"),
                        required(row.get("start_uri", String.class), "start_uri"),
                        required(row.get("environment_label", String.class), "environment_label"),
                        required(row.get("allowed_origin", String.class), "allowed_origin"),
                        required(row.get("timebox_minutes", Integer.class), "timebox_minutes"),
                        required(row.get("requested_by", String.class), "requested_by"),
                        required(row.get("charter_artifact_id", UUID.class), "charter_artifact_id"),
                        required(row.get("charter_evidence_id", UUID.class), "charter_evidence_id"),
                        required(row.get("environment_artifact_id", UUID.class), "environment_artifact_id"),
                        required(row.get("environment_evidence_id", UUID.class), "environment_evidence_id"),
                        required(row.get("created_at", Instant.class), "created_at"),
                        required(row.get("completed_at", Instant.class), "completed_at"),
                        required(row.get("charter_type", String.class), "charter_type"),
                        required(row.get("charter_hash", String.class), "charter_hash"),
                        required(row.get("environment_type", String.class), "environment_type"),
                        required(row.get("environment_hash", String.class), "environment_hash"),
                        required(row.get("charter_evidence_kind", String.class), "charter_evidence_kind"),
                        required(row.get("charter_integrity", String.class), "charter_integrity"),
                        required(row.get("charter_evidence_hash", String.class), "charter_evidence_hash"),
                        required(row.get("environment_evidence_kind", String.class), "environment_evidence_kind"),
                        required(row.get("environment_integrity", String.class), "environment_integrity"),
                        required(row.get("environment_evidence_hash", String.class), "environment_evidence_hash")
                )))
                .one()
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "J4_EXPLORATION_CONTEXT_CAPTURE_NOT_FOUND")));
    }

    private CaptureView view(CaptureRow row) {
        if (!CHARTER_ARTIFACT_TYPE.equals(row.charterType())
                || !ENVIRONMENT_ARTIFACT_TYPE.equals(row.environmentType())
                || !"CONTEXT".equals(row.charterEvidenceKind())
                || !"VERIFIED".equals(row.charterIntegrity())
                || !row.charterHash().equals(row.charterEvidenceHash())
                || !"CONTEXT".equals(row.environmentEvidenceKind())
                || !"VERIFIED".equals(row.environmentIntegrity())
                || !row.environmentHash().equals(row.environmentEvidenceHash())) {
            throw new IllegalStateException("J4_CONTEXT_CAPTURE_EVIDENCE_CHAIN_INVALID");
        }
        List<ContextClaim> claims = List.of(
                new ContextClaim(ContextKind.EXPLORATION_CHARTER,
                        row.charterArtifactId().toString(), row.charterEvidenceId().toString(), 2),
                new ContextClaim(ContextKind.ALLOWED_ENVIRONMENT,
                        row.environmentArtifactId().toString(), row.environmentEvidenceId().toString(), 1));
        return new CaptureView(
                row.captureId(), row.workspaceId(), CaptureStatus.SUCCEEDED,
                row.startUrl(), row.environmentLabel(), row.allowedOrigin(), row.timeboxMinutes(),
                row.requestedBy(), claims, "", row.createdAt(), row.completedAt());
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception error) {
            throw new IllegalArgumentException("J4_CONTEXT_CAPTURE_JSON_INVALID", error);
        }
    }

    private static <T> T required(T value, String field) {
        if (value == null) throw new IllegalStateException("J4_CONTEXT_DATABASE_VALUE_MISSING:" + field);
        return value;
    }

    private record CaptureRow(
            UUID captureId,
            UUID workspaceId,
            String startUrl,
            String environmentLabel,
            String allowedOrigin,
            int timeboxMinutes,
            String requestedBy,
            UUID charterArtifactId,
            UUID charterEvidenceId,
            UUID environmentArtifactId,
            UUID environmentEvidenceId,
            Instant createdAt,
            Instant completedAt,
            String charterType,
            String charterHash,
            String environmentType,
            String environmentHash,
            String charterEvidenceKind,
            String charterIntegrity,
            String charterEvidenceHash,
            String environmentEvidenceKind,
            String environmentIntegrity,
            String environmentEvidenceHash
    ) {
    }
}
