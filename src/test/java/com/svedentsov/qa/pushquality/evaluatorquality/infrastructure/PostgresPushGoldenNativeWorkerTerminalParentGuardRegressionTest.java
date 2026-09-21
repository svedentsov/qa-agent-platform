package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Isolated regression contract for terminal-parent reconciliation.
 *
 * <p>The fixture stores only identifiers, statuses, counters and failure
 * codes. A realistic PostgreSQL trigger rejects every update of a parent
 * whose old status is terminal, so a reconciliation that writes the parent
 * cannot pass this test.</p>
 */
@Tag("push-quality-postgres")
class PostgresPushGoldenNativeWorkerTerminalParentGuardRegressionTest {

    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("golden_worker_parent_guard")
            .withUsername("qa")
            .withPassword("qa");

    private static DatabaseClient database;
    private static PostgresPushGoldenNativeWorkerRepository repository;

    @BeforeAll
    static void startDatabase() throws Exception {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            for (String ddl : SCHEMA) {
                statement.execute(ddl);
            }
        }

        String r2dbcUrl = "r2dbc:postgresql://%s:%s@%s:%d/%s".formatted(
            POSTGRES.getUsername(),
            POSTGRES.getPassword(),
            POSTGRES.getHost(),
            POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT),
            POSTGRES.getDatabaseName()
        );
        ConnectionFactory factory = ConnectionFactories.get(r2dbcUrl);
        database = DatabaseClient.create(factory);
        repository = new PostgresPushGoldenNativeWorkerRepository(
            database,
            new R2dbcTransactionManager(factory)
        );
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @BeforeEach
    void cleanDatabase() {
        database.sql("TRUNCATE TABLE push_quality_golden_pipeline_stage_attempts, "
                + "push_quality_golden_pipeline_run_datasets, "
                + "push_quality_golden_pipeline_runs")
            .fetch().rowsUpdated().block(Duration.ofSeconds(10));
    }

    @Test
    void terminalParentIsNotUpdatedWhilePendingAndRunningChildrenAreFailed() {
        UUID projectId = UUID.randomUUID();
        UUID programId = UUID.randomUUID();
        UUID failedRunId = UUID.randomUUID();
        UUID pendingDatasetId = UUID.randomUUID();
        UUID runningDatasetId = UUID.randomUUID();
        UUID completedDatasetId = UUID.randomUUID();
        Instant timestamp = Instant.now();

        insertParent(failedRunId, projectId, programId, timestamp);
        insertChild(failedRunId, projectId, pendingDatasetId, "PENDING", 11);
        insertChild(failedRunId, projectId, runningDatasetId, "RUNNING", 12);
        insertChild(failedRunId, projectId, completedDatasetId, "COMPLETED", 13);
        insertStageAttempt(failedRunId, projectId, pendingDatasetId, "PENDING");
        insertStageAttempt(failedRunId, projectId, runningDatasetId, "IN_FLIGHT");
        insertStageAttempt(failedRunId, projectId, completedDatasetId, "SUCCEEDED");

        ParentState before = parentState(failedRunId);

        repository.reconcileTerminalParents().block(Duration.ofSeconds(10));

        assertThat(datasetStatus(failedRunId, pendingDatasetId)).isEqualTo("FAILED");
        assertThat(datasetStatus(failedRunId, runningDatasetId)).isEqualTo("FAILED");
        assertThat(datasetStatus(failedRunId, completedDatasetId)).isEqualTo("COMPLETED");
        assertThat(datasetFailureCode(failedRunId, pendingDatasetId))
            .isEqualTo("GOLDEN_NATIVE_PARENT_FAILURE_PROPAGATED");
        assertThat(datasetFailureCode(failedRunId, runningDatasetId))
            .isEqualTo("GOLDEN_NATIVE_PARENT_FAILURE_PROPAGATED");
        assertThat(stageAttempt(failedRunId, pendingDatasetId))
            .isEqualTo(new StageAttemptState("FAILED", "GOLDEN_NATIVE_PARENT_FAILURE_PROPAGATED", true));
        assertThat(stageAttempt(failedRunId, runningDatasetId))
            .isEqualTo(new StageAttemptState("UNKNOWN", "GOLDEN_NATIVE_PARENT_FAILURE_PROPAGATED", true));
        assertThat(stageAttempt(failedRunId, completedDatasetId))
            .isEqualTo(new StageAttemptState("SUCCEEDED", null, false));
        assertThat(parentState(failedRunId)).isEqualTo(before);
    }

    private static void insertParent(UUID runId, UUID projectId, UUID programId,
        Instant timestamp) {
        database.sql("""
            INSERT INTO push_quality_golden_pipeline_runs(
                id, project_id, program_id, status, stage, stage_rank,
                stage_completed, stage_required, source_item_count, packet_count,
                current_evaluator_code, failure_code, worker_id, fencing_token,
                fence_generation, lease_until, heartbeat_at, revision,
                started_at, updated_at
            ) VALUES(
                :run, :project, :program, 'FAILED', 'ANNOTATION', 6,
                0, 3, 0, 0, NULL, NULL, 'regression-test', :token,
                1, :timestamp, :timestamp, 7, :timestamp, :timestamp
            )
            """)
            .bind("run", runId)
            .bind("project", projectId)
            .bind("program", programId)
            .bind("token", UUID.randomUUID())
            .bind("timestamp", timestamp)
            .fetch().rowsUpdated().block(Duration.ofSeconds(10));
    }

    private static void insertChild(UUID runId, UUID projectId, UUID datasetId,
        String status, long revision) {
        database.sql("""
            INSERT INTO push_quality_golden_pipeline_run_datasets(
                run_id, project_id, golden_dataset_id, evaluator_code, stage,
                stage_rank, status, completed_count, required_count, failure_code,
                revision, updated_at
            ) VALUES(
                :run, :project, :dataset, 'SYNTHETIC_EVALUATOR', 'ANNOTATION',
                6, :status, 0, 1, NULL, :revision, clock_timestamp()
            )
            """)
            .bind("run", runId)
            .bind("project", projectId)
            .bind("dataset", datasetId)
            .bind("status", status)
            .bind("revision", revision)
            .fetch().rowsUpdated().block(Duration.ofSeconds(10));
    }

    private static ParentState parentState(UUID runId) {
        return database.sql("""
            SELECT status, failure_code, revision, stage_completed, stage_required
            FROM push_quality_golden_pipeline_runs
            WHERE id = :run
            """)
            .bind("run", runId)
            .map((row, ignored) -> new ParentState(
                row.get("status", String.class),
                row.get("failure_code", String.class),
                row.get("revision", Long.class),
                row.get("stage_completed", Integer.class),
                row.get("stage_required", Integer.class)
            ))
            .one()
            .block(Duration.ofSeconds(10));
    }

    private static String datasetStatus(UUID runId, UUID datasetId) {
        return database.sql("""
            SELECT status
            FROM push_quality_golden_pipeline_run_datasets
            WHERE run_id = :run AND golden_dataset_id = :dataset
            """)
            .bind("run", runId)
            .bind("dataset", datasetId)
            .map((row, ignored) -> row.get("status", String.class))
            .one()
            .block(Duration.ofSeconds(10));
    }

    private static String datasetFailureCode(UUID runId, UUID datasetId) {
        return database.sql("""
            SELECT failure_code
            FROM push_quality_golden_pipeline_run_datasets
            WHERE run_id = :run AND golden_dataset_id = :dataset
            """)
            .bind("run", runId)
            .bind("dataset", datasetId)
            .map((row, ignored) -> row.get("failure_code", String.class))
            .one()
            .block(Duration.ofSeconds(10));
    }

    private static void insertStageAttempt(UUID runId, UUID projectId, UUID datasetId, String state) {
        database.sql("""
            INSERT INTO push_quality_golden_pipeline_stage_attempts(
                run_id,project_id,golden_dataset_id,state,failure_code,lease_until,
                heartbeat_at,worker_id,fencing_token,fence_generation,revision,updated_at,completed_at
            ) VALUES(
                :run,:project,:dataset,:state,NULL,clock_timestamp()-interval '1 second',
                clock_timestamp()-interval '1 second','stage-test',:token,1,1,clock_timestamp(),NULL
            )
            """)
            .bind("run", runId)
            .bind("project", projectId)
            .bind("dataset", datasetId)
            .bind("state", state)
            .bind("token", UUID.randomUUID())
            .fetch().rowsUpdated().block(Duration.ofSeconds(10));
    }

    private static StageAttemptState stageAttempt(UUID runId, UUID datasetId) {
        return database.sql("""
            SELECT state,failure_code,completed_at IS NOT NULL AS completed
            FROM push_quality_golden_pipeline_stage_attempts
            WHERE run_id=:run AND golden_dataset_id=:dataset
            """)
            .bind("run", runId)
            .bind("dataset", datasetId)
            .map((row, ignored) -> new StageAttemptState(
                row.get("state", String.class),
                row.get("failure_code", String.class),
                Boolean.TRUE.equals(row.get("completed", Boolean.class))
            ))
            .one()
            .block(Duration.ofSeconds(10));
    }

    private record ParentState(String status, String failureCode, Long revision,
        Integer stageCompleted, Integer stageRequired) { }

    private record StageAttemptState(String state, String failureCode, boolean completed) { }

    private static final List<String> SCHEMA = List.of(
        """
        CREATE TABLE push_quality_golden_pipeline_runs(
            id UUID PRIMARY KEY,
            project_id UUID NOT NULL,
            program_id UUID NOT NULL,
            status VARCHAR(40) NOT NULL,
            stage VARCHAR(24) NOT NULL,
            stage_rank SMALLINT NOT NULL,
            stage_completed INTEGER NOT NULL,
            stage_required INTEGER NOT NULL,
            source_item_count INTEGER NOT NULL,
            packet_count INTEGER NOT NULL,
            current_evaluator_code VARCHAR(120),
            failure_code VARCHAR(160),
            worker_id VARCHAR(128) NOT NULL,
            fencing_token UUID NOT NULL,
            fence_generation BIGINT NOT NULL,
            lease_until TIMESTAMPTZ NOT NULL,
            heartbeat_at TIMESTAMPTZ NOT NULL,
            revision BIGINT NOT NULL,
            started_at TIMESTAMPTZ NOT NULL,
            updated_at TIMESTAMPTZ NOT NULL
        )
        """,
        """
        CREATE TABLE push_quality_golden_pipeline_run_datasets(
            run_id UUID NOT NULL,
            project_id UUID NOT NULL,
            golden_dataset_id UUID NOT NULL,
            evaluator_code VARCHAR(120) NOT NULL,
            stage VARCHAR(24) NOT NULL,
            stage_rank SMALLINT NOT NULL,
            status VARCHAR(32) NOT NULL,
            completed_count INTEGER NOT NULL,
            required_count INTEGER NOT NULL,
            failure_code VARCHAR(160),
            revision BIGINT NOT NULL,
            updated_at TIMESTAMPTZ NOT NULL,
            PRIMARY KEY(run_id, golden_dataset_id)
        )
        """,
        """
        CREATE TABLE push_quality_golden_pipeline_stage_attempts(
            run_id UUID NOT NULL,
            project_id UUID NOT NULL,
            golden_dataset_id UUID NOT NULL,
            state VARCHAR(32) NOT NULL,
            failure_code VARCHAR(160),
            lease_until TIMESTAMPTZ,
            heartbeat_at TIMESTAMPTZ,
            worker_id VARCHAR(128),
            fencing_token UUID,
            fence_generation BIGINT,
            revision BIGINT NOT NULL,
            updated_at TIMESTAMPTZ NOT NULL,
            completed_at TIMESTAMPTZ,
            PRIMARY KEY(run_id, golden_dataset_id)
        )
        """,
        """
        CREATE OR REPLACE FUNCTION reject_terminal_parent_update()
        RETURNS trigger
        LANGUAGE plpgsql
        AS $$
        BEGIN
            IF OLD.status <> 'RUNNING' THEN
                RAISE EXCEPTION 'terminal pipeline parent is immutable'
                    USING ERRCODE = '23514';
            END IF;
            RETURN NEW;
        END;
        $$
        """,
        """
        CREATE TRIGGER reject_terminal_parent_update
        BEFORE UPDATE ON push_quality_golden_pipeline_runs
        FOR EACH ROW
        EXECUTE FUNCTION reject_terminal_parent_update()
        """
    );
}
