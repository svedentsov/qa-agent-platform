package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J6TestDataContextContracts.CaptureView;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J6TestDataContextContracts.CreateCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.TestDataStrategy;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J6TestDataContextContracts.DATA_SCHEMA_ARTIFACT_TYPE;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J6TestDataContextContracts.ENVIRONMENT_ARTIFACT_TYPE;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J6TestDataContextContracts.PRIVACY_POLICY_ARTIFACT_TYPE;

/** PostgreSQL-транзакция создаёт контексты, квитанции и доказательства как одно целое. */
@Component
public final class PostgresJ6TestDataContextRepository implements J6TestDataContextRepository {

    private final DatabaseClient database;
    private final ObjectMapper mapper;

    public PostgresJ6TestDataContextRepository(DatabaseClient database, ObjectMapper mapper) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    @Override
    public Mono<CaptureView> create(CreateCommand command) {
        CreateCommand value = Objects.requireNonNull(command, "command");
        return database.sql("""
                        SELECT capture_id
                        FROM create_agent_j6_test_data_context_capture(
                            :captureId, :runId,
                            :schemaStepId, :schemaTaskId, :schemaArtifactId,
                            :schemaReceiptId, :schemaEvidenceId,
                            :policyStepId, :policyTaskId, :policyArtifactId,
                            :policyReceiptId, :policyEvidenceId,
                            :environmentStepId, :environmentTaskId, :environmentArtifactId,
                            :environmentReceiptId, :environmentEvidenceId,
                            :workspaceId, :tenantId, :projectId, :sessionId,
                            :purpose, :strategy, :requestedRows, :retentionSeconds,
                            CAST(:fields AS JSONB), :testId,
                            :environmentId, :environmentLabel,
                            :maximumRows, :maximumRetentionSeconds, :policyValiditySeconds,
                            :requestedBy, :idempotencyKey
                        )
                        """)
                .bind("captureId", value.captureId())
                .bind("runId", value.runId())
                .bind("schemaStepId", value.schemaStepId())
                .bind("schemaTaskId", value.schemaTaskId())
                .bind("schemaArtifactId", value.schemaArtifactId())
                .bind("schemaReceiptId", value.schemaReceiptId())
                .bind("schemaEvidenceId", value.schemaEvidenceId())
                .bind("policyStepId", value.policyStepId())
                .bind("policyTaskId", value.policyTaskId())
                .bind("policyArtifactId", value.policyArtifactId())
                .bind("policyReceiptId", value.policyReceiptId())
                .bind("policyEvidenceId", value.policyEvidenceId())
                .bind("environmentStepId", value.environmentStepId())
                .bind("environmentTaskId", value.environmentTaskId())
                .bind("environmentArtifactId", value.environmentArtifactId())
                .bind("environmentReceiptId", value.environmentReceiptId())
                .bind("environmentEvidenceId", value.environmentEvidenceId())
                .bind("workspaceId", value.scope().workspaceId())
                .bind("tenantId", value.scope().tenantId())
                .bind("projectId", value.scope().projectId())
                .bind("sessionId", value.scope().sessionId())
                .bind("purpose", value.purpose())
                .bind("strategy", value.strategy().name())
                .bind("requestedRows", value.requestedRows())
                .bind("retentionSeconds", value.retentionSeconds())
                .bind("fields", json(value.fields()))
                .bind("testId", value.testId())
                .bind("environmentId", value.environmentId())
                .bind("environmentLabel", value.environmentLabel())
                .bind("maximumRows", value.maximumRows())
                .bind("maximumRetentionSeconds", value.maximumRetentionSeconds())
                .bind("policyValiditySeconds", value.policyValiditySeconds())
                .bind("requestedBy", value.requestedBy())
                .bind("idempotencyKey", value.idempotencyKey())
                .map((row, metadata) -> required(
                        row.get("capture_id", UUID.class), "capture_id"))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J6_CONTEXT_CAPTURE_NOT_CREATED")))
                .flatMap(captureId -> find(value.scope(), captureId));
    }

