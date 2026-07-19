package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J1RequirementContextContracts.*;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextClaim;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextKind;

/** Читает только доказанную цепочку снимок → артефакт → серверная квитанция → подтверждение. */
@Component
public final class PostgresJ1RequirementContextRepository
        implements J1RequirementContextRepository {

    private final DatabaseClient database;
    private final J1RequirementContextCodec codec;

    public PostgresJ1RequirementContextRepository(
            DatabaseClient database,
            J1RequirementContextCodec codec
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.codec = Objects.requireNonNull(codec, "codec");
    }

    @Override
    public Flux<ApprovedRequirementOption> approvedRequirements(AssistantScope scope) {
        AssistantScope exactScope = Objects.requireNonNull(scope, "scope");
        return database.sql(approvedRequirementSql(""))
                .bind("projectId", exactScope.projectId())
                .map((row, metadata) -> approved(row))
                .all();
    }

    @Override
    public Mono<ApprovedRequirementOption> approvedRequirement(
            AssistantScope scope,
            UUID requirementId
    ) {
        AssistantScope exactScope = Objects.requireNonNull(scope, "scope");
        UUID exactRequirementId = Objects.requireNonNull(requirementId, "requirementId");
        return database.sql(approvedRequirementSql("AND requirement.id = :requirementId"))
                .bind("projectId", exactScope.projectId())
                .bind("requirementId", exactRequirementId)
                .map((row, metadata) -> approved(row))
                .one();
    }

    @Override
    public Mono<CaptureView> create(CreateCommand command) {
        CreateCommand value = Objects.requireNonNull(command, "command");
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                        SELECT capture_id, created_new
                        FROM create_agent_j1_requirement_context_capture(
                            :captureId, :runId, :stepId, :taskId,
                            :artifactId, :receiptId, :evidenceId,
                            :workspaceId, :tenantId, :projectId, :sessionId,
                            :sourceKind, :sourceRequirementId,
                            :payloadJson, :requestedBy, :idempotencyKey
                        )
                        """)
                .bind("captureId", value.captureId())
                .bind("runId", value.runId())
                .bind("stepId", value.stepId())
                .bind("taskId", value.taskId())
                .bind("artifactId", value.artifactId())
                .bind("receiptId", value.receiptId())
                .bind("evidenceId", value.evidenceId())
                .bind("workspaceId", value.scope().workspaceId())
                .bind("tenantId", value.scope().tenantId())
                .bind("projectId", value.scope().projectId())
                .bind("sessionId", value.scope().sessionId())
                .bind("sourceKind", value.sourceKind().name())
                .bind("payloadJson", value.payloadJson())
                .bind("requestedBy", value.requestedBy())
                .bind("idempotencyKey", value.idempotencyKey());
        spec = value.sourceRequirementId() == null
                ? spec.bindNull("sourceRequirementId", UUID.class)
                : spec.bind("sourceRequirementId", value.sourceRequirementId());
        return spec.map((row, metadata) -> new CreationRow(
                        required(row.get("capture_id", UUID.class), "capture_id"),
                        Boolean.TRUE.equals(row.get("created_new", Boolean.class))))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J1_REQUIREMENT_CAPTURE_NOT_CREATED")))
                .flatMap(created -> find(value.scope(), created.captureId(), created.createdNew()));
    }

    @Override
    public Mono<CaptureView> find(AssistantScope scope, UUID captureId) {
        return find(Objects.requireNonNull(scope, "scope"),
                Objects.requireNonNull(captureId, "captureId"), false);
    }

    private Mono<CaptureView> find(
            AssistantScope scope,
            UUID captureId,
            boolean createdNew
    ) {
        return database.sql("""
                        SELECT capture.capture_id, capture.workspace_id,
                               capture.source_kind, capture.source_requirement_id,
                               capture.requirement_id, capture.requested_by,
                               capture.artifact_id, capture.evidence_id,
                               capture.artifact_hash, capture.completed_at,
                               artifact.payload_json
                        FROM agent_j1_requirement_context_captures capture
                        JOIN agent_runtime_task_boards board
                          ON board.id = capture.board_id
                         AND board.tenant_id = capture.tenant_id
                         AND board.project_id = capture.project_id
                         AND board.session_id = capture.session_id
                         AND board.workspace_id = capture.workspace_id::TEXT
                        JOIN agent_task_workspace_runs run
                          ON run.id = capture.run_id
                         AND run.workspace_id = capture.workspace_id
                         AND run.board_id = capture.board_id
                         AND run.route_id = capture.capture_id
                         AND run.route_journey = 'CONTEXT_CAPTURE'
                         AND run.execution_kind = 'CONTEXT_CAPTURE'
                         AND run.tenant_id = capture.tenant_id
                         AND run.project_id = capture.project_id
                         AND run.session_id = capture.session_id
                         AND run.created_by = capture.requested_by
                         AND run.idempotency_key = 'j1-requirement:' || capture.request_hash
                        JOIN agent_task_workspace_run_steps step
                          ON step.id = capture.step_id
                         AND step.run_id = capture.run_id
                         AND step.queue_task_id = capture.task_id
                         AND step.step_key = 'J1_REQUIREMENT_SNAPSHOT_CONTEXT'
                         AND step.capability_id = 'qa.context.requirement-snapshot.capture'
                         AND step.capability_version = '1'
                         AND step.capability_type = 'TOOL_AGENT'
                         AND step.assigned_agent = 'postgres-j1-requirement-context'
                         AND step.capability_profile = 'TASK_WORKER'
                         AND step.input_hash = capture.request_hash
                        JOIN agent_runtime_tasks task
                          ON task.id = capture.task_id
                         AND task.board_id = capture.board_id
                         AND task.status = 'SUCCEEDED'
                         AND task.assigned_agent = 'postgres-j1-requirement-context'
                         AND task.capability_profile = 'TASK_WORKER'
                         AND task.claim_version = 1
                        JOIN agent_task_workspace_execution_artifacts artifact
                          ON artifact.artifact_id = capture.artifact_id
                         AND artifact.workspace_id = capture.workspace_id
                         AND artifact.board_id = capture.board_id
                         AND artifact.run_id = capture.run_id
                         AND artifact.step_id = capture.step_id
                         AND artifact.task_id = capture.task_id
                         AND artifact.tenant_id = capture.tenant_id
                         AND artifact.project_id = capture.project_id
                         AND artifact.session_id = capture.session_id
                         AND artifact.artifact_type = 'qa.context.requirement-snapshot'
                         AND artifact.content_hash = capture.artifact_hash
                         AND artifact.content_hash = encode(digest(
                              convert_to(artifact.payload_json, 'UTF8'), 'sha256'), 'hex')
                         AND artifact.content_size = octet_length(
                              convert_to(artifact.payload_json, 'UTF8'))
                        JOIN agent_task_workspace_step_receipts receipt
                          ON receipt.receipt_id = capture.receipt_id
                         AND receipt.run_id = capture.run_id
                         AND receipt.step_id = capture.step_id
                         AND receipt.task_id = capture.task_id
                         AND receipt.board_id = capture.board_id
                         AND receipt.worker_id = 'postgres-j1-requirement-context'
                         AND receipt.fencing_token = 1
                         AND receipt.capability_id = 'qa.context.requirement-snapshot.capture'
                         AND receipt.capability_version = '1'
                         AND receipt.input_hash = capture.request_hash
                         AND receipt.output_hash = capture.artifact_hash
                         AND receipt.outcome = 'SUCCEEDED'
                         AND receipt.exit_code = 0
                         AND receipt.verifier_id = 'postgres-j1-requirement-context-verifier-v1'
                         AND receipt.verification_evidence_hash = capture.artifact_hash
                         AND receipt.receipt_digest = encode(digest(
                              convert_to(receipt.receipt_json, 'UTF8'), 'sha256'), 'hex')
                         AND receipt.verified_at = capture.completed_at
                         AND receipt.artifacts_json::JSONB = jsonb_build_array(jsonb_build_object(
                              'artifactId', capture.artifact_id,
                              'artifactType', 'qa.context.requirement-snapshot',
                              'contentHash', capture.artifact_hash,
                              'size', artifact.content_size,
                              'verificationId', 'postgres-j1-requirement-context-v1'))
                        JOIN agent_task_workspace_evidence_receipts evidence
                          ON evidence.id = capture.evidence_id
                         AND evidence.workspace_id = capture.workspace_id
                         AND evidence.run_id = capture.run_id
                         AND evidence.step_id = capture.step_id
                         AND evidence.task_id = capture.task_id
                         AND evidence.execution_receipt_id = capture.receipt_id
                         AND evidence.worker_id = receipt.worker_id
                         AND evidence.fencing_token = receipt.fencing_token
                         AND evidence.evidence_kind = 'CONTEXT'
                         AND evidence.origin = 'EXECUTION_RECEIPT'
                         AND evidence.integrity = 'VERIFIED'
                         AND evidence.result_status = 'PASSED'
                         AND evidence.content_hash = capture.artifact_hash
                         AND evidence.source_receipt_digest = receipt.receipt_digest
                         AND evidence.observed_at = capture.completed_at
                         AND evidence.verified_at = capture.completed_at
                        WHERE capture.capture_id = :captureId
                          AND capture.workspace_id = :workspaceId
                          AND capture.tenant_id = :tenantId
                          AND capture.project_id = :projectId
                          AND capture.session_id = :sessionId
                          AND artifact.created_at <= capture.completed_at
                          AND capture.completed_at >= capture.created_at
                        """)
                .bind("captureId", captureId)
                .bind("workspaceId", scope.workspaceId())
                .bind("tenantId", scope.tenantId())
                .bind("projectId", scope.projectId())
                .bind("sessionId", scope.sessionId())
                .map((row, metadata) -> new CaptureRow(
                        required(row.get("capture_id", UUID.class), "capture_id"),
                        required(row.get("workspace_id", UUID.class), "workspace_id"),
                        required(row.get("source_kind", String.class), "source_kind"),
                        row.get("source_requirement_id", UUID.class),
                        required(row.get("requirement_id", UUID.class), "requirement_id"),
                        required(row.get("requested_by", String.class), "requested_by"),
                        required(row.get("artifact_id", UUID.class), "artifact_id"),
                        required(row.get("evidence_id", UUID.class), "evidence_id"),
                        required(row.get("artifact_hash", String.class), "artifact_hash"),
                        required(row.get("completed_at", Instant.class), "completed_at"),
                        required(row.get("payload_json", String.class), "payload_json")))
                .one()
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "J1_REQUIREMENT_CAPTURE_NOT_FOUND_OR_UNVERIFIED")))
                .map(row -> view(row, createdNew));
    }

    private CaptureView view(CaptureRow row, boolean createdNew) {
        J1RequirementContextCodec.CanonicalRequirement canonical =
                codec.decode(row.payloadJson(), row.artifactHash());
        if (!canonical.requirement().requirementId().equals(row.requirementId())) {
            throw new IllegalStateException("J1_REQUIREMENT_CAPTURE_REQUIREMENT_ID_MISMATCH");
        }
        SourceKind sourceKind = SourceKind.valueOf(row.sourceKind());
        return new CaptureView(
                row.captureId(), row.workspaceId(), sourceKind, row.sourceRequirementId(),
                canonical.requirement(), row.requestedBy(), row.artifactHash(),
                new ContextClaim(ContextKind.REQUIREMENT_SNAPSHOT,
                        row.artifactId().toString(), row.evidenceId().toString(), 1),
                row.completedAt(), createdNew);
    }

    private ApprovedRequirementOption approved(io.r2dbc.spi.Row row) {
        UUID requirementId = required(row.get("requirement_id", UUID.class), "requirement_id");
        String title = required(row.get("title", String.class), "title");
        String statement = required(row.get("statement", String.class), "statement");
        String sourceReference = optional(row.get("source_reference", String.class));
        J1RequirementContextCodec.ApprovedMetadata metadata = codec.approvedMetadata(
                row.get("metadata", String.class), requirementId, title, statement, sourceReference);
        return new ApprovedRequirementOption(
                requirementId, title, statement,
                required(row.get("requirement_type", String.class), "requirement_type"),
                required(row.get("priority", String.class), "priority"),
                optional(row.get("source_type", String.class)),
                sourceReference,
                required(row.get("approved_by", String.class), "approved_by"),
                required(row.get("approved_at", Instant.class), "approved_at"),
                row.get("updated_at", Instant.class),
                metadata.acceptanceCriteria(), metadata.businessRules(),
                metadata.openQuestions(), metadata.sourceReferences(),
                metadata.canUse(), metadata.unavailableReason());
    }

    private String approvedRequirementSql(String extraWhere) {
        return """
                SELECT requirement.id AS requirement_id,
                       BTRIM(requirement.title) AS title,
                       COALESCE(NULLIF(BTRIM(requirement.description), ''),
                                BTRIM(requirement.title)) AS statement,
                       requirement.type AS requirement_type,
                       requirement.priority,
                       COALESCE(requirement.source_type, '') AS source_type,
                       COALESCE(BTRIM(requirement.source_reference), '') AS source_reference,
                       requirement.metadata,
                       BTRIM(requirement.approved_by) AS approved_by,
                       requirement.approved_at,
                       requirement.updated_at
                FROM requirements requirement
                WHERE requirement.project_id = :projectId
                  AND requirement.status IN ('APPROVED', 'ACTIVE')
                  AND NULLIF(BTRIM(requirement.approved_by), '') IS NOT NULL
                  AND requirement.approved_at IS NOT NULL
                  AND NULLIF(BTRIM(requirement.title), '') IS NOT NULL
                  %s
                ORDER BY requirement.approved_at DESC, requirement.id
                """.formatted(extraWhere);
    }

    private static String optional(String value) {
        return value == null ? "" : value;
    }

    private static <T> T required(T value, String field) {
        if (value == null) {
            throw new IllegalStateException("J1_REQUIREMENT_DATABASE_VALUE_MISSING:" + field);
        }
        return value;
    }

    private record CreationRow(UUID captureId, boolean createdNew) {
    }

    private record CaptureRow(
            UUID captureId,
            UUID workspaceId,
            String sourceKind,
            UUID sourceRequirementId,
            UUID requirementId,
            String requestedBy,
            UUID artifactId,
            UUID evidenceId,
            String artifactHash,
            Instant completedAt,
            String payloadJson
    ) {
    }
}
