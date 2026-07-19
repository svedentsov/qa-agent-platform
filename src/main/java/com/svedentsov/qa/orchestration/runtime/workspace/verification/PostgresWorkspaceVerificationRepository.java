package com.svedentsov.qa.orchestration.runtime.workspace.verification;

import io.r2dbc.spi.R2dbcException;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.verification.WorkspaceVerificationCommands.*;

/** PostgreSQL-реализация: каждую команду выполняет одна функция и одна транзакция БД. */
@Component
public final class PostgresWorkspaceVerificationRepository implements WorkspaceVerificationRepository {
    private final DatabaseClient databaseClient;

    public PostgresWorkspaceVerificationRepository(DatabaseClient databaseClient) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
    }

    @Override
    public Mono<EvidenceReceipt> acceptEvidence(AcceptExecutionEvidence command) {
        AcceptExecutionEvidence value = Objects.requireNonNull(command, "command");
        return databaseClient.sql("SELECT * FROM accept_workspace_execution_evidence(:id, :executionId, :kind, :key)")
            .bind("id", value.evidenceReceiptId())
            .bind("executionId", value.executionReceiptId())
            .bind("kind", value.kind().name())
            .bind("key", value.idempotencyKey())
            .map((row, metadata) -> evidence(row))
            .one()
            .switchIfEmpty(missing("EVIDENCE_NOT_CREATED"))
            .onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<WorkspaceCheck> recordManualCheck(RecordManualCheck command) {
        RecordManualCheck value = Objects.requireNonNull(command, "command");
        return databaseClient.sql("SELECT * FROM record_workspace_manual_check(:id, :workspaceId, :type, :note, :actor, :key)")
            .bind("id", value.checkId()).bind("workspaceId", value.workspaceId())
            .bind("type", value.checkType()).bind("note", value.note())
            .bind("actor", value.actor()).bind("key", value.idempotencyKey())
            .map((row, metadata) -> check(row)).one()
            .switchIfEmpty(missing("CHECK_NOT_CREATED")).onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<WorkspaceCheck> recordVerifiedCheck(RecordVerifiedCheck command) {
        RecordVerifiedCheck value = Objects.requireNonNull(command, "command");
        return databaseClient.sql("SELECT * FROM record_workspace_verified_check(:id, :evidenceId, :type, :summary, :key)")
            .bind("id", value.checkId()).bind("evidenceId", value.evidenceReceiptId())
            .bind("type", value.checkType()).bind("summary", value.summary()).bind("key", value.idempotencyKey())
            .map((row, metadata) -> check(row)).one()
            .switchIfEmpty(missing("CHECK_NOT_CREATED")).onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<WorkspaceCheck> transitionCheck(TransitionCheck command) {
        TransitionCheck value = Objects.requireNonNull(command, "command");
        DatabaseClient.GenericExecuteSpec query = databaseClient.sql(
                "SELECT * FROM transition_workspace_check(:id, :version, :target, :evidenceId, :reason, :key)")
            .bind("id", value.checkId()).bind("version", value.expectedVersion())
            .bind("target", value.targetStatus().name()).bind("reason", value.reason())
            .bind("key", value.idempotencyKey());
        query = bindNullable(query, "evidenceId", value.evidenceReceiptId(), UUID.class);
        return query.map((row, metadata) -> check(row)).one()
            .switchIfEmpty(missing("CHECK_TRANSITION_REJECTED")).onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<WorkspaceFinding> recordManualFinding(RecordManualFinding command) {
        RecordManualFinding value = Objects.requireNonNull(command, "command");
        return databaseClient.sql("SELECT * FROM record_workspace_manual_finding(:id, :workspaceId, :type, :severity, :observation, :actor, :key)")
            .bind("id", value.findingId()).bind("workspaceId", value.workspaceId())
            .bind("type", value.findingType()).bind("severity", value.severity())
            .bind("observation", value.observation()).bind("actor", value.actor()).bind("key", value.idempotencyKey())
            .map((row, metadata) -> finding(row)).one()
            .switchIfEmpty(missing("FINDING_NOT_CREATED")).onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<WorkspaceFinding> recordVerifiedFinding(RecordVerifiedFinding command) {
        RecordVerifiedFinding value = Objects.requireNonNull(command, "command");
        return databaseClient.sql("SELECT * FROM record_workspace_verified_finding(:id, :evidenceId, :type, :severity, :summary, :key)")
            .bind("id", value.findingId()).bind("evidenceId", value.evidenceReceiptId())
            .bind("type", value.findingType()).bind("severity", value.severity())
            .bind("summary", value.summary()).bind("key", value.idempotencyKey())
            .map((row, metadata) -> finding(row)).one()
            .switchIfEmpty(missing("FINDING_NOT_CREATED")).onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<WorkspaceFinding> transitionFinding(TransitionFinding command) {
        TransitionFinding value = Objects.requireNonNull(command, "command");
        DatabaseClient.GenericExecuteSpec query = databaseClient.sql(
                "SELECT * FROM transition_workspace_finding(:id, :version, :target, :evidenceId, :reason, :key)")
            .bind("id", value.findingId()).bind("version", value.expectedVersion())
            .bind("target", value.targetStatus().name()).bind("reason", value.reason())
            .bind("key", value.idempotencyKey());
        query = bindNullable(query, "evidenceId", value.evidenceReceiptId(), UUID.class);
        return query.map((row, metadata) -> finding(row)).one()
            .switchIfEmpty(missing("FINDING_TRANSITION_REJECTED")).onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<WorkspaceDefect> openDefect(OpenDefect command) {
        OpenDefect value = Objects.requireNonNull(command, "command");
        return databaseClient.sql("SELECT * FROM open_verified_workspace_defect(:id, :findingId, :severity, :key)")
            .bind("id", value.defectId()).bind("findingId", value.confirmedFindingId())
            .bind("severity", value.severity()).bind("key", value.idempotencyKey())
            .map((row, metadata) -> defect(row)).one()
            .switchIfEmpty(missing("DEFECT_NOT_CREATED")).onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<WorkspaceDefect> linkFix(LinkFix command) {
        LinkFix value = Objects.requireNonNull(command, "command");
        return databaseClient.sql("SELECT * FROM link_workspace_defect_fix(:id, :version, :fix, :key)")
            .bind("id", value.defectId()).bind("version", value.expectedVersion())
            .bind("fix", value.fixReference()).bind("key", value.idempotencyKey())
            .map((row, metadata) -> defect(row)).one()
            .switchIfEmpty(missing("DEFECT_FIX_REJECTED")).onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<RetestRun> startRetest(StartRetest command) {
        StartRetest value = Objects.requireNonNull(command, "command");
        return databaseClient.sql("SELECT * FROM start_workspace_retest_run(:id, :defectId, :runId, :version, :key)")
            .bind("id", value.retestRunId()).bind("defectId", value.defectId())
            .bind("runId", value.executionRunId()).bind("version", value.expectedDefectVersion())
            .bind("key", value.idempotencyKey())
            .map((row, metadata) -> retest(row)).one()
            .switchIfEmpty(missing("RETEST_START_REJECTED")).onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<RetestRun> completeRetest(CompleteRetest command) {
        CompleteRetest value = Objects.requireNonNull(command, "command");
        return databaseClient.sql("SELECT * FROM complete_workspace_retest_run(:id, :version, :evidenceId, :key)")
            .bind("id", value.retestRunId()).bind("version", value.expectedVersion())
            .bind("evidenceId", value.evidenceReceiptId()).bind("key", value.idempotencyKey())
            .map((row, metadata) -> retest(row)).one()
            .switchIfEmpty(missing("RETEST_COMPLETION_REJECTED")).onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<RetestRun> transitionRetest(TransitionRetest command) {
        TransitionRetest value = Objects.requireNonNull(command, "command");
        return databaseClient.sql("SELECT * FROM transition_workspace_retest_run(:id, :version, :target, :reason, :key)")
            .bind("id", value.retestRunId()).bind("version", value.expectedVersion())
            .bind("target", value.targetStatus().name()).bind("reason", value.reason())
            .bind("key", value.idempotencyKey())
            .map((row, metadata) -> retest(row)).one()
            .switchIfEmpty(missing("RETEST_TRANSITION_REJECTED")).onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<WorkspaceDefect> closeDefect(CloseDefect command) {
        CloseDefect value = Objects.requireNonNull(command, "command");
        return databaseClient.sql("SELECT * FROM close_verified_workspace_defect(:id, :version, :retestId, :key)")
            .bind("id", value.defectId()).bind("version", value.expectedVersion())
            .bind("retestId", value.retestRunId()).bind("key", value.idempotencyKey())
            .map((row, metadata) -> defect(row)).one()
            .switchIfEmpty(missing("DEFECT_CLOSE_REJECTED")).onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<WorkspaceCheck> findCheck(UUID checkId) {
        return databaseClient.sql("SELECT * FROM agent_task_workspace_checks WHERE id = :id")
            .bind("id", checkId).map((row, metadata) -> check(row)).one();
    }

    @Override
    public Mono<WorkspaceFinding> findFinding(UUID findingId) {
        return databaseClient.sql("SELECT * FROM agent_task_workspace_findings WHERE id = :id")
            .bind("id", findingId).map((row, metadata) -> finding(row)).one();
    }

    @Override
    public Mono<WorkspaceDefect> findDefect(UUID defectId) {
        return databaseClient.sql("SELECT * FROM agent_task_workspace_defects WHERE id = :id")
            .bind("id", defectId).map((row, metadata) -> defect(row)).one();
    }

    @Override
    public Mono<RetestRun> findRetest(UUID retestRunId) {
        return databaseClient.sql("SELECT * FROM agent_task_workspace_retest_runs WHERE id = :id")
            .bind("id", retestRunId).map((row, metadata) -> retest(row)).one();
    }

    private EvidenceReceipt evidence(Row row) {
        return new EvidenceReceipt(
            uuid(row, "id"), uuid(row, "workspace_id"), uuid(row, "run_id"), uuid(row, "step_id"),
            uuid(row, "task_id"), row.get("worker_id", String.class), longValue(row, "fencing_token"),
            uuid(row, "execution_receipt_id"), enumValue(row, "evidence_kind", EvidenceKind.class),
            enumValue(row, "origin", EvidenceOrigin.class), enumValue(row, "integrity", EvidenceIntegrity.class),
            enumValue(row, "result_status", VerificationStatus.class), row.get("content_hash", String.class),
            row.get("source_receipt_digest", String.class), instant(row, "observed_at"),
            instant(row, "verified_at"), instant(row, "created_at")
        );
    }

    private WorkspaceCheck check(Row row) {
        return new WorkspaceCheck(
            uuid(row, "id"), uuid(row, "workspace_id"), uuid(row, "run_id"), uuid(row, "execution_step_id"),
            uuid(row, "task_id"), row.get("check_type", String.class),
            enumValue(row, "status", VerificationStatus.class), enumValue(row, "evidence_origin", EvidenceOrigin.class),
            enumValue(row, "evidence_integrity", EvidenceIntegrity.class), uuid(row, "evidence_receipt_id"),
            longValue(row, "version"), instant(row, "ready_at"), instant(row, "started_at"),
            instant(row, "finished_at"), instant(row, "created_at"), instant(row, "updated_at")
        );
    }

    private WorkspaceFinding finding(Row row) {
        return new WorkspaceFinding(
            uuid(row, "id"), uuid(row, "workspace_id"), uuid(row, "run_id"), uuid(row, "step_id"),
            uuid(row, "task_id"), row.get("finding_type", String.class), row.get("severity", String.class),
            row.get("summary", String.class), enumValue(row, "status", VerificationStatus.class),
            enumValue(row, "evidence_origin", EvidenceOrigin.class),
            enumValue(row, "evidence_integrity", EvidenceIntegrity.class), uuid(row, "evidence_receipt_id"),
            longValue(row, "version"), instant(row, "ready_at"), instant(row, "started_at"),
            instant(row, "finished_at"), instant(row, "created_at"), instant(row, "updated_at")
        );
    }

    private WorkspaceDefect defect(Row row) {
        return new WorkspaceDefect(
            uuid(row, "id"), uuid(row, "workspace_id"), uuid(row, "source_run_id"),
            uuid(row, "source_finding_id"), uuid(row, "original_evidence_receipt_id"),
            row.get("severity", String.class), enumValue(row, "status", DefectStatus.class),
            row.get("fix_reference", String.class), uuid(row, "current_retest_run_id"),
            enumValue(row, "evidence_origin", EvidenceOrigin.class),
            enumValue(row, "evidence_integrity", EvidenceIntegrity.class), longValue(row, "version"),
            instant(row, "opened_at"), instant(row, "fixed_at"), instant(row, "closed_at"),
            instant(row, "created_at"), instant(row, "updated_at")
        );
    }

    private RetestRun retest(Row row) {
        return new RetestRun(
            uuid(row, "id"), uuid(row, "workspace_id"), uuid(row, "defect_id"), uuid(row, "source_run_id"),
            uuid(row, "execution_run_id"), row.get("fix_reference", String.class),
            enumValue(row, "status", VerificationStatus.class), uuid(row, "execution_receipt_id"),
            uuid(row, "evidence_receipt_id"), longValue(row, "version"), instant(row, "ready_at"),
            instant(row, "started_at"), instant(row, "finished_at"), instant(row, "created_at"),
            instant(row, "updated_at")
        );
    }

    private Throwable mapFailure(Throwable error) {
        if (error instanceof WorkspaceVerificationException) {
            return error;
        }
        if (error instanceof R2dbcException databaseError) {
            String state = databaseError.getSqlState();
            String reason = switch (state == null ? "" : state) {
                case "40001" -> "CAS_VERSION_CONFLICT";
                case "23505" -> "IDEMPOTENCY_CONFLICT";
                case "42501" -> "VERIFICATION_SCOPE_MISMATCH";
                case "55000" -> "EXECUTION_CONTEXT_INVALID";
                default -> "VERIFICATION_DATABASE_REJECTED";
            };
            return new WorkspaceVerificationException(
                reason, "База отклонила команду проверки: " + reason, databaseError);
        }
        return new WorkspaceVerificationException(
            "VERIFICATION_STORAGE_UNAVAILABLE", "Хранилище проверки недоступно", error);
    }

    private <T> Mono<T> missing(String reason) {
        return Mono.error(new WorkspaceVerificationException(reason, "Операция не вернула долговечную запись"));
    }

    private static DatabaseClient.GenericExecuteSpec bindNullable(
        DatabaseClient.GenericExecuteSpec query,
        String name,
        Object value,
        Class<?> type
    ) {
        return value == null ? query.bindNull(name, type) : query.bind(name, value);
    }

    private static UUID uuid(Row row, String column) {
        return row.get(column, UUID.class);
    }

    private static Instant instant(Row row, String column) {
        return row.get(column, Instant.class);
    }

    private static long longValue(Row row, String column) {
        Long value = row.get(column, Long.class);
        return value == null ? 0L : value;
    }

    private static <E extends Enum<E>> E enumValue(Row row, String column, Class<E> type) {
        String value = row.get(column, String.class);
        return value == null ? null : Enum.valueOf(type, value);
    }
}