    @Override
    public Mono<CaptureView> find(AssistantScope scope, UUID captureId) {
        AssistantScope exactScope = Objects.requireNonNull(scope, "scope");
        UUID exactCaptureId = Objects.requireNonNull(captureId, "captureId");
        return database.sql("""
                        SELECT capture.capture_id, capture.workspace_id, capture.purpose,
                               capture.strategy, capture.requested_rows,
                               capture.retention_seconds, capture.test_id,
                               capture.environment_label, capture.requested_by,
                               capture.schema_artifact_id, capture.schema_evidence_id,
                               capture.policy_artifact_id, capture.policy_evidence_id,
                               capture.environment_artifact_id, capture.environment_evidence_id,
                               capture.created_at, capture.completed_at,
                               schema_artifact.artifact_type AS schema_type,
                               schema_artifact.content_hash AS schema_hash,
                               policy_artifact.artifact_type AS policy_type,
                               policy_artifact.content_hash AS policy_hash,
                               environment_artifact.artifact_type AS environment_type,
                               environment_artifact.content_hash AS environment_hash,
                               schema_evidence.content_hash AS schema_evidence_hash,
                               policy_evidence.content_hash AS policy_evidence_hash,
                               environment_evidence.content_hash AS environment_evidence_hash
                        FROM agent_j6_test_data_context_captures capture
                        JOIN agent_task_workspace_execution_artifacts schema_artifact
                          ON schema_artifact.artifact_id = capture.schema_artifact_id
                         AND schema_artifact.workspace_id = capture.workspace_id
                         AND schema_artifact.board_id = capture.board_id
                         AND schema_artifact.tenant_id = capture.tenant_id
                         AND schema_artifact.project_id = capture.project_id
                         AND schema_artifact.session_id = capture.session_id
                        JOIN agent_task_workspace_step_receipts schema_receipt
                          ON schema_receipt.receipt_id = capture.schema_receipt_id
                         AND schema_receipt.run_id = schema_artifact.run_id
                         AND schema_receipt.step_id = schema_artifact.step_id
                         AND schema_receipt.task_id = schema_artifact.task_id
                         AND schema_receipt.board_id = capture.board_id
                        JOIN agent_task_workspace_evidence_receipts schema_evidence
                          ON schema_evidence.id = capture.schema_evidence_id
                         AND schema_evidence.execution_receipt_id = schema_receipt.receipt_id
                         AND schema_evidence.workspace_id = capture.workspace_id
                         AND schema_evidence.run_id = schema_receipt.run_id
                         AND schema_evidence.step_id = schema_receipt.step_id
                         AND schema_evidence.task_id = schema_receipt.task_id
                         AND schema_evidence.content_hash = schema_artifact.content_hash
                         AND schema_evidence.source_receipt_digest = schema_receipt.receipt_digest
                         AND schema_evidence.observed_at = schema_receipt.verified_at
                         AND schema_evidence.verified_at = schema_receipt.verified_at
                         AND schema_evidence.evidence_kind = 'CONTEXT'
                         AND schema_evidence.origin = 'EXECUTION_RECEIPT'
                         AND schema_evidence.integrity = 'VERIFIED'
                        JOIN agent_task_workspace_execution_artifacts policy_artifact
                          ON policy_artifact.artifact_id = capture.policy_artifact_id
                         AND policy_artifact.workspace_id = capture.workspace_id
                         AND policy_artifact.board_id = capture.board_id
                         AND policy_artifact.tenant_id = capture.tenant_id
                         AND policy_artifact.project_id = capture.project_id
                         AND policy_artifact.session_id = capture.session_id
                        JOIN agent_task_workspace_step_receipts policy_receipt
                          ON policy_receipt.receipt_id = capture.policy_receipt_id
                         AND policy_receipt.run_id = policy_artifact.run_id
                         AND policy_receipt.step_id = policy_artifact.step_id
                         AND policy_receipt.task_id = policy_artifact.task_id
                         AND policy_receipt.board_id = capture.board_id
                        JOIN agent_task_workspace_evidence_receipts policy_evidence
                          ON policy_evidence.id = capture.policy_evidence_id
                         AND policy_evidence.execution_receipt_id = policy_receipt.receipt_id
                         AND policy_evidence.workspace_id = capture.workspace_id
                         AND policy_evidence.run_id = policy_receipt.run_id
                         AND policy_evidence.step_id = policy_receipt.step_id
                         AND policy_evidence.task_id = policy_receipt.task_id
                         AND policy_evidence.content_hash = policy_artifact.content_hash
                         AND policy_evidence.source_receipt_digest = policy_receipt.receipt_digest
                         AND policy_evidence.observed_at = policy_receipt.verified_at
                         AND policy_evidence.verified_at = policy_receipt.verified_at
                         AND policy_evidence.evidence_kind = 'CONTEXT'
                         AND policy_evidence.origin = 'EXECUTION_RECEIPT'
                         AND policy_evidence.integrity = 'VERIFIED'
                        JOIN agent_task_workspace_execution_artifacts environment_artifact
                          ON environment_artifact.artifact_id = capture.environment_artifact_id
                         AND environment_artifact.workspace_id = capture.workspace_id
                         AND environment_artifact.board_id = capture.board_id
                         AND environment_artifact.tenant_id = capture.tenant_id
                         AND environment_artifact.project_id = capture.project_id
                         AND environment_artifact.session_id = capture.session_id
                        JOIN agent_task_workspace_step_receipts environment_receipt
                          ON environment_receipt.receipt_id = capture.environment_receipt_id
                         AND environment_receipt.run_id = environment_artifact.run_id
                         AND environment_receipt.step_id = environment_artifact.step_id
                         AND environment_receipt.task_id = environment_artifact.task_id
                         AND environment_receipt.board_id = capture.board_id
                        JOIN agent_task_workspace_evidence_receipts environment_evidence
                          ON environment_evidence.id = capture.environment_evidence_id
                         AND environment_evidence.execution_receipt_id = environment_receipt.receipt_id
                         AND environment_evidence.workspace_id = capture.workspace_id
                         AND environment_evidence.run_id = environment_receipt.run_id
                         AND environment_evidence.step_id = environment_receipt.step_id
                         AND environment_evidence.task_id = environment_receipt.task_id
                         AND environment_evidence.content_hash = environment_artifact.content_hash
                         AND environment_evidence.source_receipt_digest = environment_receipt.receipt_digest
                         AND environment_evidence.observed_at = environment_receipt.verified_at
                         AND environment_evidence.verified_at = environment_receipt.verified_at
                         AND environment_evidence.evidence_kind = 'CONTEXT'
                         AND environment_evidence.origin = 'EXECUTION_RECEIPT'
                         AND environment_evidence.integrity = 'VERIFIED'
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
                        required(row.get("purpose", String.class), "purpose"),
                        required(row.get("strategy", String.class), "strategy"),
                        integer(row.get("requested_rows"), "requested_rows"),
                        number(row.get("retention_seconds"), "retention_seconds"),
                        required(row.get("test_id", String.class), "test_id"),
                        required(row.get("environment_label", String.class), "environment_label"),
                        required(row.get("requested_by", String.class), "requested_by"),
                        required(row.get("schema_artifact_id", UUID.class), "schema_artifact_id"),
                        required(row.get("schema_evidence_id", UUID.class), "schema_evidence_id"),
                        required(row.get("policy_artifact_id", UUID.class), "policy_artifact_id"),
                        required(row.get("policy_evidence_id", UUID.class), "policy_evidence_id"),
                        required(row.get("environment_artifact_id", UUID.class), "environment_artifact_id"),
                        required(row.get("environment_evidence_id", UUID.class), "environment_evidence_id"),
                        required(row.get("created_at", Instant.class), "created_at"),
                        required(row.get("completed_at", Instant.class), "completed_at"),
                        required(row.get("schema_type", String.class), "schema_type"),
                        required(row.get("schema_hash", String.class), "schema_hash"),
                        required(row.get("policy_type", String.class), "policy_type"),
                        required(row.get("policy_hash", String.class), "policy_hash"),
                        required(row.get("environment_type", String.class), "environment_type"),
                        required(row.get("environment_hash", String.class), "environment_hash"),
                        required(row.get("schema_evidence_hash", String.class), "schema_evidence_hash"),
                        required(row.get("policy_evidence_hash", String.class), "policy_evidence_hash"),
                        required(row.get("environment_evidence_hash", String.class), "environment_evidence_hash"))))
                .one()
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "J6_CONTEXT_CAPTURE_NOT_FOUND_OR_UNVERIFIED")));
    }

    private CaptureView view(CaptureRow row) {
        if (!DATA_SCHEMA_ARTIFACT_TYPE.equals(row.schemaType())
                || !PRIVACY_POLICY_ARTIFACT_TYPE.equals(row.policyType())
                || !ENVIRONMENT_ARTIFACT_TYPE.equals(row.environmentType())
                || !row.schemaHash().equals(row.schemaEvidenceHash())
                || !row.policyHash().equals(row.policyEvidenceHash())
                || !row.environmentHash().equals(row.environmentEvidenceHash())) {
            throw new IllegalStateException("J6_CONTEXT_CAPTURE_EVIDENCE_CHAIN_INVALID");
        }
        return new CaptureView(
                row.captureId(), row.workspaceId(), "SUCCEEDED", row.purpose(),
                TestDataStrategy.valueOf(row.strategy()), row.requestedRows(),
                row.retentionSeconds(), row.testId(), row.environmentLabel(), row.requestedBy(),
                List.of(
                        new ContextClaim(ContextKind.DATA_SCHEMA,
                                row.schemaArtifactId().toString(), row.schemaEvidenceId().toString(), 1),
                        new ContextClaim(ContextKind.PRIVACY_POLICY,
                                row.policyArtifactId().toString(), row.policyEvidenceId().toString(), 1),
                        new ContextClaim(ContextKind.ALLOWED_ENVIRONMENT,
                                row.environmentArtifactId().toString(), row.environmentEvidenceId().toString(), 1)),
                row.createdAt(), row.completedAt());
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception error) {
            throw new IllegalArgumentException("J6_CONTEXT_JSON_INVALID", error);
        }
    }

    private static long number(Object value, String field) {
        if (value instanceof Number number) return number.longValue();
        throw new IllegalStateException("J6_CONTEXT_DATABASE_VALUE_MISSING:" + field);
    }

    private static int integer(Object value, String field) {
        long result = number(value, field);
        if (result < Integer.MIN_VALUE || result > Integer.MAX_VALUE) {
            throw new IllegalStateException("J6_CONTEXT_DATABASE_NUMBER_OVERFLOW:" + field);
        }
        return (int) result;
    }

    private static <T> T required(T value, String field) {
        if (value == null) {
            throw new IllegalStateException("J6_CONTEXT_DATABASE_VALUE_MISSING:" + field);
        }
        return value;
    }

    private record CaptureRow(
            UUID captureId,
            UUID workspaceId,
            String purpose,
            String strategy,
            int requestedRows,
            long retentionSeconds,
            String testId,
            String environmentLabel,
            String requestedBy,
            UUID schemaArtifactId,
            UUID schemaEvidenceId,
            UUID policyArtifactId,
            UUID policyEvidenceId,
            UUID environmentArtifactId,
            UUID environmentEvidenceId,
            Instant createdAt,
            Instant completedAt,
            String schemaType,
            String schemaHash,
            String policyType,
            String policyHash,
            String environmentType,
            String environmentHash,
            String schemaEvidenceHash,
            String policyEvidenceHash,
            String environmentEvidenceHash
    ) { }
}
