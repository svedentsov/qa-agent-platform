package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenPipelineRunPort;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.CONFLICT;

/** PostgreSQL single-writer projection for Golden pipeline progress. */
@Repository
public class PostgresPushGoldenPipelineRunRepository
    implements PushGoldenPipelineRunPort {

    private record RunRow(
        UUID id,
        UUID projectId,
        UUID programId,
        String configurationFingerprint,
        String requestFingerprint,
        String idempotencyKeyHash,
        String stage,
        int stageRank,
        String status,
        int stageCompleted,
        int stageRequired,
        int sourceItemCount,
        int packetCount,
        String currentEvaluatorCode,
        String failureCode,
        String workerId,
        UUID fencingToken,
        long fenceGeneration,
        Instant leaseUntil,
        Instant heartbeatAt,
        long revision,
        Instant startedAt,
        Instant updatedAt,
        Instant completedAt
    ) {
    }

    private final DatabaseClient database;
    private final TransactionalOperator transactions;

    public PostgresPushGoldenPipelineRunRepository(
        DatabaseClient database,
        ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(transactionManager, "transactionManager")
        );
    }

    @Override
    public Mono<Run> startOrResume(StartCommand command) {
        Objects.requireNonNull(command, "command");
        return transactions.transactional(Mono.defer(() -> insert(command)
            .flatMap(inserted -> inserted
                ? seedDatasets(command)
                    .then(insertEvent(command.runId()))
                    .then(findById(command.projectId(), command.runId()))
                : resume(command))
        ));
    }

    @Override
    public Mono<Run> heartbeat(HeartbeatCommand command) {
        Objects.requireNonNull(command, "command");
        return transactions.transactional(Mono.defer(() -> updateRun(command)
            .switchIfEmpty(Mono.error(conflict(
                "GOLDEN_PIPELINE_HEARTBEAT_STALE_OR_FENCED"
            )))
            .flatMap(updated -> Flux.fromIterable(command.datasets())
                .concatMap(dataset -> upsertDataset(command, dataset)
                    .filter(count -> count == 1)
                    .switchIfEmpty(Mono.error(conflict(
                        "GOLDEN_PIPELINE_DATASET_PROGRESS_INVALID"
                    ))))
                .then(insertEvent(command.runId()))
                .then(findById(command.projectId(), command.runId())))));
    }

    @Override
    public Mono<Run> find(UUID projectId, UUID runId) {
        return findById(projectId, runId);
    }

    @Override
    public Mono<Run> findLatest(UUID projectId, UUID programId) {
        return database.sql(RUN_SELECT + """
                 WHERE run.project_id = :projectId
                   AND run.program_id = :programId
                 ORDER BY CASE WHEN run.status = 'RUNNING' THEN 0 ELSE 1 END,
                          run.started_at DESC, run.id
                 LIMIT 1
                """)
            .bind("projectId", projectId)
            .bind("programId", programId)
            .map((row, ignored) -> runRow(row))
            .one()
            .flatMap(row -> assemble(row, false));
    }

    @Override
    public Flux<Run> listHistory(
        UUID projectId,
        UUID programId,
        int limit
    ) {
        return database.sql(RUN_SELECT + """
                 WHERE run.project_id = :projectId
                   AND run.program_id = :programId
                   AND run.status <> 'RUNNING'
                 ORDER BY run.started_at DESC, run.id
                 LIMIT :limit
                """)
            .bind("projectId", projectId)
            .bind("programId", programId)
            .bind("limit", limit)
            .map((row, ignored) -> runRow(row))
            .all()
            .concatMap(row -> assemble(row, false));
    }

    private Mono<Boolean> insert(StartCommand command) {
        return database.sql("""
                INSERT INTO push_quality_golden_pipeline_runs (
                    id, project_id, program_id, configuration_fingerprint,
                    request_fingerprint, idempotency_key_hash,
                    stage, stage_rank, status, stage_completed,
                    stage_required, source_item_count, packet_count,
                    worker_id, fencing_token, fence_generation,
                    lease_until, heartbeat_at, revision,
                    started_at, updated_at
                )
                SELECT :runId, program.project_id, program.id,
                       :configurationFingerprint, :requestFingerprint,
                       :idempotencyKeyHash, 'REGISTRY', 0, 'RUNNING', 0,
                       :requiredDatasets, 0, 0, :workerId, :fencingToken,
                       nextval('push_quality_golden_pipeline_fence_generation'),
                       :leaseUntil, :observedAt, 1, :observedAt, :observedAt
                  FROM push_quality_golden_programs program
                 WHERE program.project_id = :projectId
                   AND program.id = :programId
                   AND program.status <> 'CANCELLED'
                   AND (SELECT count(*)
                          FROM push_quality_golden_datasets dataset
                         WHERE dataset.project_id = program.project_id
                           AND dataset.program_id = program.id
                           AND dataset.status <> 'CANCELLED')
                       = :requiredDatasets
                ON CONFLICT DO NOTHING
                """)
            .bind("runId", command.runId())
            .bind("projectId", command.projectId())
            .bind("programId", command.programId())
            .bind("configurationFingerprint",
                command.configurationFingerprint())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("requiredDatasets", command.requiredDatasets())
            .bind("workerId", command.workerId())
            .bind("fencingToken", command.fencingToken())
            .bind("leaseUntil", at(command.leaseUntil()))
            .bind("observedAt", at(command.observedAt()))
            .fetch().rowsUpdated()
            .map(count -> count == 1);
    }

    private Mono<Void> seedDatasets(StartCommand command) {
        return database.sql("""
                INSERT INTO push_quality_golden_pipeline_run_datasets (
                    run_id, project_id, golden_dataset_id, evaluator_code,
                    stage, stage_rank, status, completed_count,
                    required_count, revision, updated_at
                )
                SELECT :runId, dataset.project_id, dataset.id,
                       dataset.evaluator_code, 'REGISTRY', 0, 'PENDING',
                       0, 1, 1, :observedAt
                  FROM push_quality_golden_datasets dataset
                 WHERE dataset.project_id = :projectId
                   AND dataset.program_id = :programId
                   AND dataset.status <> 'CANCELLED'
                 ORDER BY dataset.evaluator_code, dataset.id
                """)
            .bind("runId", command.runId())
            .bind("projectId", command.projectId())
            .bind("programId", command.programId())
            .bind("observedAt", at(command.observedAt()))
            .fetch().rowsUpdated()
            .filter(count -> count == command.requiredDatasets())
            .switchIfEmpty(Mono.error(conflict(
                "GOLDEN_PIPELINE_DATASET_CARDINALITY_CHANGED"
            )))
            .then();
    }

    private Mono<Run> resume(StartCommand command) {
        return findByIdempotency(
                command.projectId(), command.idempotencyKeyHash()
            )
            .switchIfEmpty(Mono.error(conflict(
                "GOLDEN_PIPELINE_ALREADY_RUNNING"
            )))
            .flatMap(existing -> {
                if (!existing.id().equals(command.runId())
                    || !existing.programId().equals(command.programId())
                    || !existing.configurationFingerprint().equals(
                        command.configurationFingerprint())
                    || !existing.requestFingerprint().equals(
                        command.requestFingerprint())) {
                    return Mono.error(conflict(
                        "GOLDEN_PIPELINE_IDEMPOTENCY_MISMATCH"
                    ));
                }
                if (!"RUNNING".equals(existing.status())) {
                    return assemble(existing, true);
                }
                if (existing.leaseUntil().isAfter(command.observedAt())) {
                    if (!existing.workerId().equals(command.workerId())) {
                        return Mono.error(conflict(
                            "GOLDEN_PIPELINE_LEASE_OWNED"
                        ));
                    }
                    return assemble(existing, true);
                }
                return reclaim(command, existing.revision())
                    .switchIfEmpty(Mono.error(conflict(
                        "GOLDEN_PIPELINE_RECLAIM_RACED"
                    )))
                    .flatMap(reclaimed -> insertEvent(reclaimed.id())
                        .then(assemble(reclaimed, true)));
            });
    }

    private Mono<RunRow> reclaim(StartCommand command, long revision) {
        return database.sql("""
                UPDATE push_quality_golden_pipeline_runs run
                   SET worker_id = :workerId,
                       fencing_token = :fencingToken,
                       fence_generation = nextval(
                           'push_quality_golden_pipeline_fence_generation'
                       ),
                       lease_until = :leaseUntil,
                       heartbeat_at = :observedAt,
                       updated_at = :observedAt,
                       revision = revision + 1
                 WHERE run.id = :runId
                   AND run.project_id = :projectId
                   AND run.program_id = :programId
                   AND run.status = 'RUNNING'
                   AND run.revision = :revision
                   AND run.lease_until <= :observedAt
                RETURNING run.*
                """)
            .bind("workerId", command.workerId())
            .bind("fencingToken", command.fencingToken())
            .bind("leaseUntil", at(command.leaseUntil()))
            .bind("observedAt", at(command.observedAt()))
            .bind("runId", command.runId())
            .bind("projectId", command.projectId())
            .bind("programId", command.programId())
            .bind("revision", revision)
            .map((row, ignored) -> runRow(row))
            .one();
    }

    private Mono<RunRow> updateRun(HeartbeatCommand command) {
        DatabaseClient.GenericExecuteSpec update = database.sql("""
                UPDATE push_quality_golden_pipeline_runs run
                   SET stage = :stage,
                       stage_rank = :stageRank,
                       status = :status,
                       stage_completed = :stageCompleted,
                       stage_required = :stageRequired,
                       source_item_count = :sourceItemCount,
                       packet_count = :packetCount,
                       current_evaluator_code = :currentEvaluatorCode,
                       failure_code = :failureCode,
                       lease_until = :leaseUntil,
                       heartbeat_at = :observedAt,
                       updated_at = :observedAt,
                       completed_at = CASE WHEN :status = 'RUNNING'
                           THEN NULL ELSE :observedAt END,
                       revision = revision + 1
                 WHERE run.id = :runId
                   AND run.project_id = :projectId
                   AND run.status = 'RUNNING'
                   AND run.revision = :expectedRevision
                   AND run.worker_id = :workerId
                   AND run.fencing_token = :fencingToken
                   AND run.fence_generation = :fenceGeneration
                   AND run.lease_until > :observedAt
                   AND :stageRank >= run.stage_rank
                   AND (:stageRank > run.stage_rank
                        OR :stageCompleted >= run.stage_completed)
                   AND (:stageRank > run.stage_rank
                        OR :stageRequired >= run.stage_required)
                   AND :sourceItemCount >= run.source_item_count
                   AND :packetCount >= run.packet_count
                RETURNING run.*
                """);
        update = update.bind("stage", command.stage())
            .bind("stageRank", command.stageRank())
            .bind("status", command.status())
            .bind("stageCompleted", command.stageCompleted())
            .bind("stageRequired", command.stageRequired())
            .bind("sourceItemCount", command.sourceItemCount())
            .bind("packetCount", command.packetCount())
            .bind("leaseUntil", at(command.leaseUntil()))
            .bind("observedAt", at(command.observedAt()))
            .bind("runId", command.runId())
            .bind("projectId", command.projectId())
            .bind("expectedRevision", command.expectedRevision())
            .bind("workerId", command.workerId())
            .bind("fencingToken", command.fencingToken())
            .bind("fenceGeneration", command.fenceGeneration());
        update = bindNullable(
            update, "currentEvaluatorCode",
            command.currentEvaluatorCode(), String.class
        );
        update = bindNullable(
            update, "failureCode", command.failureCode(), String.class
        );
        return update.map((row, ignored) -> runRow(row)).one();
    }

    private Mono<Long> upsertDataset(
        HeartbeatCommand command,
        DatasetProgress dataset
    ) {
        DatabaseClient.GenericExecuteSpec upsert = database.sql("""
                INSERT INTO push_quality_golden_pipeline_run_datasets (
                    run_id, project_id, golden_dataset_id, evaluator_code,
                    stage, stage_rank, status, completed_count,
                    required_count, failure_code, revision, updated_at
                )
                SELECT :runId, source.project_id, source.id,
                       source.evaluator_code, :stage, :stageRank, :status,
                       :completedCount, :requiredCount, :failureCode,
                       1, :observedAt
                  FROM push_quality_golden_datasets source
                  JOIN push_quality_golden_pipeline_runs run
                    ON run.id = :runId
                   AND run.project_id = source.project_id
                   AND run.program_id = source.program_id
                 WHERE source.project_id = :projectId
                   AND source.id = :goldenDatasetId
                   AND source.evaluator_code = :evaluatorCode
                ON CONFLICT (run_id, golden_dataset_id) DO UPDATE
                   SET stage = EXCLUDED.stage,
                       stage_rank = EXCLUDED.stage_rank,
                       status = EXCLUDED.status,
                       completed_count = EXCLUDED.completed_count,
                       required_count = EXCLUDED.required_count,
                       failure_code = EXCLUDED.failure_code,
                       revision =
                           push_quality_golden_pipeline_run_datasets.revision
                           + 1,
                       updated_at = EXCLUDED.updated_at
                 WHERE EXCLUDED.stage_rank >=
                           push_quality_golden_pipeline_run_datasets.stage_rank
                   AND (EXCLUDED.stage_rank >
                           push_quality_golden_pipeline_run_datasets.stage_rank
                        OR EXCLUDED.completed_count >=
                           push_quality_golden_pipeline_run_datasets.completed_count)
                   AND (EXCLUDED.stage_rank >
                           push_quality_golden_pipeline_run_datasets.stage_rank
                        OR EXCLUDED.required_count >=
                           push_quality_golden_pipeline_run_datasets.required_count)
                """);
        upsert = upsert.bind("runId", command.runId())
            .bind("projectId", command.projectId())
            .bind("goldenDatasetId", dataset.goldenDatasetId())
            .bind("evaluatorCode", dataset.evaluatorCode())
            .bind("stage", dataset.stage())
            .bind("stageRank", dataset.stageRank())
            .bind("status", dataset.status())
            .bind("completedCount", dataset.completedCount())
            .bind("requiredCount", dataset.requiredCount())
            .bind("observedAt", at(command.observedAt()));
        upsert = bindNullable(
            upsert, "failureCode", dataset.failureCode(), String.class
        );
        return upsert.fetch().rowsUpdated();
    }

    private Mono<Void> insertEvent(UUID runId) {
        return database.sql("""
                INSERT INTO push_quality_golden_pipeline_run_events (
                    run_id, project_id, event_sequence, stage, status,
                    stage_completed, stage_required, source_item_count,
                    packet_count, current_evaluator_code, failure_code,
                    worker_id, fence_generation, occurred_at
                )
                SELECT run.id, run.project_id, run.revision, run.stage,
                       run.status, run.stage_completed, run.stage_required,
                       run.source_item_count, run.packet_count,
                       run.current_evaluator_code, run.failure_code,
                       run.worker_id, run.fence_generation, run.updated_at
                  FROM push_quality_golden_pipeline_runs run
                 WHERE run.id = :runId
                ON CONFLICT (run_id, event_sequence) DO NOTHING
                """)
            .bind("runId", runId)
            .fetch().rowsUpdated()
            .filter(count -> count == 1)
            .switchIfEmpty(Mono.error(conflict(
                "GOLDEN_PIPELINE_EVENT_CONFLICT"
            )))
            .then();
    }

    private Mono<Run> findById(UUID projectId, UUID runId) {
        return database.sql(RUN_SELECT + """
                 WHERE run.project_id = :projectId AND run.id = :runId
                """)
            .bind("projectId", projectId)
            .bind("runId", runId)
            .map((row, ignored) -> runRow(row))
            .one()
            .flatMap(row -> assemble(row, false));
    }

    private Mono<RunRow> findByIdempotency(
        UUID projectId,
        String idempotencyKeyHash
    ) {
        return database.sql(RUN_SELECT + """
                 WHERE run.project_id = :projectId
                   AND run.idempotency_key_hash = :idempotencyKeyHash
                """)
            .bind("projectId", projectId)
            .bind("idempotencyKeyHash", idempotencyKeyHash)
            .map((row, ignored) -> runRow(row))
            .one();
    }

    private Mono<Run> assemble(RunRow row, boolean replayed) {
        return listDatasets(row.projectId(), row.id())
            .collectList()
            .map(datasets -> new Run(
                row.id(), row.projectId(), row.programId(),
                row.configurationFingerprint(), row.stage(), row.stageRank(),
                row.status(), row.stageCompleted(), row.stageRequired(),
                row.sourceItemCount(), row.packetCount(),
                row.currentEvaluatorCode(), row.failureCode(), row.workerId(),
                row.fencingToken(), row.fenceGeneration(), row.leaseUntil(),
                row.heartbeatAt(), row.revision(), row.startedAt(),
                row.updatedAt(), row.completedAt(), datasets, replayed
            ));
    }

    private Flux<DatasetProgress> listDatasets(UUID projectId, UUID runId) {
        return database.sql("""
                SELECT progress.*
                  FROM push_quality_golden_pipeline_run_datasets progress
                 WHERE progress.project_id = :projectId
                   AND progress.run_id = :runId
                 ORDER BY progress.evaluator_code,
                          progress.golden_dataset_id
                """)
            .bind("projectId", projectId)
            .bind("runId", runId)
            .map((row, ignored) -> new DatasetProgress(
                required(row, "golden_dataset_id", UUID.class),
                required(row, "evaluator_code", String.class),
                required(row, "stage", String.class),
                number(row, "stage_rank"),
                required(row, "status", String.class),
                number(row, "completed_count"),
                number(row, "required_count"),
                row.get("failure_code", String.class),
                required(row, "revision", Long.class),
                instant(row, "updated_at")
            )).all();
    }

    private static RunRow runRow(Row row) {
        return new RunRow(
            required(row, "id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "program_id", UUID.class),
            required(row, "configuration_fingerprint", String.class),
            required(row, "request_fingerprint", String.class),
            required(row, "idempotency_key_hash", String.class),
            required(row, "stage", String.class), number(row, "stage_rank"),
            required(row, "status", String.class),
            number(row, "stage_completed"), number(row, "stage_required"),
            number(row, "source_item_count"), number(row, "packet_count"),
            row.get("current_evaluator_code", String.class),
            row.get("failure_code", String.class),
            required(row, "worker_id", String.class),
            required(row, "fencing_token", UUID.class),
            required(row, "fence_generation", Long.class),
            instant(row, "lease_until"), instant(row, "heartbeat_at"),
            required(row, "revision", Long.class),
            instant(row, "started_at"), instant(row, "updated_at"),
            nullableInstant(row, "completed_at")
        );
    }

    private static final String RUN_SELECT = """
        SELECT run.*
          FROM push_quality_golden_pipeline_runs run
        """;

    private static PushQualityFailure conflict(String code) {
        return new PushQualityFailure(CONFLICT, code);
    }

    private static int number(Row row, String column) {
        Number value = row.get(column, Number.class);
        if (value == null) throw new IllegalStateException(column + " missing");
        return value.intValue();
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        return Objects.requireNonNull(row.get(column, type), column);
    }

    private static Instant instant(Row row, String column) {
        return required(row, column, OffsetDateTime.class).toInstant();
    }

    private static Instant nullableInstant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static OffsetDateTime at(Instant value) {
        return OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private static <T> DatabaseClient.GenericExecuteSpec bindNullable(
        DatabaseClient.GenericExecuteSpec spec,
        String name,
        T value,
        Class<T> type
    ) {
        return value == null ? spec.bindNull(name, type) : spec.bind(name, value);
    }
}
