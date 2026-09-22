package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenPipelineStageEvidencePort;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.Lease;

/** PostgreSQL-only reconciliation view for the native Golden stage state machine. */
@Repository
public class PostgresPushGoldenPipelineStageEvidenceRepository
    implements PushGoldenPipelineStageEvidencePort {

    private final DatabaseClient database;

    public PostgresPushGoldenPipelineStageEvidenceRepository(DatabaseClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    @Override
    public Mono<DatasetProgress> dataset(Lease lease, UUID goldenDatasetId) {
        if (lease == null || goldenDatasetId == null) {
            return Mono.error(failure("GOLDEN_PIPELINE_STAGE_EVIDENCE_INVALID"));
        }
        return database.sql("""
            SELECT progress.status AS pipeline_status,
                   progress.failure_code AS pipeline_failure_code,
                   exhaustion.failure_code AS exhaustion_failure_code,
                   golden.status AS dataset_status,
                   golden.readiness_hash,
                   wave.id AS wave_id,
                   wave.status AS wave_status,
                   wave.selection_hash AS wave_selection_hash,
                   coalesce(wave.selected_size, 0) AS selected_size,
                   coalesce(wave.adjudicated_size, 0) AS adjudicated_size
              FROM push_quality_golden_pipeline_runs run
              JOIN push_quality_golden_pipeline_run_datasets progress
                ON progress.run_id=run.id AND progress.project_id=run.project_id
              JOIN push_quality_golden_datasets golden
                ON golden.id=progress.golden_dataset_id
               AND golden.project_id=progress.project_id
               AND golden.program_id=run.program_id
              LEFT JOIN push_quality_golden_native_readiness_exhaustions exhaustion
                ON exhaustion.run_id=run.id
               AND exhaustion.golden_dataset_id=progress.golden_dataset_id
              LEFT JOIN LATERAL (
                  SELECT current.id,current.status,current.selection_hash,
                         current.selected_size,current.adjudicated_size
                    FROM push_quality_golden_dataset_waves current
                   WHERE current.project_id=golden.project_id
                     AND current.golden_dataset_id=golden.id
                   ORDER BY current.wave_number DESC,current.id DESC
                   LIMIT 1
              ) wave ON TRUE
             WHERE run.id=:run AND run.project_id=:project AND run.program_id=:program
               AND progress.golden_dataset_id=:dataset
               AND run.status='RUNNING' AND run.worker_id=:worker
               AND run.fencing_token=:token AND run.fence_generation=:generation
               AND run.lease_until>clock_timestamp()
            """)
            .bind("run", lease.runId())
            .bind("project", lease.projectId())
            .bind("program", lease.programId())
            .bind("dataset", goldenDatasetId)
            .bind("worker", lease.workerId())
            .bind("token", lease.fencingToken())
            .bind("generation", lease.fenceGeneration())
            .map((row, ignored) -> new DatasetProgress(
                row.get("pipeline_status", String.class),
                row.get("pipeline_failure_code", String.class),
                row.get("exhaustion_failure_code", String.class),
                row.get("dataset_status", String.class),
                row.get("readiness_hash", String.class),
                row.get("wave_id", UUID.class),
                row.get("wave_status", String.class),
                row.get("wave_selection_hash", String.class),
                number(row.get("selected_size", Number.class)),
                number(row.get("adjudicated_size", Number.class))
            ))
            .one()
            .switchIfEmpty(Mono.error(failure("GOLDEN_PIPELINE_STAGE_EVIDENCE_FENCED")));
    }

    @Override
    public Mono<ControlProgress> control(Lease lease, UUID goldenDatasetId) {
        if (lease == null || goldenDatasetId == null) {
            return Mono.error(failure("GOLDEN_PIPELINE_STAGE_EVIDENCE_INVALID"));
        }
        return database.sql("""
            SELECT control.id AS control_id,
                   control.state AS control_state,
                   control.failure_code AS control_failure_code,
                   control.test_run_id AS native_control_run_id,
                   native_run.status AS native_control_run_status,
                   successor.id AS successor_id,
                   successor.state AS successor_state,
                   successor.decision AS successor_decision,
                   successor.failure_code AS successor_failure_code,
                   successor.release_hash AS successor_release_hash
              FROM push_quality_golden_pipeline_runs run
              JOIN push_quality_golden_native_controls control
                ON control.run_id=run.id
               AND control.golden_dataset_id=:dataset
              LEFT JOIN push_quality_dataset_test_runs native_run
                ON native_run.id=control.test_run_id
               AND native_run.project_id=run.project_id
              LEFT JOIN push_quality_golden_working_successors successor
                ON successor.native_control_id=control.id
               AND successor.project_id=run.project_id
               AND successor.golden_dataset_id=control.golden_dataset_id
             WHERE run.id=:run AND run.project_id=:project AND run.program_id=:program
               AND run.status='RUNNING' AND run.worker_id=:worker
               AND run.fencing_token=:token AND run.fence_generation=:generation
               AND run.lease_until>clock_timestamp()
             ORDER BY control.attempt_number DESC,control.id DESC
             LIMIT 1
            """)
            .bind("run", lease.runId())
            .bind("project", lease.projectId())
            .bind("program", lease.programId())
            .bind("dataset", goldenDatasetId)
            .bind("worker", lease.workerId())
            .bind("token", lease.fencingToken())
            .bind("generation", lease.fenceGeneration())
            .map((row, ignored) -> new ControlProgress(
                row.get("control_id", UUID.class),
                row.get("control_state", String.class),
                row.get("control_failure_code", String.class),
                row.get("native_control_run_id", UUID.class),
                row.get("native_control_run_status", String.class),
                row.get("successor_id", UUID.class),
                row.get("successor_state", String.class),
                row.get("successor_decision", String.class),
                row.get("successor_failure_code", String.class),
                row.get("successor_release_hash", String.class)
            ))
            .one();
    }

    private static int number(Number value) {
        return value == null ? 0 : value.intValue();
    }

    private static PushQualityFailure failure(String code) {
        return new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT, code);
    }
}
