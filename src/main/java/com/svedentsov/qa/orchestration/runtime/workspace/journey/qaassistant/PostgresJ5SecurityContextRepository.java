package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.ArtifactCoordinates;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.CaptureView;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.CreateCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.InputMode;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.SourceView;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.StoredSource;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.J5SecurityContextProfileCatalog.ProfileView;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.CODE_ARTIFACT_TYPE;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.ENVIRONMENT_ARTIFACT_TYPE;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.OPENAPI_ARTIFACT_TYPE;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J5SecurityContextContracts.POLICY_ARTIFACT_TYPE;

/** Reads a capture only through all four artifact, execution receipt and evidence links. */
@Component
public final class PostgresJ5SecurityContextRepository implements J5SecurityContextRepository {

    private final DatabaseClient database;

    public PostgresJ5SecurityContextRepository(DatabaseClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    @Override
    public Mono<CaptureView> create(CreateCommand command) {
        CreateCommand value = Objects.requireNonNull(command, "command");
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                SELECT capture_id
                FROM create_agent_j5_security_context_capture(
                    :captureId, :runId,
                    :openStepId, :openTaskId, :openArtifactId, :openReceiptId, :openEvidenceId,
                    :codeStepId, :codeTaskId, :codeArtifactId, :codeReceiptId, :codeEvidenceId,
                    :policyStepId, :policyTaskId, :policyArtifactId, :policyReceiptId, :policyEvidenceId,
                    :environmentStepId, :environmentTaskId, :environmentArtifactId,
                    :environmentReceiptId, :environmentEvidenceId,
                    :workspaceId, :tenantId, :projectId, :sessionId,
                    :profileId, :profileLabel, :profileInlineAllowed,
                    :inputMode, :sourceId, :sourceLabel,
                    :openPayload, :openHash, :codePayload, :codeHash,
                    :policyPayload, :policyHash, :environmentPayload, :environmentHash,
                    :requestedBy, :idempotencyKey
                )
                """)
                .bind("captureId", value.captureId())
                .bind("runId", value.runId());
        statement = bind(statement, "open", value.openApi());
        statement = bind(statement, "code", value.code());
        statement = bind(statement, "policy", value.policy());
        statement = bind(statement, "environment", value.environment());
        statement = statement
                .bind("workspaceId", value.scope().workspaceId())
                .bind("tenantId", value.scope().tenantId())
                .bind("projectId", value.scope().projectId())
                .bind("sessionId", value.scope().sessionId())
                .bind("profileId", value.profileId())
                .bind("profileLabel", value.profileLabel())
                .bind("profileInlineAllowed", value.profileInlineInputAllowed())
                .bind("inputMode", value.mode().name())
                .bind("sourceLabel", value.source().sourceLabel())
                .bind("openPayload", value.source().openApiPayload())
                .bind("openHash", value.source().openApiHash())
                .bind("codePayload", value.source().codePayload())
                .bind("codeHash", value.source().codeHash())
                .bind("policyPayload", value.source().accessPolicyPayload())
                .bind("policyHash", value.source().accessPolicyHash())
                .bind("environmentPayload", value.environmentPayload())
                .bind("environmentHash", value.environmentHash())
                .bind("requestedBy", value.requestedBy())
                .bind("idempotencyKey", value.idempotencyKey());
        statement = value.sourceId() == null
                ? statement.bindNull("sourceId", UUID.class)
                : statement.bind("sourceId", value.sourceId());
        return statement.map((row, metadata) -> required(
                        row.get("capture_id", UUID.class), "capture_id"))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J5_CONTEXT_CAPTURE_NOT_CREATED")))
                .flatMap(captureId -> find(value.scope(), captureId));
    }

    @Override
    public Mono<CaptureView> find(AssistantScope scope, UUID captureId) {
        AssistantScope exact = Objects.requireNonNull(scope, "scope");
        return database.sql("""
                SELECT capture.capture_id, capture.workspace_id, capture.profile_id,
                       capture.profile_label, capture.profile_inline_allowed,
                       capture.input_mode, capture.source_capture_id, capture.source_label,
                       capture.requested_by, capture.created_at, capture.completed_at,
                       capture.openapi_artifact_id, capture.openapi_evidence_id,
                       capture.code_artifact_id, capture.code_evidence_id,
                       capture.policy_artifact_id, capture.policy_evidence_id,
                       capture.environment_artifact_id, capture.environment_evidence_id,
                       open_artifact.artifact_type AS open_type,
                       code_artifact.artifact_type AS code_type,
                       policy_artifact.artifact_type AS policy_type,
                       environment_artifact.artifact_type AS environment_type
                FROM agent_j5_security_context_captures capture
                JOIN agent_task_workspace_execution_artifacts open_artifact
                  ON open_artifact.artifact_id = capture.openapi_artifact_id
                JOIN agent_task_workspace_execution_artifacts code_artifact
                  ON code_artifact.artifact_id = capture.code_artifact_id
                JOIN agent_task_workspace_execution_artifacts policy_artifact
                  ON policy_artifact.artifact_id = capture.policy_artifact_id
                JOIN agent_task_workspace_execution_artifacts environment_artifact
                  ON environment_artifact.artifact_id = capture.environment_artifact_id
                WHERE capture.capture_id = :captureId
                  AND capture.workspace_id = :workspaceId
                  AND capture.tenant_id = :tenantId
                  AND capture.project_id = :projectId
                  AND capture.session_id = :sessionId
                  AND verified_j5_context_artifact(
                        capture, open_artifact, capture.openapi_receipt_id,
                        capture.openapi_evidence_id, 'qa.context.openapi-snapshot')
                  AND verified_j5_context_artifact(
                        capture, code_artifact, capture.code_receipt_id,
                        capture.code_evidence_id, 'qa.context.code-snapshot')
                  AND verified_j5_context_artifact(
                        capture, policy_artifact, capture.policy_receipt_id,
                        capture.policy_evidence_id, 'qa.context.access-policy')
                  AND verified_j5_context_artifact(
                        capture, environment_artifact, capture.environment_receipt_id,
                        capture.environment_evidence_id, 'qa.context.allowed-environment')
                """)
                .bind("captureId", Objects.requireNonNull(captureId, "captureId"))
                .bind("workspaceId", exact.workspaceId())
                .bind("tenantId", exact.tenantId())
                .bind("projectId", exact.projectId())
                .bind("sessionId", exact.sessionId())
                .map((row, metadata) -> view(new CaptureRow(
                        required(row.get("capture_id", UUID.class), "capture_id"),
                        required(row.get("workspace_id", UUID.class), "workspace_id"),
                        required(row.get("profile_id", String.class), "profile_id"),
                        required(row.get("profile_label", String.class), "profile_label"),
                        Boolean.TRUE.equals(row.get("profile_inline_allowed", Boolean.class)),
                        required(row.get("input_mode", String.class), "input_mode"),
                        row.get("source_capture_id", UUID.class),
                        required(row.get("source_label", String.class), "source_label"),
                        required(row.get("requested_by", String.class), "requested_by"),
                        required(row.get("created_at", Instant.class), "created_at"),
                        required(row.get("completed_at", Instant.class), "completed_at"),
                        required(row.get("openapi_artifact_id", UUID.class), "openapi_artifact_id"),
                        required(row.get("openapi_evidence_id", UUID.class), "openapi_evidence_id"),
                        required(row.get("code_artifact_id", UUID.class), "code_artifact_id"),
                        required(row.get("code_evidence_id", UUID.class), "code_evidence_id"),
                        required(row.get("policy_artifact_id", UUID.class), "policy_artifact_id"),
                        required(row.get("policy_evidence_id", UUID.class), "policy_evidence_id"),
                        required(row.get("environment_artifact_id", UUID.class), "environment_artifact_id"),
                        required(row.get("environment_evidence_id", UUID.class), "environment_evidence_id"),
                        required(row.get("open_type", String.class), "open_type"),
                        required(row.get("code_type", String.class), "code_type"),
                        required(row.get("policy_type", String.class), "policy_type"),
                        required(row.get("environment_type", String.class), "environment_type"))))
                .one()
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "J5_CONTEXT_CAPTURE_NOT_FOUND_OR_UNVERIFIED")));
    }

    @Override
    public Flux<SourceView> sources(AssistantScope scope) {
        AssistantScope exact = Objects.requireNonNull(scope, "scope");
        return database.sql("""
                SELECT capture.capture_id, capture.source_label,
                       (open_artifact.payload_json::jsonb->>'observedAt')::timestamptz AS observed_at
                FROM agent_j5_security_context_captures capture
                JOIN agent_task_workspace_execution_artifacts open_artifact
                  ON open_artifact.artifact_id = capture.openapi_artifact_id
                JOIN agent_task_workspace_execution_artifacts code_artifact
                  ON code_artifact.artifact_id = capture.code_artifact_id
                JOIN agent_task_workspace_execution_artifacts policy_artifact
                  ON policy_artifact.artifact_id = capture.policy_artifact_id
                WHERE capture.workspace_id = :workspaceId
                  AND capture.tenant_id = :tenantId
                  AND capture.project_id = :projectId
                  AND capture.session_id = :sessionId
                  AND verified_j5_context_artifact(
                        capture, open_artifact, capture.openapi_receipt_id,
                        capture.openapi_evidence_id, 'qa.context.openapi-snapshot')
                  AND verified_j5_context_artifact(
                        capture, code_artifact, capture.code_receipt_id,
                        capture.code_evidence_id, 'qa.context.code-snapshot')
                  AND verified_j5_context_artifact(
                        capture, policy_artifact, capture.policy_receipt_id,
                        capture.policy_evidence_id, 'qa.context.access-policy')
                ORDER BY capture.completed_at DESC, capture.capture_id
                LIMIT 100
                """)
                .bind("workspaceId", exact.workspaceId())
                .bind("tenantId", exact.tenantId())
                .bind("projectId", exact.projectId())
                .bind("sessionId", exact.sessionId())
                .map((row, metadata) -> new SourceView(
                        required(row.get("capture_id", UUID.class), "capture_id"),
                        required(row.get("source_label", String.class), "source_label"),
                        required(row.get("observed_at", Instant.class), "observed_at")))
                .all();
    }

    @Override
    public Mono<StoredSource> source(AssistantScope scope, UUID sourceId) {
        AssistantScope exact = Objects.requireNonNull(scope, "scope");
        return database.sql("""
                SELECT capture.capture_id, capture.source_label,
                       open_artifact.payload_json AS open_payload,
                       code_artifact.payload_json AS code_payload,
                       policy_artifact.payload_json AS policy_payload,
                       (open_artifact.payload_json::jsonb->>'observedAt')::timestamptz AS observed_at
                FROM agent_j5_security_context_captures capture
                JOIN agent_task_workspace_execution_artifacts open_artifact
                  ON open_artifact.artifact_id = capture.openapi_artifact_id
                JOIN agent_task_workspace_execution_artifacts code_artifact
                  ON code_artifact.artifact_id = capture.code_artifact_id
                JOIN agent_task_workspace_execution_artifacts policy_artifact
                  ON policy_artifact.artifact_id = capture.policy_artifact_id
                WHERE capture.capture_id = :sourceId
                  AND capture.workspace_id = :workspaceId
                  AND capture.tenant_id = :tenantId
                  AND capture.project_id = :projectId
                  AND capture.session_id = :sessionId
                  AND (open_artifact.payload_json::jsonb->>'observedAt') =
                      (code_artifact.payload_json::jsonb->>'observedAt')
                  AND (open_artifact.payload_json::jsonb->>'observedAt') =
                      (policy_artifact.payload_json::jsonb->>'observedAt')
                  AND verified_j5_context_artifact(
                        capture, open_artifact, capture.openapi_receipt_id,
                        capture.openapi_evidence_id, 'qa.context.openapi-snapshot')
                  AND verified_j5_context_artifact(
                        capture, code_artifact, capture.code_receipt_id,
                        capture.code_evidence_id, 'qa.context.code-snapshot')
                  AND verified_j5_context_artifact(
                        capture, policy_artifact, capture.policy_receipt_id,
                        capture.policy_evidence_id, 'qa.context.access-policy')
                """)
                .bind("sourceId", Objects.requireNonNull(sourceId, "sourceId"))
                .bind("workspaceId", exact.workspaceId())
                .bind("tenantId", exact.tenantId())
                .bind("projectId", exact.projectId())
                .bind("sessionId", exact.sessionId())
                .map((row, metadata) -> new StoredSource(
                        required(row.get("capture_id", UUID.class), "capture_id"),
                        required(row.get("source_label", String.class), "source_label"),
                        required(row.get("open_payload", String.class), "open_payload"),
                        required(row.get("code_payload", String.class), "code_payload"),
                        required(row.get("policy_payload", String.class), "policy_payload"),
                        required(row.get("observed_at", Instant.class), "observed_at")))
                .one();
    }

    private DatabaseClient.GenericExecuteSpec bind(
            DatabaseClient.GenericExecuteSpec statement,
            String prefix,
            ArtifactCoordinates coordinates
    ) {
        return statement
                .bind(prefix + "StepId", coordinates.stepId())
                .bind(prefix + "TaskId", coordinates.taskId())
                .bind(prefix + "ArtifactId", coordinates.artifactId())
                .bind(prefix + "ReceiptId", coordinates.receiptId())
                .bind(prefix + "EvidenceId", coordinates.evidenceId());
    }

    private CaptureView view(CaptureRow row) {
        if (!OPENAPI_ARTIFACT_TYPE.equals(row.openType())
                || !CODE_ARTIFACT_TYPE.equals(row.codeType())
                || !POLICY_ARTIFACT_TYPE.equals(row.policyType())
                || !ENVIRONMENT_ARTIFACT_TYPE.equals(row.environmentType())) {
            throw new SecurityException("J5_CONTEXT_ARTIFACT_TYPE_BINDING_INVALID");
        }
        return new CaptureView(
                row.captureId(), row.workspaceId(), "SUCCEEDED",
                new ProfileView(row.profileId(), row.profileLabel(), row.profileInlineAllowed()),
                InputMode.valueOf(row.inputMode()), row.sourceId(), row.sourceLabel(),
                row.requestedBy(),
                List.of(
                        claim(ContextKind.OPENAPI_SNAPSHOT,
                                row.openArtifactId(), row.openEvidenceId()),
                        claim(ContextKind.CODE_SNAPSHOT,
                                row.codeArtifactId(), row.codeEvidenceId()),
                        claim(ContextKind.ACCESS_POLICY,
                                row.policyArtifactId(), row.policyEvidenceId()),
                        claim(ContextKind.ALLOWED_ENVIRONMENT,
                                row.environmentArtifactId(), row.environmentEvidenceId())),
                row.createdAt(), row.completedAt());
    }

    private ContextClaim claim(ContextKind kind, UUID artifactId, UUID evidenceId) {
        return new ContextClaim(kind, artifactId.toString(), evidenceId.toString(), 1);
    }

    private static <T> T required(T value, String field) {
        if (value == null) {
            throw new IllegalStateException("J5_CONTEXT_DATABASE_VALUE_MISSING:" + field);
        }
        return value;
    }

    private record CaptureRow(
            UUID captureId,
            UUID workspaceId,
            String profileId,
            String profileLabel,
            boolean profileInlineAllowed,
            String inputMode,
            UUID sourceId,
            String sourceLabel,
            String requestedBy,
            Instant createdAt,
            Instant completedAt,
            UUID openArtifactId,
            UUID openEvidenceId,
            UUID codeArtifactId,
            UUID codeEvidenceId,
            UUID policyArtifactId,
            UUID policyEvidenceId,
            UUID environmentArtifactId,
            UUID environmentEvidenceId,
            String openType,
            String codeType,
            String policyType,
            String environmentType
    ) { }
}
