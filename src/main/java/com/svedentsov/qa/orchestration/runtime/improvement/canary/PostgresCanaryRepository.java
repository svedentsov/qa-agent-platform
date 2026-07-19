package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.spi.R2dbcException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.time.Duration;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.*;

/** PostgreSQL-адаптер неизменяемого плана, журнала, отключений и квитанций. */
@Component
public final class PostgresCanaryRepository implements CanaryRepository {

    private final DatabaseClient databaseClient;
    private final ObjectMapper mapper;
    private final CanaryHashing hashing;
    private final CanaryIntegrity integrity;

    public PostgresCanaryRepository(DatabaseClient databaseClient, ObjectMapper mapper) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.hashing = new CanaryHashing(mapper);
        this.integrity = new CanaryIntegrity(hashing);
    }

    @Override
    public Mono<CanaryPlan> appendPlan(CanaryPlan plan) {
        CanaryPlan value = Objects.requireNonNull(plan, "plan");
        try {
            integrity.requirePlan(value);
        } catch (RuntimeException error) {
            return Mono.error(error);
        }
        return appendDocument(
            "SELECT stored_hash FROM append_agent_improvement_canary_plan(:json, :hash)",
            hashing.encode(value), value.planHash(), value)
            .onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<CanaryPlan> findPlan(UUID planId) {
        return databaseClient.sql("""
                SELECT plan_json FROM agent_improvement_canary_plans WHERE plan_id = :planId
                """)
            .bind("planId", planId)
            .map((row, metadata) -> readPlan(row.get("plan_json", String.class)))
            .one()
            .doOnNext(integrity::requirePlan)
            .onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<Boolean> isPlanActive(UUID planId) {
        return databaseClient.sql("""
                SELECT EXISTS (
                    SELECT 1
                    FROM agent_improvement_canary_plans plan
                    WHERE plan.plan_id = :planId
                      AND plan.cohort_starts_at <= NOW()
                      AND plan.cohort_ends_at > NOW()
                      AND NOT EXISTS (
                          SELECT 1
                          FROM agent_improvement_canary_journal event
                          WHERE event.plan_id = plan.plan_id
                            AND event.event_type IN ('ROLLBACK_REQUESTED', 'ROLLBACK_COMPLETED')
                      )
                ) AS active
                """)
            .bind("planId", planId)
            .map((row, metadata) -> Boolean.TRUE.equals(row.get("active", Boolean.class)))
            .one()
            .onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<Boolean> isEmergencyStopped(ImprovementScope scope, UUID candidateId) {
        return databaseClient.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM agent_improvement_canary_emergency_stops stop
                    WHERE stop.scope_type = 'GLOBAL'
                       OR stop.scope_type = 'TENANT' AND stop.tenant_id = :tenantId
                       OR stop.scope_type = 'PROJECT'
                            AND stop.tenant_id = :tenantId AND stop.project_id = :projectId
                       OR stop.scope_type = 'CANDIDATE'
                            AND stop.tenant_id = :tenantId AND stop.project_id = :projectId
                            AND stop.candidate_id = :candidateId
                ) AS stopped
                """)
            .bind("tenantId", scope.tenantId())
            .bind("projectId", scope.projectId())
            .bind("candidateId", candidateId)
            .map((row, metadata) -> Boolean.TRUE.equals(row.get("stopped", Boolean.class)))
            .one()
            .onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<ExposureReceipt> appendExposure(CanaryPlan plan, ExposureReceipt receipt) {
        ExposureReceipt value = Objects.requireNonNull(receipt, "receipt");
        try {
            integrity.requireExposure(plan, value);
        } catch (RuntimeException error) {
            return Mono.error(error);
        }
        return appendDocument(
            "SELECT stored_hash FROM append_agent_improvement_canary_exposure(:json, :hash)",
            hashing.encode(value), value.receiptHash(), value)
            .onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<MonitoringRecord> appendMonitoring(CanaryPlan plan, MonitoringRecord record) {
        MonitoringRecord value = Objects.requireNonNull(record, "record");
        try {
            integrity.requireMonitoring(plan, value);
        } catch (RuntimeException error) {
            return Mono.error(error);
        }
        return appendDocument(
            "SELECT stored_hash FROM append_agent_improvement_canary_monitoring(:json, :hash)",
            hashing.encode(value), value.recordHash(), value)
            .onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<RollbackReservation> reserveRollback(CanaryPlan plan, RollbackCommand command) {
        RollbackCommand value = Objects.requireNonNull(command, "command");
        CanaryHashing.EncodedDocument document = hashing.encode(value);
        return databaseClient.sql("""
                SELECT stored_sequence, stored_hash, created_new
                FROM reserve_agent_improvement_canary_rollback(:json, :hash)
                """)
            .bind("json", document.json())
            .bind("hash", document.documentHash())
            .map((row, metadata) -> new RollbackReservation(
                value,
                requiredLong(row.get("stored_sequence", Long.class)),
                trim(row.get("stored_hash", String.class)),
                Boolean.TRUE.equals(row.get("created_new", Boolean.class))))
            .one()
            .switchIfEmpty(storageError("Команда отката не записана"))
            .onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<RollbackReceipt> appendRollbackReceipt(
        CanaryPlan plan,
        RollbackReservation reservation,
        RollbackReceipt receipt
    ) {
        RollbackReceipt value = Objects.requireNonNull(receipt, "receipt");
        try {
            integrity.requireRollback(plan, reservation.command(), value);
        } catch (RuntimeException error) {
            return Mono.error(error);
        }
        return appendDocument(
            "SELECT stored_hash FROM append_agent_improvement_canary_rollback_receipt(:json, :hash)",
            hashing.encode(value), value.receiptHash(), value)
            .onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<RollbackFailureRecord> appendRollbackFailure(
        CanaryPlan plan,
        RollbackFailureRecord failure
    ) {
        RollbackFailureRecord value = Objects.requireNonNull(failure, "failure");
        CanaryHashing.EncodedDocument document = hashing.encode(value);
        return appendDocument(
            "SELECT stored_hash FROM append_agent_improvement_canary_rollback_failure(:json, :hash)",
            document, value.recordHash(), value)
            .onErrorMap(this::mapFailure);
    }

    @Override
    public Mono<EmergencyStopRecord> appendEmergencyStop(EmergencyStopRecord stop) {
        EmergencyStopRecord value = Objects.requireNonNull(stop, "stop");
        try {
            integrity.requireEmergencyStop(value);
        } catch (RuntimeException error) {
            return Mono.error(error);
        }
        return appendDocument(
            "SELECT stored_hash FROM append_agent_improvement_canary_emergency_stop(:json, :hash)",
            hashing.encode(value), value.recordHash(), value)
            .onErrorMap(this::mapFailure);
    }

    @Override
    public Flux<CanaryPlan> findActivePlans(EmergencyTarget target) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                SELECT plan.plan_json
                FROM agent_improvement_canary_plans plan
                WHERE plan.cohort_ends_at > NOW()
                  AND EXISTS (
                    SELECT 1 FROM agent_improvement_canary_journal event
                    WHERE event.plan_id = plan.plan_id AND event.event_type = 'CANARY_STARTED'
                  )
                  AND NOT EXISTS (
                    SELECT 1 FROM agent_improvement_canary_journal event
                    WHERE event.plan_id = plan.plan_id
                      AND event.event_type IN ('ROLLBACK_REQUESTED', 'ROLLBACK_COMPLETED')
                  )
                  AND (
                    :scopeType = 'GLOBAL'
                    OR :scopeType = 'TENANT' AND plan.tenant_id = :tenantId
                    OR :scopeType = 'PROJECT' AND plan.tenant_id = :tenantId
                        AND plan.project_id = :projectId
                    OR :scopeType = 'CANDIDATE' AND plan.tenant_id = :tenantId
                        AND plan.project_id = :projectId AND plan.candidate_id = :candidateId
                  )
                ORDER BY plan.created_at, plan.plan_id
                """)
            .bind("scopeType", target.scope().name());
        spec = bindNullable(spec, "tenantId", target.tenantId(), String.class);
        spec = bindNullable(spec, "projectId", target.projectId(), UUID.class);
        spec = bindNullable(spec, "candidateId", target.candidateId(), UUID.class);
        return spec.map((row, metadata) -> readPlan(row.get("plan_json", String.class)))
            .all()
            .doOnNext(integrity::requirePlan)
            .onErrorMap(this::mapFailure);
    }

    @Override
    public Flux<CanaryPlan> findActivePlansForCandidate(UUID candidateId) {
        return databaseClient.sql("""
                SELECT plan.plan_json
                FROM agent_improvement_canary_plans plan
                WHERE plan.candidate_id = :candidateId
                  AND plan.cohort_starts_at <= NOW()
                  AND plan.cohort_ends_at > NOW()
                  AND EXISTS (
                    SELECT 1 FROM agent_improvement_canary_journal event
                    WHERE event.plan_id = plan.plan_id AND event.event_type = 'CANARY_STARTED'
                  )
                  AND NOT EXISTS (
                    SELECT 1 FROM agent_improvement_canary_journal event
                    WHERE event.plan_id = plan.plan_id
                      AND event.event_type IN ('ROLLBACK_REQUESTED', 'ROLLBACK_COMPLETED')
                  )
                ORDER BY plan.created_at, plan.plan_id
                """)
            .bind("candidateId", Objects.requireNonNull(candidateId, "candidateId"))
            .map((row, metadata) -> readPlan(row.get("plan_json", String.class)))
            .all()
            .doOnNext(integrity::requirePlan)
            .onErrorMap(this::mapFailure);
    }

    @Override
    public Flux<RollbackCommand> claimPendingRollbacks(
        String ownerId,
        int limit,
        Duration leaseDuration
    ) {
        String owner = ownerId == null ? "" : ownerId.trim();
        if (owner.isBlank() || owner.length() > 160 || limit < 1 || limit > 200
            || leaseDuration == null || leaseDuration.compareTo(Duration.ofSeconds(5)) < 0
            || leaseDuration.compareTo(Duration.ofHours(1)) > 0) {
            return Flux.error(new IllegalArgumentException("Параметры восстановления отката недопустимы"));
        }
        return databaseClient.sql("""
                SELECT command_json
                FROM claim_pending_agent_improvement_canary_rollbacks(
                    :ownerId, :limit, :leaseSeconds
                )
                """)
            .bind("ownerId", owner)
            .bind("limit", limit)
            .bind("leaseSeconds", Math.toIntExact(leaseDuration.toSeconds()))
            .map((row, metadata) -> readRollbackCommand(row.get("command_json", String.class)))
            .all()
            .onErrorMap(this::mapFailure);
    }

    private <T> Mono<T> appendDocument(
        String sql,
        CanaryHashing.EncodedDocument document,
        String expectedHash,
        T value
    ) {
        return databaseClient.sql(sql)
            .bind("json", document.json())
            .bind("hash", document.documentHash())
            .map((row, metadata) -> trim(row.get("stored_hash", String.class)))
            .one()
            .switchIfEmpty(storageError("Документ пробного запуска не записан"))
            .flatMap(storedHash -> storedHash.equals(expectedHash)
                ? Mono.just(value)
                : Mono.error(new CanaryException(
                    CanaryFailureCode.STORAGE_REJECTED,
                    "Хранилище вернуло другую контрольную сумму")));
    }

    private CanaryPlan readPlan(String json) {
        try {
            return mapper.readValue(json, CanaryPlan.class);
        } catch (JsonProcessingException error) {
            throw new CanaryException(
                CanaryFailureCode.STORAGE_REJECTED,
                "Не удалось прочитать сохранённый план пробного запуска", error);
        }
    }

    private RollbackCommand readRollbackCommand(String json) {
        try {
            RollbackCommand command = mapper.readValue(json, RollbackCommand.class);
            if (!hashing.rollbackCommandHash(command).equals(command.commandHash())) {
                throw new CanaryException(
                    CanaryFailureCode.INTEGRITY_MISMATCH,
                    "Сохранённая команда отката повреждена");
            }
            return command;
        } catch (JsonProcessingException error) {
            throw new CanaryException(
                CanaryFailureCode.STORAGE_REJECTED,
                "Сохранённая команда отката не читается", error);
        }
    }

    private DatabaseClient.GenericExecuteSpec bindNullable(
        DatabaseClient.GenericExecuteSpec spec,
        String name,
        Object value,
        Class<?> type
    ) {
        return value == null ? spec.bindNull(name, type) : spec.bind(name, value);
    }

    private <T> Mono<T> storageError(String message) {
        return Mono.error(new CanaryException(CanaryFailureCode.STORAGE_REJECTED, message));
    }

    private long requiredLong(Long value) {
        if (value == null || value < 1) {
            throw new CanaryException(CanaryFailureCode.STORAGE_REJECTED,
                "Хранилище не вернуло номер события");
        }
        return value;
    }

    private String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private Throwable mapFailure(Throwable error) {
        if (error instanceof CanaryException) {
            return error;
        }
        R2dbcException database = findDatabaseError(error);
        if (database != null && "23505".equals(database.getSqlState())) {
            return new CanaryException(
                CanaryFailureCode.IDEMPOTENCY_CONFLICT,
                "Ключ повтора пробного запуска использован с другим содержимым", error);
        }
        return new CanaryException(
            CanaryFailureCode.STORAGE_REJECTED,
            "PostgreSQL отклонил документ пробного запуска", error);
    }

    private R2dbcException findDatabaseError(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof R2dbcException database) {
                return database;
            }
            current = current.getCause();
        }
        return null;
    }
}
