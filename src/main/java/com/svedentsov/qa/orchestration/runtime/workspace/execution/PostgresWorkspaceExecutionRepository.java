package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import io.r2dbc.spi.R2dbcException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Component
final class PostgresWorkspaceExecutionRepository implements WorkspaceExecutionRepository {

    private final DatabaseClient databaseClient;
    private final WorkspaceExecutionCodec codec;

    PostgresWorkspaceExecutionRepository(DatabaseClient databaseClient, com.fasterxml.jackson.databind.ObjectMapper mapper) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.codec = new WorkspaceExecutionCodec(mapper);
    }

    @Override
    public Mono<WorkspaceExecutionContracts.StartResult> start(
            WorkspaceExecutionContracts.StartCommand command,
            WorkspaceExecutionCodec.EncodedPayload plan
    ) {
        WorkspaceExecutionContracts.StartCommand value = Objects.requireNonNull(command, "command");
        WorkspaceExecutionCodec.EncodedPayload encoded = Objects.requireNonNull(plan, "plan");
        DatabaseClient.GenericExecuteSpec query = databaseClient.sql("""
                SELECT run_id, created_new, queued_task_ids
                FROM start_agent_task_workspace_run(
                    :runId, :workspaceId, :routeId, :routeJourney, :routeSchemaVersion,
                    :routeDefinitionId, :routeDefinitionVersion, :routeDefinitionHash,
                    :routeSnapshotHash, :runtimeModeId, :runtimeModeFingerprint,
                    :runtimeProfileHash, :idempotencyKey, :planHash, :planJson,
                    :tenantId, :projectId, :sessionId, :createdBy, :deadlineAt
                )
                """)
                .bind("runId", value.runId())
                .bind("workspaceId", value.workspaceId())
                .bind("routeId", value.plan().route().routeId())
                .bind("routeJourney", value.plan().route().journey().name())
                .bind("routeSchemaVersion", value.plan().route().schemaVersion())
                .bind("routeDefinitionId", value.plan().route().definitionId())
                .bind("routeDefinitionVersion", value.plan().route().definitionVersion())
                .bind("routeDefinitionHash", value.plan().route().definitionHash())
                .bind("routeSnapshotHash", value.plan().route().snapshotHash())
                .bind("runtimeModeId", value.plan().profile().runtimeModeId())
                .bind("runtimeModeFingerprint", value.plan().profile().runtimeModeFingerprint())
                .bind("runtimeProfileHash", value.plan().profile().profileHash())
                .bind("idempotencyKey", value.idempotencyKey())
                .bind("planHash", encoded.digest())
                .bind("planJson", encoded.json())
                .bind("tenantId", value.scope().tenantId())
                .bind("projectId", value.scope().projectId())
                .bind("sessionId", value.scope().sessionId())
                .bind("createdBy", value.createdBy());
        query = value.deadlineAt() == null
                ? query.bindNull("deadlineAt", Instant.class)
                : query.bind("deadlineAt", value.deadlineAt());
        return query.map((row, metadata) -> new WorkspaceExecutionContracts.StartResult(
                        row.get("run_id", UUID.class),
                        Boolean.TRUE.equals(row.get("created_new", Boolean.class)),
                        codec.uuidList(row.get("queued_task_ids"))))
                .one()
                .switchIfEmpty(Mono.error(unavailable("Workspace run start returned no durable row", null)))
                .onErrorMap(error -> mapStartFailure(error));
    }

    @Override
    public Mono<WorkspaceExecutionContracts.CompletionResult> complete(
            WorkspaceExecutionContracts.VerifiedReceipt verified,
            WorkspaceExecutionCodec.EncodedPayload encoded
    ) {
        Objects.requireNonNull(verified, "verified");
        WorkspaceExecutionCodec.EncodedPayload payload = Objects.requireNonNull(encoded, "encoded");
        return databaseClient.sql("""
                        SELECT receipt_id, accepted_new, step_status, opened_task_ids,
                               run_status, outbox_event_id
                        FROM complete_agent_task_workspace_step(:receiptDigest, :receiptJson)
                        """)
                .bind("receiptDigest", payload.digest())
                .bind("receiptJson", payload.json())
                .map((row, metadata) -> {
                    String runStatus = row.get("run_status", String.class);
                    return new WorkspaceExecutionContracts.CompletionResult(
                            row.get("receipt_id", UUID.class),
                            Boolean.TRUE.equals(row.get("accepted_new", Boolean.class)),
                            WorkspaceExecutionContracts.StepOutcome.valueOf(
                                    Objects.requireNonNull(row.get("step_status", String.class), "step_status")),
                            codec.uuidList(row.get("opened_task_ids")),
                            runStatus == null ? null : WorkspaceExecutionContracts.StepOutcome.valueOf(runStatus),
                            row.get("outbox_event_id", UUID.class)
                    );
                })
                .one()
                .switchIfEmpty(Mono.error(unavailable("Workspace receipt returned no durable row", null)))
                .onErrorMap(this::mapCompletionFailure);
    }

    @Override
    public Mono<WorkspaceExecutionContracts.CompletionResult> completeContextCapture(
            WorkspaceExecutionContracts.VerifiedReceipt verified,
            WorkspaceExecutionCodec.EncodedPayload encoded
    ) {
        Objects.requireNonNull(verified, "verified");
        WorkspaceExecutionCodec.EncodedPayload payload = Objects.requireNonNull(encoded, "encoded");
        return databaseClient.sql("""
                        SELECT receipt_id, accepted_new, step_status, opened_task_ids,
                               run_status, outbox_event_id
                        FROM complete_agent_task_workspace_change_set_capture_step(
                            :receiptDigest, :receiptJson)
                        """)
                .bind("receiptDigest", payload.digest())
                .bind("receiptJson", payload.json())
                .map((row, metadata) -> {
                    String runStatus = row.get("run_status", String.class);
                    return new WorkspaceExecutionContracts.CompletionResult(
                            row.get("receipt_id", UUID.class),
                            Boolean.TRUE.equals(row.get("accepted_new", Boolean.class)),
                            WorkspaceExecutionContracts.StepOutcome.valueOf(
                                    Objects.requireNonNull(row.get("step_status", String.class), "step_status")),
                            codec.uuidList(row.get("opened_task_ids")),
                            runStatus == null ? null : WorkspaceExecutionContracts.StepOutcome.valueOf(runStatus),
                            row.get("outbox_event_id", UUID.class)
                    );
                })
                .one()
                .switchIfEmpty(Mono.error(unavailable(
                        "Context capture receipt returned no durable row", null)))
                .onErrorMap(this::mapCompletionFailure);
    }

    @Override
    public Mono<Instant> heartbeat(
            WorkspaceExecutionContracts.HeartbeatCommand command,
            Duration leaseTtl
    ) {
        WorkspaceExecutionContracts.HeartbeatCommand value = Objects.requireNonNull(command, "command");
        int seconds = durationSeconds(leaseTtl, 5, 3_600, "heartbeat lease");
        return databaseClient.sql("""
                        SELECT heartbeat_agent_task_workspace_step(
                            :runId, :stepId, :taskId, :boardId, :workerId, :fencingToken,
                            :tenantId, :projectId, :sessionId, :leaseSeconds
                        ) AS expires_at
                        """)
                .bind("runId", value.runId())
                .bind("stepId", value.stepId())
                .bind("taskId", value.taskId())
                .bind("boardId", value.boardId())
                .bind("workerId", value.workerId())
                .bind("fencingToken", value.fencingToken())
                .bind("tenantId", value.scope().tenantId())
                .bind("projectId", value.scope().projectId())
                .bind("sessionId", value.scope().sessionId())
                .bind("leaseSeconds", seconds)
                .map((row, metadata) -> row.get("expires_at", Instant.class))
                .one()
                .switchIfEmpty(Mono.error(stale("Workspace heartbeat returned no lease", null)))
                .onErrorMap(this::mapHeartbeatFailure);
    }

    @Override
    public Mono<Integer> promoteCompletionOutbox(int limit) {
        return databaseClient.sql("SELECT promote_agent_task_workspace_completion_outbox(:limit) AS promoted")
                .bind("limit", boundedLimit(limit))
                .map((row, metadata) -> row.get("promoted", Integer.class))
                .one()
                .defaultIfEmpty(0)
                .onErrorMap(error -> unavailable("Workspace completion outbox promotion failed", error));
    }

    @Override
    public Flux<WorkspaceExecutionContracts.CompletionMessage> claimCompletionInbox(
            String owner,
            int limit,
            Duration leaseTtl
    ) {
        String effectiveOwner = text(owner, "owner", 160);
        int seconds = durationSeconds(leaseTtl, 5, 3_600, "inbox lease");
        return databaseClient.sql("""
                        SELECT event_id, run_id, workspace_id, board_id, event_type,
                               payload_hash, payload_json, claim_token
                        FROM claim_agent_task_workspace_completion_inbox(:owner, :limit, :leaseSeconds)
                        """)
                .bind("owner", effectiveOwner)
                .bind("limit", boundedLimit(limit))
                .bind("leaseSeconds", seconds)
                .map((row, metadata) -> new WorkspaceExecutionContracts.CompletionMessage(
                        row.get("event_id", UUID.class),
                        row.get("run_id", UUID.class),
                        row.get("workspace_id", UUID.class),
                        row.get("board_id", UUID.class),
                        row.get("event_type", String.class),
                        row.get("payload_hash", String.class),
                        row.get("payload_json", String.class),
                        row.get("claim_token", UUID.class)))
                .all()
                .onErrorMap(error -> unavailable("Workspace completion inbox claim failed", error));
    }

    @Override
    public Mono<Boolean> acknowledgeCompletion(UUID eventId, String owner, UUID claimToken) {
        return databaseClient.sql("""
                        SELECT acknowledge_agent_task_workspace_completion_inbox(
                            :eventId, :owner, :claimToken
                        ) AS acknowledged
                        """)
                .bind("eventId", Objects.requireNonNull(eventId, "eventId"))
                .bind("owner", text(owner, "owner", 160))
                .bind("claimToken", Objects.requireNonNull(claimToken, "claimToken"))
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("acknowledged", Boolean.class)))
                .one()
                .defaultIfEmpty(false)
                .onErrorMap(error -> unavailable("Workspace completion acknowledgement failed", error));
    }

    @Override
    public Mono<Boolean> failCompletion(
            UUID eventId,
            String owner,
            UUID claimToken,
            String error,
            Duration retryDelay
    ) {
        int retrySeconds = durationSeconds(retryDelay, 1, 3_600, "inbox retry");
        return databaseClient.sql("""
                        SELECT fail_agent_task_workspace_completion_inbox(
                            :eventId, :owner, :claimToken, :error, :retrySeconds
                        ) AS released
                        """)
                .bind("eventId", Objects.requireNonNull(eventId, "eventId"))
                .bind("owner", text(owner, "owner", 160))
                .bind("claimToken", Objects.requireNonNull(claimToken, "claimToken"))
                .bind("error", error == null || error.isBlank() ? "workspace completion consumer failed"
                        : error.substring(0, Math.min(2_000, error.length())))
                .bind("retrySeconds", retrySeconds)
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("released", Boolean.class)))
                .one()
                .defaultIfEmpty(false)
                .onErrorMap(failure -> unavailable("Workspace completion retry release failed", failure));
    }

    private Throwable mapStartFailure(Throwable error) {
        if (error instanceof WorkspaceExecutionException) {
            return error;
        }
        return switch (sqlState(error)) {
            case "22023" -> new WorkspaceExecutionException(
                    WorkspaceExecutionFailureCode.INVALID_COMMAND, "Workspace run command was rejected", error);
            case "23505" -> new WorkspaceExecutionException(
                    WorkspaceExecutionFailureCode.IDEMPOTENCY_CONFLICT,
                    "Workspace run idempotency key is bound to different input", error);
            case "42501" -> new WorkspaceExecutionException(
                    WorkspaceExecutionFailureCode.SCOPE_MISMATCH, "Workspace board scope differs", error);
            case "P4201" -> new WorkspaceExecutionException(
                    WorkspaceExecutionFailureCode.ROUTE_REJECTED,
                    "Workspace route is unverified, changed, or not launchable", error);
            case "P4202" -> new WorkspaceExecutionException(
                    WorkspaceExecutionFailureCode.PROFILE_MISMATCH,
                    "Workspace frozen runtime profile differs or forbids the plan", error);
            case "55000" -> new WorkspaceExecutionException(
                    WorkspaceExecutionFailureCode.BOARD_UNAVAILABLE,
                    "Workspace or its bound task board is unavailable", error);
            default -> unavailable("Workspace run could not be started durably", error);
        };
    }

    private Throwable mapCompletionFailure(Throwable error) {
        if (error instanceof WorkspaceExecutionException) {
            return error;
        }
        return switch (sqlState(error)) {
            case "22023" -> new WorkspaceExecutionException(
                    WorkspaceExecutionFailureCode.RECEIPT_REJECTED,
                    "Verified workspace receipt has an invalid typed form", error);
            case "23505", "23514" -> new WorkspaceExecutionException(
                    WorkspaceExecutionFailureCode.IDEMPOTENCY_CONFLICT,
                    "Workspace step already has a different immutable receipt", error);
            case "42501" -> new WorkspaceExecutionException(
                    WorkspaceExecutionFailureCode.SCOPE_MISMATCH,
                    "Workspace receipt scope or durable coordinates differ", error);
            case "55000" -> stale("Workspace receipt lost worker lease or fencing ownership", error);
            default -> unavailable("Workspace receipt could not be committed atomically", error);
        };
    }

    private Throwable mapHeartbeatFailure(Throwable error) {
        if (error instanceof WorkspaceExecutionException) {
            return error;
        }
        return switch (sqlState(error)) {
            case "22023" -> new WorkspaceExecutionException(
                    WorkspaceExecutionFailureCode.INVALID_COMMAND, "Workspace heartbeat is invalid", error);
            case "55000" -> stale("Workspace heartbeat lost lease or fencing ownership", error);
            default -> unavailable("Workspace heartbeat could not be persisted", error);
        };
    }

    private String sqlState(Throwable error) {
        Throwable current = error;
        for (int depth = 0; current != null && depth < 16; depth++) {
            if (current instanceof R2dbcException database && database.getSqlState() != null) {
                return database.getSqlState();
            }
            current = current.getCause();
        }
        return "";
    }

    private int boundedLimit(int limit) {
        return Math.max(1, Math.min(1_000, limit));
    }

    private int durationSeconds(Duration duration, int min, int max, String field) {
        if (duration == null || duration.isNegative() || duration.isZero()) {
            throw new WorkspaceExecutionException(
                    WorkspaceExecutionFailureCode.INVALID_COMMAND, field + " is required");
        }
        long seconds = duration.toSeconds();
        if (seconds < min || seconds > max) {
            throw new WorkspaceExecutionException(
                    WorkspaceExecutionFailureCode.INVALID_COMMAND,
                    field + " must be between " + min + " and " + max + " seconds");
        }
        return Math.toIntExact(seconds);
    }

    private String text(String value, String field, int max) {
        String result = value == null ? "" : value.trim();
        if (result.isEmpty() || result.length() > max) {
            throw new WorkspaceExecutionException(
                    WorkspaceExecutionFailureCode.INVALID_COMMAND,
                    field + " must contain 1.." + max + " characters");
        }
        return result;
    }

    private WorkspaceExecutionException stale(String message, Throwable cause) {
        return new WorkspaceExecutionException(WorkspaceExecutionFailureCode.STALE_LEASE, message, cause);
    }

    private WorkspaceExecutionException unavailable(String message, Throwable cause) {
        return new WorkspaceExecutionException(
                WorkspaceExecutionFailureCode.REPOSITORY_UNAVAILABLE, message, cause);
    }
}
