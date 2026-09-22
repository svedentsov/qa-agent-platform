package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenPipelineStageStatePort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenPipelineStageStatePort.Attempt;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenPipelineStageStatePort.Stage;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenPipelineStageStatePort.State;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.Lease;

/** PostgreSQL implementation of the durable, content-free native stage journal. */
@Repository
public class PostgresPushGoldenPipelineStageStateRepository
    implements PushGoldenPipelineStageStatePort {
    private final DatabaseClient database;
    private final TransactionalOperator transactions;

    public PostgresPushGoldenPipelineStageStateRepository(
        DatabaseClient database,
        ReactiveTransactionManager manager
    ) {
        this.database = database;
        this.transactions = TransactionalOperator.create(manager);
    }

    @Override
    public Mono<Void> bindInputSnapshot(Lease lease, UUID goldenDatasetId) {
        if (lease == null || goldenDatasetId == null) {
            return Mono.error(failure("GOLDEN_PIPELINE_STAGE_SNAPSHOT_INVALID"));
        }
        return transactions.transactional(lock(lease, goldenDatasetId)
            .then(requireOwner(lease))
            .then(bindImports(lease, goldenDatasetId))
            .then(bindSources(lease, goldenDatasetId))
            .then(requireCompleteSnapshot(lease, goldenDatasetId)));
    }

    @Override
    public Mono<Attempt> start(
        Lease lease,
        UUID goldenDatasetId,
        Stage stage,
        String inputSha256
    ) {
        if (lease == null || goldenDatasetId == null || stage == null || !isHash(inputSha256)) {
            return Mono.error(failure("GOLDEN_PIPELINE_STAGE_START_INVALID"));
        }
        String logicalOperation = stageOperationHash(lease, goldenDatasetId, stage, inputSha256);
        return transactions.transactional(lock(lease, goldenDatasetId)
            .then(requireOwner(lease))
            .then(latest(lease, goldenDatasetId, stage).map(Optional::of).defaultIfEmpty(Optional.empty()))
            .flatMap(existing -> nextAttempt(
                lease, goldenDatasetId, stage, inputSha256, logicalOperation, existing.orElse(null)
            ))
            .flatMap(attempt -> switch (attempt.state()) {
                case PENDING -> appendEvent(attempt).then(claim(lease, attempt))
                    .flatMap(claimed -> appendEvent(claimed).thenReturn(claimed));
                case IN_FLIGHT -> attempt.leaseUntil().isAfter(Instant.now())
                    ? appendEvent(attempt).thenReturn(attempt)
                    : Mono.error(failure("GOLDEN_PIPELINE_STAGE_LEASE_EXPIRED"));
                case SUCCEEDED -> appendEvent(attempt).thenReturn(attempt);
                default -> Mono.error(failure("GOLDEN_PIPELINE_STAGE_START_STATE_INVALID"));
            }));
    }

    @Override
    public Mono<Void> heartbeat(Lease lease, UUID goldenDatasetId) {
        if (lease == null || goldenDatasetId == null) {
            return Mono.error(failure("GOLDEN_PIPELINE_STAGE_HEARTBEAT_INVALID"));
        }
        return transactions.transactional(lock(lease, goldenDatasetId)
            .then(requireOwner(lease))
            .then(database.sql("""
                UPDATE push_quality_golden_pipeline_stage_attempts attempt
                   SET lease_until=run.lease_until, heartbeat_at=clock_timestamp(),
                       revision=attempt.revision+1, updated_at=clock_timestamp()
                  FROM push_quality_golden_pipeline_runs run
                 WHERE attempt.run_id=:run AND attempt.golden_dataset_id=:dataset
                   AND attempt.state='IN_FLIGHT' AND attempt.worker_id=:worker
                   AND attempt.fencing_token=:token AND attempt.fence_generation=:generation
                   AND run.id=attempt.run_id AND run.project_id=:project AND run.program_id=:program
                   AND run.status='RUNNING' AND run.worker_id=:worker
                   AND run.fencing_token=:token AND run.fence_generation=:generation
                   AND run.lease_until>clock_timestamp()
                """)
                .bind("run", lease.runId())
                .bind("dataset", goldenDatasetId)
                .bind("project", lease.projectId())
                .bind("program", lease.programId())
                .bind("worker", lease.workerId())
                .bind("token", lease.fencingToken())
                .bind("generation", lease.fenceGeneration())
                .fetch().rowsUpdated().then()));
    }

    @Override
    public Mono<Attempt> succeed(
        Lease lease,
        UUID goldenDatasetId,
        Stage stage,
        int attempt,
        String outputSha256
    ) {
        if (!validMutation(lease, goldenDatasetId, stage, attempt) || !isHash(outputSha256)) {
            return Mono.error(failure("GOLDEN_PIPELINE_STAGE_SUCCESS_INVALID"));
        }
        return transactions.transactional(lock(lease, goldenDatasetId)
            .then(requireOwner(lease))
            .then(findAttempt(lease, goldenDatasetId, stage, attempt))
            .flatMap(current -> {
                if (current.state() == State.SUCCEEDED && outputSha256.equals(current.outputSha256())) {
                    return appendEvent(current).thenReturn(current);
                }
                if (current.state() != State.IN_FLIGHT) {
                    return Mono.error(failure("GOLDEN_PIPELINE_STAGE_SUCCESS_CONFLICT"));
                }
                return updateTerminal(lease, goldenDatasetId, stage, attempt, State.SUCCEEDED, outputSha256, null)
                    .flatMap(value -> appendEvent(value).thenReturn(value));
            }));
    }

    @Override
    public Mono<Attempt> fail(
        Lease lease,
        UUID goldenDatasetId,
        Stage stage,
        int attempt,
        String failureCode
    ) {
        if (!validMutation(lease, goldenDatasetId, stage, attempt) || !isFailureCode(failureCode)) {
            return Mono.error(failure("GOLDEN_PIPELINE_STAGE_FAILURE_INVALID"));
        }
        return transactions.transactional(lock(lease, goldenDatasetId)
            .then(requireOwner(lease))
            .then(findAttempt(lease, goldenDatasetId, stage, attempt))
            .flatMap(current -> {
                if (current.state() == State.FAILED && failureCode.equals(current.failureCode())) {
                    return appendEvent(current).thenReturn(current);
                }
                if (current.state() != State.IN_FLIGHT) {
                    return Mono.error(failure("GOLDEN_PIPELINE_STAGE_FAILURE_CONFLICT"));
                }
                return updateTerminal(lease, goldenDatasetId, stage, attempt, State.FAILED, null, failureCode)
                    .flatMap(value -> appendEvent(value).thenReturn(value));
            }));
    }

    @Override
    public Mono<Attempt> recoverExpiredAsUnknown(
        Lease lease,
        UUID goldenDatasetId,
        Stage stage,
        int attempt,
        String failureCode
    ) {
        if (!validMutation(lease, goldenDatasetId, stage, attempt) || !isFailureCode(failureCode)) {
            return Mono.error(failure("GOLDEN_PIPELINE_STAGE_RECOVERY_INVALID"));
        }
        return transactions.transactional(lock(lease, goldenDatasetId)
            .then(database.sql("""
                UPDATE push_quality_golden_pipeline_stage_attempts attempt
                   SET state='UNKNOWN', failure_code=:failure,
                       worker_id=:worker, fencing_token=:token, fence_generation=:generation,
                       lease_until=run.lease_until, heartbeat_at=clock_timestamp(),
                       completed_at=clock_timestamp(), revision=attempt.revision+1,
                       updated_at=clock_timestamp()
                  FROM push_quality_golden_pipeline_runs run
                 WHERE attempt.run_id=:run AND attempt.golden_dataset_id=:dataset
                   AND attempt.stage=:stage AND attempt.attempt=:attempt
                   AND attempt.state='IN_FLIGHT' AND attempt.lease_until<=clock_timestamp()
                   AND run.id=attempt.run_id AND run.project_id=:project AND run.program_id=:program
                   AND run.status='RUNNING' AND run.worker_id=:worker
                   AND run.fencing_token=:token AND run.fence_generation=:generation
                   AND run.lease_until>clock_timestamp()
                RETURNING attempt.*
                """)
                .bind("run", lease.runId())
                .bind("dataset", goldenDatasetId)
                .bind("stage", stage.name())
                .bind("attempt", attempt)
                .bind("failure", failureCode)
                .bind("project", lease.projectId())
                .bind("program", lease.programId())
                .bind("worker", lease.workerId())
                .bind("token", lease.fencingToken())
                .bind("generation", lease.fenceGeneration())
                .map((row, ignored) -> attempt(row))
                .one()
                .switchIfEmpty(Mono.error(failure("GOLDEN_PIPELINE_STAGE_RECOVERY_FENCED"))))
            .flatMap(value -> appendEvent(value).thenReturn(value)));
    }

    @Override
    public Mono<Attempt> reclaimExpired(
        Lease lease,
        UUID goldenDatasetId,
        Stage stage,
        int attempt
    ) {
        if (!validMutation(lease, goldenDatasetId, stage, attempt)) {
            return Mono.error(failure("GOLDEN_PIPELINE_STAGE_RECLAIM_INVALID"));
        }
        return transactions.transactional(lock(lease, goldenDatasetId)
            .then(database.sql("""
                UPDATE push_quality_golden_pipeline_stage_attempts attempt
                   SET worker_id=:worker, fencing_token=:token, fence_generation=:generation,
                       lease_until=run.lease_until, heartbeat_at=clock_timestamp(),
                       revision=attempt.revision+1, updated_at=clock_timestamp()
                  FROM push_quality_golden_pipeline_runs run
                 WHERE attempt.run_id=:run AND attempt.golden_dataset_id=:dataset
                   AND attempt.stage=:stage AND attempt.attempt=:attempt
                   AND attempt.state='IN_FLIGHT' AND attempt.lease_until<=clock_timestamp()
                   AND attempt.fence_generation<:generation
                   AND run.id=attempt.run_id AND run.project_id=:project AND run.program_id=:program
                   AND run.status='RUNNING' AND run.worker_id=:worker
                   AND run.fencing_token=:token AND run.fence_generation=:generation
                   AND run.lease_until>clock_timestamp()
                RETURNING attempt.*
                """)
                .bind("run", lease.runId())
                .bind("dataset", goldenDatasetId)
                .bind("stage", stage.name())
                .bind("attempt", attempt)
                .bind("project", lease.projectId())
                .bind("program", lease.programId())
                .bind("worker", lease.workerId())
                .bind("token", lease.fencingToken())
                .bind("generation", lease.fenceGeneration())
                .map((row, ignored) -> attempt(row))
                .one()
                .switchIfEmpty(Mono.error(failure("GOLDEN_PIPELINE_STAGE_RECLAIM_FENCED"))))
            .flatMap(value -> appendEvent(value).thenReturn(value)));
    }

    @Override
    public Flux<Attempt> history(Lease lease, UUID goldenDatasetId) {
        if (lease == null || goldenDatasetId == null) {
            return Flux.error(failure("GOLDEN_PIPELINE_STAGE_HISTORY_INVALID"));
        }
        return database.sql("""
            SELECT attempt.*
              FROM push_quality_golden_pipeline_stage_attempts attempt
              JOIN push_quality_golden_pipeline_runs run ON run.id=attempt.run_id
             WHERE attempt.run_id=:run AND attempt.project_id=:project
               AND attempt.golden_dataset_id=:dataset AND run.program_id=:program
             ORDER BY attempt.stage_rank,attempt.stage,attempt.attempt
            """)
            .bind("run", lease.runId())
            .bind("project", lease.projectId())
            .bind("dataset", goldenDatasetId)
            .bind("program", lease.programId())
            .map((row, ignored) -> attempt(row))
            .all();
    }

    private Mono<Attempt> nextAttempt(
        Lease lease,
        UUID goldenDatasetId,
        Stage stage,
        String inputSha256,
        String logicalOperation,
        Attempt existing
    ) {
        if (existing == null) {
            return insertPending(lease, goldenDatasetId, stage, 1, logicalOperation, inputSha256);
        }
        if (!existing.logicalOperationSha256().equals(logicalOperation)
            || !existing.inputSha256().equals(inputSha256)) {
            return Mono.error(failure("GOLDEN_PIPELINE_STAGE_INPUT_DRIFT"));
        }
        return switch (existing.state()) {
            case SUCCEEDED -> Mono.just(existing);
            case UNKNOWN -> Mono.error(failure("GOLDEN_PIPELINE_STAGE_UNKNOWN_REQUIRES_RESOLUTION"));
            case IN_FLIGHT -> sameOwner(lease, existing)
                ? Mono.just(existing)
                : Mono.error(failure("GOLDEN_PIPELINE_STAGE_IN_FLIGHT"));
            case PENDING -> Mono.just(existing);
            case FAILED -> existing.attempt() >= 5
                ? Mono.error(failure("GOLDEN_PIPELINE_STAGE_ATTEMPTS_EXHAUSTED"))
                : insertPending(lease, goldenDatasetId, stage, existing.attempt() + 1, logicalOperation, inputSha256);
        };
    }

    private Mono<Attempt> insertPending(
        Lease lease,
        UUID goldenDatasetId,
        Stage stage,
        int ordinal,
        String logicalOperation,
        String inputSha256
    ) {
        return database.sql("""
            INSERT INTO push_quality_golden_pipeline_stage_attempts(
                run_id,golden_dataset_id,project_id,evaluator_code,stage,stage_rank,attempt,state,
                logical_operation_sha256,input_sha256
            )
            SELECT run.id,dataset.golden_dataset_id,run.project_id,dataset.evaluator_code,
                   :stage,:rank,:attempt,'PENDING',:logical,:input
              FROM push_quality_golden_pipeline_runs run
              JOIN push_quality_golden_pipeline_run_datasets dataset
                ON dataset.run_id=run.id AND dataset.project_id=run.project_id
             WHERE run.id=:run AND run.project_id=:project AND run.program_id=:program
               AND dataset.golden_dataset_id=:dataset AND run.status='RUNNING'
               AND run.worker_id=:worker AND run.fencing_token=:token
               AND run.fence_generation=:generation AND run.lease_until>clock_timestamp()
            RETURNING *
            """)
            .bind("run", lease.runId())
            .bind("project", lease.projectId())
            .bind("program", lease.programId())
            .bind("dataset", goldenDatasetId)
            .bind("stage", stage.name())
            .bind("rank", stage.rank())
            .bind("attempt", ordinal)
            .bind("logical", logicalOperation)
            .bind("input", inputSha256)
            .bind("worker", lease.workerId())
            .bind("token", lease.fencingToken())
            .bind("generation", lease.fenceGeneration())
            .map((row, ignored) -> attempt(row))
            .one()
            .switchIfEmpty(Mono.error(failure("GOLDEN_PIPELINE_STAGE_INSERT_FENCED")));
    }

    private Mono<Attempt> claim(Lease lease, Attempt pending) {
        return database.sql("""
            UPDATE push_quality_golden_pipeline_stage_attempts attempt
               SET state='IN_FLIGHT', worker_id=:worker, fencing_token=:token,
                   fence_generation=:generation, lease_until=run.lease_until,
                   heartbeat_at=clock_timestamp(), revision=attempt.revision+1,
                   updated_at=clock_timestamp()
              FROM push_quality_golden_pipeline_runs run
             WHERE attempt.run_id=:run AND attempt.golden_dataset_id=:dataset
               AND attempt.stage=:stage AND attempt.attempt=:attempt AND attempt.state='PENDING'
               AND run.id=attempt.run_id AND run.project_id=:project AND run.program_id=:program
               AND run.status='RUNNING' AND run.worker_id=:worker
               AND run.fencing_token=:token AND run.fence_generation=:generation
               AND run.lease_until>clock_timestamp()
            RETURNING attempt.*
            """)
            .bind("run", lease.runId())
            .bind("dataset", pending.goldenDatasetId())
            .bind("stage", pending.stage().name())
            .bind("attempt", pending.attempt())
            .bind("project", lease.projectId())
            .bind("program", lease.programId())
            .bind("worker", lease.workerId())
            .bind("token", lease.fencingToken())
            .bind("generation", lease.fenceGeneration())
            .map((row, ignored) -> attempt(row))
            .one()
            .switchIfEmpty(Mono.error(failure("GOLDEN_PIPELINE_STAGE_CLAIM_FENCED")));
    }

    private Mono<Attempt> updateTerminal(
        Lease lease,
        UUID goldenDatasetId,
        Stage stage,
        int ordinal,
        State state,
        String outputSha256,
        String failureCode
    ) {
        DatabaseClient.GenericExecuteSpec query = database.sql("""
            UPDATE push_quality_golden_pipeline_stage_attempts attempt
               SET state=:state, output_sha256=:output, failure_code=:failure,
                   heartbeat_at=clock_timestamp(), completed_at=clock_timestamp(),
                   revision=attempt.revision+1, updated_at=clock_timestamp()
              FROM push_quality_golden_pipeline_runs run
             WHERE attempt.run_id=:run AND attempt.golden_dataset_id=:dataset
               AND attempt.stage=:stage AND attempt.attempt=:attempt AND attempt.state='IN_FLIGHT'
               AND run.id=attempt.run_id AND run.project_id=:project AND run.program_id=:program
               AND run.status='RUNNING' AND run.worker_id=:worker
               AND run.fencing_token=:token AND run.fence_generation=:generation
               AND run.lease_until>clock_timestamp() AND attempt.lease_until>clock_timestamp()
            RETURNING attempt.*
            """)
            .bind("state", state.name())
            .bind("run", lease.runId())
            .bind("dataset", goldenDatasetId)
            .bind("stage", stage.name())
            .bind("attempt", ordinal)
            .bind("project", lease.projectId())
            .bind("program", lease.programId())
            .bind("worker", lease.workerId())
            .bind("token", lease.fencingToken())
            .bind("generation", lease.fenceGeneration());
        query = nullable(query, "output", outputSha256, String.class);
        query = nullable(query, "failure", failureCode, String.class);
        return query.map((row, ignored) -> attempt(row)).one()
            .switchIfEmpty(Mono.error(failure("GOLDEN_PIPELINE_STAGE_TERMINAL_FENCED")));
    }

    private Mono<Void> bindImports(Lease lease, UUID goldenDatasetId) {
        return database.sql("""
            INSERT INTO push_quality_golden_pipeline_import_bindings(
                run_id,golden_dataset_id,project_id,evaluator_code,import_id,artifact_sha256,
                import_manifest_hash,row_count,binding_sha256
            )
            SELECT run.id,dataset.golden_dataset_id,run.project_id,dataset.evaluator_code,
                   imported.id,imported.artifact_sha256,imported.import_manifest_hash,imported.row_count,
                   encode(digest(concat_ws('|','golden-stage-import-binding-v1',run.id::TEXT,
                       dataset.golden_dataset_id::TEXT,imported.id::TEXT,imported.artifact_sha256,
                       imported.import_manifest_hash,imported.row_count::TEXT),'sha256'),'hex')
              FROM push_quality_golden_pipeline_runs run
              JOIN push_quality_golden_pipeline_run_datasets dataset
                ON dataset.run_id=run.id AND dataset.project_id=run.project_id
              JOIN push_quality_golden_dataset_imports imported
                ON imported.golden_dataset_id=dataset.golden_dataset_id
               AND imported.project_id=dataset.project_id AND imported.evaluator_code=dataset.evaluator_code
             WHERE run.id=:run AND run.project_id=:project AND run.program_id=:program
               AND dataset.golden_dataset_id=:dataset AND run.status='RUNNING'
               AND run.worker_id=:worker AND run.fencing_token=:token
               AND run.fence_generation=:generation AND run.lease_until>clock_timestamp()
            ON CONFLICT (run_id,golden_dataset_id,import_id) DO NOTHING
            """)
            .bind("run", lease.runId())
            .bind("project", lease.projectId())
            .bind("program", lease.programId())
            .bind("dataset", goldenDatasetId)
            .bind("worker", lease.workerId())
            .bind("token", lease.fencingToken())
            .bind("generation", lease.fenceGeneration())
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> bindSources(Lease lease, UUID goldenDatasetId) {
        return database.sql("""
            INSERT INTO push_quality_golden_pipeline_source_bindings(
                run_id,golden_dataset_id,project_id,evaluator_code,import_id,source_item_id,ordinal,
                content_sha256,normalized_sha256,semantic_fingerprint,template_family_fingerprint,binding_sha256
            )
            SELECT run.id,dataset.golden_dataset_id,run.project_id,dataset.evaluator_code,
                   source.import_id,source.id,source.ordinal,source.content_sha256,source.normalized_sha256,
                   source.semantic_fingerprint,source.template_family_fingerprint,
                   encode(digest(concat_ws('|','golden-stage-source-binding-v1',run.id::TEXT,
                       dataset.golden_dataset_id::TEXT,source.import_id::TEXT,source.id::TEXT,
                       source.ordinal::TEXT,source.content_sha256,source.normalized_sha256,
                       source.semantic_fingerprint,source.template_family_fingerprint),'sha256'),'hex')
              FROM push_quality_golden_pipeline_runs run
              JOIN push_quality_golden_pipeline_run_datasets dataset
                ON dataset.run_id=run.id AND dataset.project_id=run.project_id
              JOIN push_quality_golden_dataset_source_items source
                ON source.golden_dataset_id=dataset.golden_dataset_id
               AND source.project_id=dataset.project_id AND source.evaluator_code=dataset.evaluator_code
              JOIN push_quality_golden_pipeline_import_bindings binding
                ON binding.run_id=run.id AND binding.golden_dataset_id=dataset.golden_dataset_id
               AND binding.import_id=source.import_id
             WHERE run.id=:run AND run.project_id=:project AND run.program_id=:program
               AND dataset.golden_dataset_id=:dataset AND run.status='RUNNING'
               AND run.worker_id=:worker AND run.fencing_token=:token
               AND run.fence_generation=:generation AND run.lease_until>clock_timestamp()
            ON CONFLICT (run_id,golden_dataset_id,source_item_id) DO NOTHING
            """)
            .bind("run", lease.runId())
            .bind("project", lease.projectId())
            .bind("program", lease.programId())
            .bind("dataset", goldenDatasetId)
            .bind("worker", lease.workerId())
            .bind("token", lease.fencingToken())
            .bind("generation", lease.fenceGeneration())
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> requireCompleteSnapshot(Lease lease, UUID goldenDatasetId) {
        return database.sql("""
            SELECT EXISTS (
                SELECT 1
                  FROM push_quality_golden_pipeline_import_bindings binding
                 WHERE binding.run_id=:run AND binding.golden_dataset_id=:dataset
            ) AND NOT EXISTS (
                SELECT 1
                  FROM push_quality_golden_pipeline_import_bindings binding
                  LEFT JOIN push_quality_golden_pipeline_source_bindings source
                    ON source.run_id=binding.run_id
                   AND source.golden_dataset_id=binding.golden_dataset_id
                   AND source.import_id=binding.import_id
                 WHERE binding.run_id=:run AND binding.golden_dataset_id=:dataset
                 GROUP BY binding.run_id,binding.golden_dataset_id,binding.import_id,binding.row_count
                HAVING count(source.source_item_id)<>binding.row_count
            ) AS complete
            """)
            .bind("run", lease.runId())
            .bind("dataset", goldenDatasetId)
            .map((row, ignored) -> row.get("complete", Boolean.class))
            .one()
            .filter(Boolean.TRUE::equals)
            .switchIfEmpty(Mono.error(failure("GOLDEN_PIPELINE_SOURCE_BINDING_INCOMPLETE")))
            .then();
    }

    private Mono<Attempt> latest(Lease lease, UUID goldenDatasetId, Stage stage) {
        return database.sql("""
            SELECT attempt.*
              FROM push_quality_golden_pipeline_stage_attempts attempt
             WHERE attempt.run_id=:run AND attempt.project_id=:project
               AND attempt.golden_dataset_id=:dataset AND attempt.stage=:stage
             ORDER BY attempt.attempt DESC
             LIMIT 1
            """)
            .bind("run", lease.runId())
            .bind("project", lease.projectId())
            .bind("dataset", goldenDatasetId)
            .bind("stage", stage.name())
            .map((row, ignored) -> attempt(row))
            .one();
    }

    private Mono<Attempt> findAttempt(
        Lease lease,
        UUID goldenDatasetId,
        Stage stage,
        int ordinal
    ) {
        return database.sql("""
            SELECT attempt.*
              FROM push_quality_golden_pipeline_stage_attempts attempt
             WHERE attempt.run_id=:run AND attempt.project_id=:project
               AND attempt.golden_dataset_id=:dataset AND attempt.stage=:stage
               AND attempt.attempt=:attempt
            """)
            .bind("run", lease.runId())
            .bind("project", lease.projectId())
            .bind("dataset", goldenDatasetId)
            .bind("stage", stage.name())
            .bind("attempt", ordinal)
            .map((row, ignored) -> attempt(row))
            .one()
            .switchIfEmpty(Mono.error(failure("GOLDEN_PIPELINE_STAGE_ATTEMPT_NOT_FOUND")));
    }

    private Mono<Void> appendEvent(Attempt attempt) {
        return database.sql("""
            INSERT INTO push_quality_golden_pipeline_stage_events(
                run_id,golden_dataset_id,project_id,event_sequence,stage,attempt,attempt_revision,state,
                logical_operation_sha256,input_sha256,output_sha256,failure_code,worker_id,fence_generation,occurred_at
            )
            SELECT current.run_id,current.golden_dataset_id,current.project_id,
                   (SELECT coalesce(max(event_sequence),0)+1
                      FROM push_quality_golden_pipeline_stage_events event
                     WHERE event.run_id=current.run_id
                       AND event.golden_dataset_id=current.golden_dataset_id),
                   current.stage,current.attempt,current.revision,current.state,
                   current.logical_operation_sha256,current.input_sha256,current.output_sha256,
                   current.failure_code,current.worker_id,current.fence_generation,current.updated_at
              FROM push_quality_golden_pipeline_stage_attempts current
             WHERE current.run_id=:run AND current.golden_dataset_id=:dataset
               AND current.stage=:stage AND current.attempt=:attempt
               AND NOT EXISTS (
                   SELECT 1 FROM push_quality_golden_pipeline_stage_events event
                    WHERE event.run_id=current.run_id
                      AND event.golden_dataset_id=current.golden_dataset_id
                      AND event.stage=current.stage AND event.attempt=current.attempt
                      AND event.attempt_revision=current.revision
               )
            """)
            .bind("run", attempt.runId())
            .bind("dataset", attempt.goldenDatasetId())
            .bind("stage", attempt.stage().name())
            .bind("attempt", attempt.attempt())
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> requireOwner(Lease lease) {
        return database.sql("""
            SELECT 1
              FROM push_quality_golden_pipeline_runs run
             WHERE run.id=:run AND run.project_id=:project AND run.program_id=:program
               AND run.status='RUNNING' AND run.worker_id=:worker
               AND run.fencing_token=:token AND run.fence_generation=:generation
               AND run.lease_until>clock_timestamp()
            """)
            .bind("run", lease.runId())
            .bind("project", lease.projectId())
            .bind("program", lease.programId())
            .bind("worker", lease.workerId())
            .bind("token", lease.fencingToken())
            .bind("generation", lease.fenceGeneration())
            .map((row, ignored) -> 1)
            .one()
            .switchIfEmpty(Mono.error(failure("GOLDEN_PIPELINE_STAGE_OWNER_FENCED")))
            .then();
    }

    private Mono<Void> lock(Lease lease, UUID goldenDatasetId) {
        return database.sql("""
            SELECT pg_advisory_xact_lock(hashtextextended(
                :run::TEXT || ':' || :dataset::TEXT, 892
            ))
            """)
            .bind("run", lease.runId())
            .bind("dataset", goldenDatasetId)
            .fetch().rowsUpdated().then();
    }

    private static Attempt attempt(Row row) {
        return new Attempt(
            row.get("run_id", UUID.class),
            row.get("project_id", UUID.class),
            row.get("golden_dataset_id", UUID.class),
            row.get("evaluator_code", String.class),
            Stage.valueOf(row.get("stage", String.class)),
            row.get("attempt", Integer.class),
            State.valueOf(row.get("state", String.class)),
            row.get("logical_operation_sha256", String.class),
            row.get("input_sha256", String.class),
            row.get("output_sha256", String.class),
            row.get("failure_code", String.class),
            row.get("worker_id", String.class),
            row.get("fencing_token", UUID.class),
            row.get("fence_generation", Long.class),
            instant(row, "lease_until"),
            instant(row, "heartbeat_at"),
            row.get("revision", Long.class),
            instant(row, "updated_at"),
            instant(row, "completed_at")
        );
    }

    private static Instant instant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static boolean sameOwner(Lease lease, Attempt attempt) {
        return lease.workerId().equals(attempt.workerId())
            && lease.fencingToken().equals(attempt.fencingToken())
            && Long.valueOf(lease.fenceGeneration()).equals(attempt.fenceGeneration());
    }

    private static boolean validMutation(Lease lease, UUID dataset, Stage stage, int ordinal) {
        return lease != null && dataset != null && stage != null && ordinal >= 1 && ordinal <= 5;
    }

    private static boolean isHash(String value) {
        return value != null && SHA256.matcher(value).matches();
    }

    private static boolean isFailureCode(String value) {
        return value != null && FAILURE_CODE.matcher(value).matches();
    }

    private static String stageOperationHash(
        Lease lease,
        UUID goldenDatasetId,
        Stage stage,
        String inputSha256
    ) {
        return PushEvaluatorQualityPolicyService.sha256Text(
            "golden-pipeline-stage-operation-v1:" + lease.runId() + ':' + goldenDatasetId
                + ':' + stage.name() + ':' + inputSha256
        );
    }

    private static DatabaseClient.GenericExecuteSpec nullable(
        DatabaseClient.GenericExecuteSpec query,
        String name,
        Object value,
        Class<?> type
    ) {
        return value == null ? query.bindNull(name, type) : query.bind(name, value);
    }

    private static PushQualityFailure failure(String code) {
        return new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT, code);
    }
}
