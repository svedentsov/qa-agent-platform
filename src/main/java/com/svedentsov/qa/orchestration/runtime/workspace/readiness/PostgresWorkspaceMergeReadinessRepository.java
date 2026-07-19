package com.svedentsov.qa.orchestration.runtime.workspace.readiness;

import io.r2dbc.spi.R2dbcException;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Каждая оценка выполняется одной функцией PostgreSQL и сохраняет один неизменяемый снимок. */
@Component
public final class PostgresWorkspaceMergeReadinessRepository implements WorkspaceMergeReadinessRepository {
    private static final String COLUMNS = """
        decision_id, workspace_id, run_id, schema_version, status, ready_for_manual_merge,
        automatic_merge_enabled, automatic_merge_policy, reason_codes_csv, input_fingerprint,
        decision_hash, route_schema_version, route_definition_id, route_definition_version,
        route_definition_hash, route_snapshot_hash, plan_hash, runtime_mode_id,
        runtime_mode_fingerprint, runtime_profile_hash, scm_sequence_no, scm_snapshot_id,
        scm_snapshot_hash, scm_head_commit, scm_diff_hash, scm_observed_at,
        snapshot_json::TEXT AS snapshot_text, idempotency_key, requested_by, evaluated_at, created_at
        """;

    private final DatabaseClient databaseClient;

    public PostgresWorkspaceMergeReadinessRepository(DatabaseClient databaseClient) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
    }

    @Override
    public Mono<MergeReadinessDecision> assess(AssessMergeReadinessCommand command) {
        AssessMergeReadinessCommand value = Objects.requireNonNull(command, "command");
        return databaseClient.sql("SELECT " + COLUMNS + " FROM assess_workspace_merge_readiness("
                + ":decisionId, :workspaceId, :runId, :key, :actor)")
            .bind("decisionId", value.decisionId())
            .bind("workspaceId", value.workspaceId())
            .bind("runId", value.runId())
            .bind("key", value.idempotencyKey())
            .bind("actor", value.requestedBy())
            .map((row, metadata) -> map(row))
            .one()
            .switchIfEmpty(missing("READINESS_NOT_CREATED"))
            .onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<MergeReadinessDecision> findById(UUID decisionId) {
        UUID id = ReadinessContracts.uuid(decisionId, "decisionId");
        return databaseClient.sql("SELECT " + COLUMNS
                + " FROM agent_task_workspace_merge_readiness_decisions WHERE decision_id = :id")
            .bind("id", id)
            .map((row, metadata) -> map(row))
            .one()
            .switchIfEmpty(missing("READINESS_NOT_FOUND"))
            .onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<MergeReadinessDecision> findLatest(UUID workspaceId, UUID runId) {
        UUID workspace = ReadinessContracts.uuid(workspaceId, "workspaceId");
        UUID run = ReadinessContracts.uuid(runId, "runId");
        return databaseClient.sql("SELECT " + COLUMNS
                + " FROM agent_task_workspace_merge_readiness_decisions"
                + " WHERE workspace_id = :workspaceId AND run_id = :runId"
                + " ORDER BY sequence_no DESC LIMIT 1")
            .bind("workspaceId", workspace)
            .bind("runId", run)
            .map((row, metadata) -> map(row))
            .one()
            .switchIfEmpty(missing("READINESS_NOT_FOUND"))
            .onErrorMap(this::mapFailure);
    }

    private MergeReadinessDecision map(Row row) {
        MergeReadinessExecutionVersion execution = new MergeReadinessExecutionVersion(
            intValue(row, "route_schema_version"), row.get("route_definition_id", String.class),
            intValue(row, "route_definition_version"), row.get("route_definition_hash", String.class),
            row.get("route_snapshot_hash", String.class), row.get("plan_hash", String.class),
            row.get("runtime_mode_id", String.class), row.get("runtime_mode_fingerprint", String.class),
            row.get("runtime_profile_hash", String.class)
        );
        Long scmSequence = row.get("scm_sequence_no", Long.class);
        Optional<MergeReadinessScmVersion> scm = scmSequence == null
            ? Optional.empty()
            : Optional.of(new MergeReadinessScmVersion(
                scmSequence, row.get("scm_snapshot_id", UUID.class), row.get("scm_snapshot_hash", String.class),
                row.get("scm_head_commit", String.class), row.get("scm_diff_hash", String.class),
                row.get("scm_observed_at", Instant.class)
            ));
        return new MergeReadinessDecision(
            row.get("decision_id", UUID.class), row.get("workspace_id", UUID.class), row.get("run_id", UUID.class),
            intValue(row, "schema_version"), enumValue(row, "status", MergeReadinessStatus.class),
            booleanValue(row, "ready_for_manual_merge"), booleanValue(row, "automatic_merge_enabled"),
            row.get("automatic_merge_policy", String.class), reasons(row.get("reason_codes_csv", String.class)),
            row.get("input_fingerprint", String.class), row.get("decision_hash", String.class), execution, scm,
            row.get("snapshot_text", String.class), row.get("idempotency_key", String.class),
            row.get("requested_by", String.class), row.get("evaluated_at", Instant.class),
            row.get("created_at", Instant.class)
        );
    }

    private List<MergeReadinessReasonCode> reasons(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return Arrays.stream(raw.split(","))
            .map(String::trim)
            .filter(value -> !value.isEmpty())
            .map(MergeReadinessReasonCode::valueOf)
            .toList();
    }

    private Throwable mapFailure(Throwable error) {
        if (error instanceof WorkspaceMergeReadinessException) {
            return error;
        }
        if (error instanceof R2dbcException databaseError) {
            String reason = switch (databaseError.getSqlState() == null ? "" : databaseError.getSqlState()) {
                case "23505" -> "READINESS_ID_CONFLICT";
                case "23514" -> "READINESS_INTEGRITY_REJECTED";
                case "42501" -> "READINESS_SCOPE_MISMATCH";
                case "55000" -> "READINESS_SOURCE_NOT_FOUND";
                default -> "READINESS_DATABASE_REJECTED";
            };
            return new WorkspaceMergeReadinessException(
                reason, "База отклонила проверку готовности: " + reason, databaseError);
        }
        return new WorkspaceMergeReadinessException(
            "READINESS_STORAGE_UNAVAILABLE", "Хранилище готовности недоступно", error);
    }

    private <T> Mono<T> missing(String reason) {
        return Mono.error(new WorkspaceMergeReadinessException(reason, "Решение готовности не найдено"));
    }

    private static int intValue(Row row, String column) {
        Integer value = row.get(column, Integer.class);
        return value == null ? 0 : value;
    }

    private static boolean booleanValue(Row row, String column) {
        Boolean value = row.get(column, Boolean.class);
        return Boolean.TRUE.equals(value);
    }

    private static <E extends Enum<E>> E enumValue(Row row, String column, Class<E> type) {
        return Enum.valueOf(type, row.get(column, String.class));
    }
}
