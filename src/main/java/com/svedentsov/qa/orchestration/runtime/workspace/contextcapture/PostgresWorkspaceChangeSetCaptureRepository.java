package com.svedentsov.qa.orchestration.runtime.workspace.contextcapture;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextKind;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.contextcapture.WorkspaceChangeSetCaptureContracts.*;

@Component
public final class PostgresWorkspaceChangeSetCaptureRepository
        implements WorkspaceChangeSetCaptureRepository {

    private static final Set<String> CHANGE_SET_FIELDS = Set.of(
            "schemaVersion", "repositoryId", "baseRef", "baseCommit",
            "headRef", "headCommit", "observedAt", "evidenceHash");
    private static final Set<String> FAILURE_FIELDS = Set.of("schemaVersion", "failureCode");

    private final DatabaseClient databaseClient;
    private final ObjectMapper objectMapper;

    public PostgresWorkspaceChangeSetCaptureRepository(
            DatabaseClient databaseClient,
            ObjectMapper objectMapper
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper").copy()
                .findAndRegisterModules();
    }

    @Override
    public Mono<StartResult> start(StartCommand command) {
        StartCommand value = Objects.requireNonNull(command, "command");
        AssistantScope scope = value.scope();
        return databaseClient.sql("""
                        SELECT capture_id, run_id, step_id, task_id, created_new
                        FROM start_agent_task_workspace_change_set_capture(
                            :captureId, :runId, :stepId, :taskId, :workspaceId,
                            :tenantId, :projectId, :sessionId, :baseRef, :headRef,
                            :requestedBy, :idempotencyKey)
                        """)
                .bind("captureId", value.captureId())
                .bind("runId", value.runId())
                .bind("stepId", value.stepId())
                .bind("taskId", value.taskId())
                .bind("workspaceId", scope.workspaceId())
                .bind("tenantId", scope.tenantId())
                .bind("projectId", scope.projectId())
                .bind("sessionId", scope.sessionId())
                .bind("baseRef", value.baseRef())
                .bind("headRef", value.headRef())
                .bind("requestedBy", value.requestedBy())
                .bind("idempotencyKey", value.idempotencyKey())
                .map((row, metadata) -> new StartResult(
                        row.get("capture_id", UUID.class),
                        row.get("run_id", UUID.class),
                        row.get("step_id", UUID.class),
                        row.get("task_id", UUID.class),
                        Boolean.TRUE.equals(row.get("created_new", Boolean.class))))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "CONTEXT_CAPTURE_START_RETURNED_NO_ROW")));
    }

    @Override
    public Mono<CaptureView> find(AssistantScope scope, UUID captureId) {
        AssistantScope exactScope = Objects.requireNonNull(scope, "scope");
        UUID exactCaptureId = Objects.requireNonNull(captureId, "captureId");
        return databaseClient.sql("""
                        SELECT capture.capture_id, capture.workspace_id, capture.repository_id,
                               capture.base_ref, capture.head_ref, capture.requested_by,
                               capture.request_hash, capture.created_at,
                               task.status AS task_status, task.blocked_reason,
                               receipt.outcome AS receipt_outcome,
                               receipt.verified_at AS completed_at,
                               artifact.artifact_id, artifact.artifact_type,
                               artifact.content_hash AS artifact_hash,
                               artifact.payload_json AS artifact_payload,
                               evidence.id AS evidence_id,
                               evidence.content_hash AS evidence_hash,
                               evidence.integrity AS evidence_integrity,
                               evidence.evidence_kind
                        FROM agent_task_workspace_change_set_captures capture
                        JOIN agent_task_workspace_runs run
                          ON run.id = capture.run_id
                         AND run.execution_kind = 'CONTEXT_CAPTURE'
                        JOIN agent_runtime_tasks task ON task.id = capture.task_id
                        LEFT JOIN agent_task_workspace_step_receipts receipt
                          ON receipt.run_id = capture.run_id
                         AND receipt.step_id = capture.step_id
                         AND receipt.task_id = capture.task_id
                        LEFT JOIN agent_task_workspace_execution_artifacts artifact
                          ON artifact.artifact_id =
                             ((receipt.artifacts_json::JSONB->0)->>'artifactId')::UUID
                         AND artifact.run_id = capture.run_id
                         AND artifact.step_id = capture.step_id
                         AND artifact.task_id = capture.task_id
                        LEFT JOIN agent_task_workspace_evidence_receipts evidence
                          ON evidence.execution_receipt_id = receipt.receipt_id
                         AND evidence.evidence_kind = 'CONTEXT'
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
                        required(row.get("repository_id", String.class), "repository_id"),
                        required(row.get("base_ref", String.class), "base_ref"),
                        required(row.get("head_ref", String.class), "head_ref"),
                        required(row.get("requested_by", String.class), "requested_by"),
                        required(row.get("request_hash", String.class), "request_hash"),
                        required(row.get("created_at", Instant.class), "created_at"),
                        required(row.get("task_status", String.class), "task_status"),
                        row.get("blocked_reason", String.class),
                        row.get("receipt_outcome", String.class),
                        row.get("completed_at", Instant.class),
                        row.get("artifact_id", UUID.class),
                        row.get("artifact_type", String.class),
                        row.get("artifact_hash", String.class),
                        row.get("artifact_payload", String.class),
                        row.get("evidence_id", UUID.class),
                        row.get("evidence_hash", String.class),
                        row.get("evidence_integrity", String.class),
                        row.get("evidence_kind", String.class))))
                .one()
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "QA_ASSISTANT_CHANGE_SET_CAPTURE_NOT_FOUND")));
    }

    @Override
    public Flux<UUID> findQueuedTaskIds(int limit) {
        if (limit < 1 || limit > 100) {
            return Flux.error(new IllegalArgumentException(
                    "Context capture recovery limit must be between 1 and 100"));
        }
        return databaseClient.sql("""
                        SELECT capture.task_id
                        FROM agent_task_workspace_change_set_captures capture
                        JOIN agent_task_workspace_runs run
                          ON run.id = capture.run_id
                         AND run.execution_kind = 'CONTEXT_CAPTURE'
                        JOIN agent_runtime_tasks task
                          ON task.id = capture.task_id
                         AND task.board_id = capture.board_id
                        WHERE task.status = 'QUEUED'
                          AND task.assigned_agent = 'workspace-context-capture'
                          AND task.capability_profile = 'TASK_WORKER'
                        ORDER BY capture.created_at, capture.capture_id
                        LIMIT :limit
                        """)
                .bind("limit", limit)
                .map((row, metadata) -> required(
                        row.get("task_id", UUID.class), "task_id"))
                .all();
    }

    @Override
    public Flux<UUID> recoverStaleTaskIds(int limit) {
        if (limit < 1 || limit > 100) {
            return Flux.error(new IllegalArgumentException(
                    "Context capture recovery limit must be between 1 and 100"));
        }
        return databaseClient.sql("""
                        SELECT task_id
                        FROM recover_stale_agent_task_workspace_change_set_captures(:limit)
                        """)
                .bind("limit", limit)
                .map((row, metadata) -> required(
                        row.get("task_id", UUID.class), "task_id"))
                .all();
    }

    private CaptureView view(CaptureRow row) {
        CaptureStatus status = status(row.taskStatus());
        if (status == CaptureStatus.SUCCEEDED) {
            return successful(row);
        }
        String failureCode = failureCode(row);
        return new CaptureView(
                row.captureId(), row.workspaceId(), status, row.repositoryId(),
                row.baseRef(), row.headRef(), row.requestedBy(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.ofNullable(failureCode), row.createdAt(),
                Optional.ofNullable(row.completedAt()));
    }

    private CaptureView successful(CaptureRow row) {
        if (!"SUCCEEDED".equals(row.receiptOutcome())
                || row.artifactId() == null || row.evidenceId() == null
                || !CHANGE_SET_ARTIFACT_TYPE.equals(row.artifactType())
                || !"VERIFIED".equals(row.evidenceIntegrity())
                || !"CONTEXT".equals(row.evidenceKind())
                || !Objects.equals(row.artifactHash(), row.evidenceContentHash())
                || row.completedAt() == null) {
            throw new IllegalStateException("CONTEXT_CAPTURE_SUCCESS_CHAIN_INCOMPLETE");
        }
        try {
            JsonNode payload = objectMapper.readTree(row.artifactPayload());
            if (payload == null || !payload.isObject() || !fields(payload).equals(CHANGE_SET_FIELDS)
                    || !"qa-context-change-set-v1".equals(text(payload, "schemaVersion"))
                    || !row.repositoryId().equals(text(payload, "repositoryId"))
                    || !row.baseRef().equals(text(payload, "baseRef"))
                    || !row.headRef().equals(text(payload, "headRef"))) {
                throw new IllegalStateException("CONTEXT_CAPTURE_ARTIFACT_REREAD_MISMATCH");
            }
            String baseCommit = text(payload, "baseCommit");
            String headCommit = text(payload, "headCommit");
            Instant observedAt = Instant.parse(text(payload, "observedAt"));
            String evidenceHash = text(payload, "evidenceHash");
            if (!WorkspaceChangeSetCaptureHashing.evidenceHash(
                    row.requestHash(), baseCommit, headCommit, observedAt).equals(evidenceHash)) {
                throw new IllegalStateException("CONTEXT_CAPTURE_EVIDENCE_HASH_MISMATCH");
            }
            ContextClaim claim = new ContextClaim(
                    ContextKind.CHANGE_SET,
                    row.artifactId().toString(),
                    row.evidenceId().toString(),
                    1);
            return new CaptureView(
                    row.captureId(), row.workspaceId(), CaptureStatus.SUCCEEDED,
                    row.repositoryId(), row.baseRef(), row.headRef(), row.requestedBy(),
                    Optional.of(baseCommit), Optional.of(headCommit), Optional.of(observedAt),
                    Optional.of(evidenceHash), Optional.of(claim), Optional.empty(),
                    row.createdAt(), Optional.of(row.completedAt()));
        } catch (RuntimeException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException("CONTEXT_CAPTURE_ARTIFACT_REREAD_FAILED", error);
        }
    }

    private String failureCode(CaptureRow row) {
        if (FAILURE_ARTIFACT_TYPE.equals(row.artifactType()) && row.artifactPayload() != null) {
            try {
                JsonNode payload = objectMapper.readTree(row.artifactPayload());
                if (payload != null && payload.isObject() && fields(payload).equals(FAILURE_FIELDS)
                        && "qa-context-capture-failure-v1".equals(text(payload, "schemaVersion"))) {
                    return text(payload, "failureCode");
                }
            } catch (Exception ignored) {
                // Fall through to the stable generic code; raw parser failures are never exposed.
            }
        }
        return row.blockedReason() == null || row.blockedReason().isBlank()
                ? null : row.blockedReason();
    }

    private CaptureStatus status(String taskStatus) {
        return switch (taskStatus) {
            case "QUEUED" -> CaptureStatus.QUEUED;
            case "CLAIMED", "RUNNING" -> CaptureStatus.RUNNING;
            case "SUCCEEDED" -> CaptureStatus.SUCCEEDED;
            case "CANCELLED" -> CaptureStatus.CANCELLED;
            case "TIMED_OUT" -> CaptureStatus.TIMED_OUT;
            case "SKIPPED" -> CaptureStatus.SKIPPED;
            case "FAILED", "BLOCKED" -> CaptureStatus.FAILED;
            default -> throw new IllegalStateException(
                    "CONTEXT_CAPTURE_TASK_STATUS_UNSUPPORTED:" + taskStatus);
        };
    }

    private Set<String> fields(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        Iterator<String> names = node.fieldNames();
        names.forEachRemaining(result::add);
        return result;
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.textValue().isBlank()) {
            throw new IllegalStateException("CONTEXT_CAPTURE_FIELD_MISSING:" + field);
        }
        return value.textValue();
    }

    private static <T> T required(T value, String field) {
        if (value == null) {
            throw new IllegalStateException("CONTEXT_CAPTURE_DATABASE_VALUE_MISSING:" + field);
        }
        return value;
    }

    private record CaptureRow(
            UUID captureId,
            UUID workspaceId,
            String repositoryId,
            String baseRef,
            String headRef,
            String requestedBy,
            String requestHash,
            Instant createdAt,
            String taskStatus,
            String blockedReason,
            String receiptOutcome,
            Instant completedAt,
            UUID artifactId,
            String artifactType,
            String artifactHash,
            String artifactPayload,
            UUID evidenceId,
            String evidenceContentHash,
            String evidenceIntegrity,
            String evidenceKind
    ) {
    }
}
