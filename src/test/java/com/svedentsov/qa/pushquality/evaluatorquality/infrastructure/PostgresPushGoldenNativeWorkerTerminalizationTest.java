package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.Lease;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeWorkerPort;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeWorkerPort.TECHNICAL_FAILURE_EXHAUSTED_CODE;
import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PostgresPushGoldenNativeWorkerTerminalizationTest {

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
        DockerImageName.parse("postgres:16-alpine"))
        .withDatabaseName("golden_worker_terminalization")
        .withUsername("qa")
        .withPassword("qa");

    private static DatabaseClient database;
    private static PostgresPushGoldenNativeWorkerRepository repository;

    @BeforeAll
    static void startDatabase() {
        POSTGRES.start();
        ConnectionFactory factory = ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":" + POSTGRES.getPassword()
                + "@" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432)
                + "/" + POSTGRES.getDatabaseName());
        database = DatabaseClient.builder().connectionFactory(factory).build();
        repository = new PostgresPushGoldenNativeWorkerRepository(database, new R2dbcTransactionManager(factory));
        createSchema();
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void terminalizesOnlyTheDatasetWhoseDurableRetryBudgetIsExhausted() {
        UUID project = UUID.randomUUID();
        UUID program = UUID.randomUUID();
        UUID run = UUID.randomUUID();
        UUID exhaustedDataset = UUID.randomUUID();
        UUID otherDataset = UUID.randomUUID();
        UUID fencingToken = UUID.randomUUID();
        Instant started = Instant.now().minusSeconds(5);
        Instant leaseUntil = Instant.now().plusSeconds(300);

        insertRun(project, program, run, fencingToken, started, leaseUntil, 3);
        insertDataset(project, program, run, exhaustedDataset);
        insertDataset(project, program, run, otherDataset);

        var work = work(project, program, run, exhaustedDataset, fencingToken);
        for (int attempt = 1; attempt <= 2; attempt++) {
            repository.defer(work, "GOLDEN_NATIVE_SYNTHETIC_FAILURE", Duration.ZERO).block();
            assertThat(dataset(exhaustedDataset).status()).isEqualTo("RUNNING");
            assertThat(dataset(exhaustedDataset).failureCode())
                .isEqualTo("GOLDEN_NATIVE_SYNTHETIC_FAILURE");
            assertThat(dataset(exhaustedDataset).lastFailureCode())
                .isEqualTo("GOLDEN_NATIVE_SYNTHETIC_FAILURE");
            assertThat(dataset(exhaustedDataset).consecutiveFailures()).isEqualTo(attempt);
        }

        repository.defer(work, "GOLDEN_NATIVE_SYNTHETIC_FAILURE", Duration.ZERO).block();

        var exhausted = dataset(exhaustedDataset);
        var other = dataset(otherDataset);
        assertThat(exhausted.status()).isEqualTo("FAILED");
        assertThat(exhausted.failureCode()).isEqualTo(TECHNICAL_FAILURE_EXHAUSTED_CODE);
        assertThat(exhausted.lastFailureCode()).isEqualTo("GOLDEN_NATIVE_SYNTHETIC_FAILURE");
        assertThat(exhausted.consecutiveFailures()).isEqualTo(3);
        assertThat(other.status()).isEqualTo("RUNNING");
        assertThat(other.failureCode()).isNull();
        assertThat(other.consecutiveFailures()).isZero();
        assertThat(runStatus(run)).isEqualTo("RUNNING");

        UUID releasedControl = UUID.randomUUID();
        UUID releasedSuccessor = UUID.randomUUID();
        String releaseHash = "a".repeat(64);
        database.sql("""
            UPDATE push_quality_golden_pipeline_run_datasets
            SET status='COMPLETED',failure_code=NULL,revision=revision+1,updated_at=clock_timestamp()
            WHERE run_id=:run AND golden_dataset_id=:dataset
            """).bind("run", run).bind("dataset", otherDataset).fetch().rowsUpdated().block();
        database.sql("""
            INSERT INTO push_quality_golden_native_controls(id,run_id) VALUES(:control,:run)
            """).bind("control", releasedControl).bind("run", run).fetch().rowsUpdated().block();
        database.sql("""
            INSERT INTO push_quality_golden_working_successors(
                id,native_control_id,golden_dataset_id,project_id,state,release_hash
            ) VALUES(:successor,:control,:dataset,:project,'RELEASED',:releaseHash)
            """).bind("successor", releasedSuccessor).bind("control", releasedControl)
            .bind("dataset", otherDataset).bind("project", project).bind("releaseHash", releaseHash)
            .fetch().rowsUpdated().block();
        database.sql("""
            INSERT INTO push_quality_golden_working_release_receipts(successor_id,release_hash)
            VALUES(:successor,:releaseHash)
            """).bind("successor", releasedSuccessor).bind("releaseHash", releaseHash)
            .fetch().rowsUpdated().block();
        assertThat(releaseReceiptCount(releasedSuccessor)).isEqualTo(1);
        repository.finishNativeRun(work).block();

        assertThat(runStatus(run)).isEqualTo("COMPLETED_WITH_REJECTIONS");
        assertThat(runFailureCode(run)).isEqualTo("GOLDEN_NATIVE_DATASETS_FAILED");
        assertThat(dataset(otherDataset).status()).isEqualTo("COMPLETED");
        assertThat(dataset(otherDataset).failureCode()).isNull();
        assertThat(eventCount(run)).isEqualTo(4);
    }

    @Test
    void successfulProgressResetsTheDurableTechnicalFailureBudget() {
        UUID project = UUID.randomUUID();
        UUID program = UUID.randomUUID();
        UUID run = UUID.randomUUID();
        UUID dataset = UUID.randomUUID();
        UUID fencingToken = UUID.randomUUID();
        Instant started = Instant.now().minusSeconds(5);
        Instant leaseUntil = Instant.now().plusSeconds(300);

        insertRun(project, program, run, fencingToken, started, leaseUntil, 3);
        insertDataset(project, program, run, dataset);
        var work = work(project, program, run, dataset, fencingToken);

        repository.defer(work, "GOLDEN_NATIVE_SYNTHETIC_FAILURE", Duration.ZERO).block();
        repository.defer(work, "GOLDEN_NATIVE_SYNTHETIC_FAILURE", Duration.ZERO).block();
        repository.defer(work, null, Duration.ZERO).block();
        repository.defer(work, "GOLDEN_NATIVE_SYNTHETIC_FAILURE", Duration.ZERO).block();

        var state = dataset(dataset);
        assertThat(state.status()).isEqualTo("RUNNING");
        assertThat(state.consecutiveFailures()).isEqualTo(1);
        assertThat(state.lastFailureCode()).isEqualTo("GOLDEN_NATIVE_SYNTHETIC_FAILURE");
    }

    @Test
    void replaysTheSameEvidenceBackedStageTerminalizationWithoutMutatingAnotherDataset() {
        UUID project = UUID.randomUUID();
        UUID program = UUID.randomUUID();
        UUID run = UUID.randomUUID();
        UUID terminalDataset = UUID.randomUUID();
        UUID peerDataset = UUID.randomUUID();
        UUID fencingToken = UUID.randomUUID();
        Instant started = Instant.now().minusSeconds(5);
        Instant leaseUntil = Instant.now().plusSeconds(300);
        String failureCode = "GOLDEN_PIPELINE_MATERIALIZATION_CONTEXT_MISSING";

        insertRun(project, program, run, fencingToken, started, leaseUntil, 3);
        insertDataset(project, program, run, terminalDataset);
        insertDataset(project, program, run, peerDataset);
        var work = work(project, program, run, terminalDataset, fencingToken);

        repository.terminalizeStage(work,
            com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenPipelineStageStatePort.Stage.MATERIALIZE,
            failureCode).block(Duration.ofSeconds(10));

        assertThat(dataset(terminalDataset).status()).isEqualTo("FAILED");
        assertThat(dataset(terminalDataset).failureCode()).isEqualTo(failureCode);
        assertThat(datasetStage(terminalDataset)).isEqualTo("MATERIALIZE");
        assertThat(dataset(peerDataset).status()).isEqualTo("RUNNING");
        assertThat(runStatus(run)).isEqualTo("RUNNING");
        assertThat(eventCount(run)).isEqualTo(1);

        repository.terminalizeStage(work,
            com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenPipelineStageStatePort.Stage.MATERIALIZE,
            failureCode).block(Duration.ofSeconds(10));

        assertThat(dataset(terminalDataset).status()).isEqualTo("FAILED");
        assertThat(dataset(terminalDataset).failureCode()).isEqualTo(failureCode);
        assertThat(dataset(peerDataset).status()).isEqualTo("RUNNING");
        assertThat(eventCount(run)).isEqualTo(1);
    }

    @Test
    void terminalizationPreservesTheAlreadyRecordedStageProgressCounts() {
        UUID project = UUID.randomUUID();
        UUID program = UUID.randomUUID();
        UUID run = UUID.randomUUID();
        UUID dataset = UUID.randomUUID();
        UUID fencingToken = UUID.randomUUID();
        Instant started = Instant.now().minusSeconds(5);
        Instant leaseUntil = Instant.now().plusSeconds(300);

        insertRun(project, program, run, fencingToken, started, leaseUntil, 3);
        insertDataset(project, program, run, dataset);
        database.sql("""
            UPDATE push_quality_golden_pipeline_run_datasets
            SET completed_count=1,required_count=3,revision=revision+1,updated_at=clock_timestamp()
            WHERE run_id=:run AND golden_dataset_id=:dataset
            """).bind("run", run).bind("dataset", dataset).fetch().rowsUpdated().block();

        repository.terminalizeStage(work(project, program, run, dataset, fencingToken),
            com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenPipelineStageStatePort.Stage.ANNOTATION,
            "GOLDEN_INFERENCE_UNKNOWN_IN_FLIGHT").block(Duration.ofSeconds(10));

        assertThat(dataset(dataset).status()).isEqualTo("FAILED");
        assertThat(datasetStage(dataset)).isEqualTo("ANNOTATION");
        assertThat(datasetProgress(dataset)).containsExactly(1, 3);
    }

    @Test
    void terminalizesOnlyNonTerminalChildrenWithoutMutatingAnAlreadyFailedParent() {
        UUID project = UUID.randomUUID();
        UUID program = UUID.randomUUID();
        UUID failedRun = UUID.randomUUID();
        UUID activeRun = UUID.randomUUID();
        UUID pendingDataset = UUID.randomUUID();
        UUID runningDataset = UUID.randomUUID();
        UUID activeDataset = UUID.randomUUID();
        UUID failedToken = UUID.randomUUID();
        UUID activeToken = UUID.randomUUID();
        Instant started = Instant.now().minusSeconds(5);
        Instant activeLease = Instant.now().plusSeconds(300);
        String parentFailure = "GOLDEN_INFERENCE_UNKNOWN_IN_FLIGHT";

        insertRun(project, program, failedRun, failedToken, started, activeLease, 3);
        insertDataset(project, program, failedRun, pendingDataset);
        insertDataset(project, program, failedRun, runningDataset);
        database.sql("""
            UPDATE push_quality_golden_pipeline_run_datasets
            SET status='PENDING',revision=revision+1,updated_at=clock_timestamp()
            WHERE run_id=:run AND golden_dataset_id=:dataset
            """).bind("run", failedRun).bind("dataset", pendingDataset)
            .fetch().rowsUpdated().block();
        database.sql("""
            UPDATE push_quality_golden_pipeline_runs
            SET status='FAILED',failure_code=:failure,lease_until=clock_timestamp()-interval '1 second',
                completed_at=clock_timestamp(),updated_at=clock_timestamp()
            WHERE id=:run
            """).bind("run", failedRun).bind("failure", parentFailure)
            .fetch().rowsUpdated().block();

        insertRun(project, program, activeRun, activeToken, started, activeLease, 3);
        insertDataset(project, program, activeRun, activeDataset);

        repository.reconcileTerminalParents().block(Duration.ofSeconds(10));

        assertThat(dataset(pendingDataset).status()).isEqualTo("FAILED");
        assertThat(dataset(pendingDataset).failureCode()).isEqualTo(parentFailure);
        assertThat(dataset(runningDataset).status()).isEqualTo("FAILED");
        assertThat(dataset(runningDataset).failureCode()).isEqualTo(parentFailure);
        assertThat(dataset(activeDataset).status()).isEqualTo("RUNNING");
        assertThat(runStatus(failedRun)).isEqualTo("FAILED");
        assertThat(runFailureCode(failedRun)).isEqualTo(parentFailure);
        assertThat(runProgress(failedRun)).containsExactly(0, 2);
        assertThat(eventCount(failedRun)).isZero();

        repository.reconcileTerminalParents().block(Duration.ofSeconds(10));

        assertThat(eventCount(failedRun)).isZero();
        assertThat(dataset(activeDataset).status()).isEqualTo("RUNNING");
    }

    private static PushGoldenNativeWorkerPort.Work work(UUID project, UUID program, UUID run, UUID dataset,
        UUID fencingToken) {
        return new PushGoldenNativeWorkerPort.Work(
            new Lease(project, program, run, "terminalization-test", fencingToken, 1), dataset, null);
    }

    private static void insertRun(UUID project, UUID program, UUID run, UUID fencingToken, Instant started,
        Instant leaseUntil, int maximumAttempts) {
        database.sql("""
            INSERT INTO push_quality_golden_pipeline_runs(
                id,project_id,program_id,stage,stage_rank,status,stage_completed,stage_required,
                source_item_count,packet_count,current_evaluator_code,failure_code,worker_id,
                fencing_token,fence_generation,lease_until,heartbeat_at,revision,started_at,updated_at)
            VALUES(:run,:project,:program,'ANNOTATION',6,'RUNNING',0,2,0,0,'SYNTHETIC_EVALUATOR',NULL,
                'terminalization-test',:token,1,:lease,:started,1,:started,:started)
            """).bind("run", run).bind("project", project).bind("program", program)
            .bind("token", fencingToken).bind("lease", leaseUntil).bind("started", started)
            .fetch().rowsUpdated().block();
        database.sql("""
            INSERT INTO push_quality_golden_native_admissions(run_id,maximum_attempts)
            VALUES(:run,:maximumAttempts)
            """).bind("run", run).bind("maximumAttempts", maximumAttempts).fetch().rowsUpdated().block();
        database.sql("INSERT INTO push_quality_golden_native_run_dispatch(run_id) VALUES(:run)")
            .bind("run", run).fetch().rowsUpdated().block();
    }

    private static void insertDataset(UUID project, UUID program, UUID run, UUID dataset) {
        database.sql("""
            INSERT INTO push_quality_golden_datasets(id,project_id,program_id,evaluator_code,status)
            VALUES(:dataset,:project,:program,'SYNTHETIC_EVALUATOR','PUBLISHED')
            """).bind("dataset", dataset).bind("project", project).bind("program", program)
            .fetch().rowsUpdated().block();
        database.sql("""
            INSERT INTO push_quality_golden_pipeline_run_datasets(
                run_id,project_id,golden_dataset_id,evaluator_code,stage,stage_rank,status,
                completed_count,required_count,failure_code,revision,updated_at)
            VALUES(:run,:project,:dataset,'SYNTHETIC_EVALUATOR','ANNOTATION',6,'RUNNING',0,1,NULL,1,clock_timestamp())
            """).bind("run", run).bind("project", project).bind("dataset", dataset)
            .fetch().rowsUpdated().block();
        database.sql("""
            INSERT INTO push_quality_golden_native_targets(run_id,golden_dataset_id)
            VALUES(:run,:dataset)
            """).bind("run", run).bind("dataset", dataset).fetch().rowsUpdated().block();
        database.sql("""
            INSERT INTO push_quality_golden_native_dataset_dispatch(run_id,golden_dataset_id)
            VALUES(:run,:dataset)
            """).bind("run", run).bind("dataset", dataset).fetch().rowsUpdated().block();
    }

    private static DatasetState dataset(UUID dataset) {
        return database.sql("""
            SELECT d.status,d.failure_code,s.last_failure_code,s.consecutive_failures
            FROM push_quality_golden_pipeline_run_datasets d
            JOIN push_quality_golden_native_dataset_dispatch s
              ON s.run_id=d.run_id AND s.golden_dataset_id=d.golden_dataset_id
            WHERE d.golden_dataset_id=:dataset
            """).bind("dataset", dataset).map((row, ignored) -> new DatasetState(
                row.get("status", String.class), row.get("failure_code", String.class),
                row.get("last_failure_code", String.class), row.get("consecutive_failures", Integer.class)))
            .one().block();
    }

    private static String runStatus(UUID run) {
        return database.sql("SELECT status FROM push_quality_golden_pipeline_runs WHERE id=:run")
            .bind("run", run).map((row, ignored) -> row.get("status", String.class)).one().block();
    }

    private static String datasetStage(UUID dataset) {
        return database.sql("""
            SELECT stage FROM push_quality_golden_pipeline_run_datasets
            WHERE golden_dataset_id=:dataset
            """).bind("dataset", dataset)
            .map((row, ignored) -> row.get("stage", String.class)).one().block();
    }

    private static int[] datasetProgress(UUID dataset) {
        return database.sql("""
            SELECT completed_count,required_count FROM push_quality_golden_pipeline_run_datasets
            WHERE golden_dataset_id=:dataset
            """).bind("dataset", dataset).map((row, ignored) -> new int[] {
                row.get("completed_count", Integer.class), row.get("required_count", Integer.class)
            }).one().block();
    }

    private static String runFailureCode(UUID run) {
        return database.sql("SELECT failure_code FROM push_quality_golden_pipeline_runs WHERE id=:run")
            .bind("run", run).map((row, ignored) -> row.get("failure_code", String.class)).one().block();
    }

    private static int[] runProgress(UUID run) {
        return database.sql("""
            SELECT stage_completed,stage_required
            FROM push_quality_golden_pipeline_runs
            WHERE id=:run
            """).bind("run", run).map((row, ignored) -> new int[] {
                row.get("stage_completed", Integer.class),
                row.get("stage_required", Integer.class)
            }).one().block();
    }

    private static long eventCount(UUID run) {
        return database.sql("SELECT count(*) AS count FROM push_quality_golden_pipeline_run_events WHERE run_id=:run")
            .bind("run", run).map((row, ignored) -> row.get("count", Long.class)).one().block();
    }

    private static long releaseReceiptCount(UUID successor) {
        return database.sql("SELECT count(*) AS count FROM push_quality_golden_working_release_receipts WHERE successor_id=:successor")
            .bind("successor", successor).map((row, ignored) -> row.get("count", Long.class)).one().block();
    }

    private static void createSchema() {
        List<String> statements = List.of(
            """
            CREATE TABLE push_quality_golden_pipeline_runs(
                id UUID PRIMARY KEY,project_id UUID NOT NULL,program_id UUID NOT NULL,
                stage VARCHAR(24) NOT NULL,stage_rank SMALLINT NOT NULL,status VARCHAR(40) NOT NULL,
                stage_completed INTEGER NOT NULL,stage_required INTEGER NOT NULL,source_item_count INTEGER NOT NULL,
                packet_count INTEGER NOT NULL,current_evaluator_code VARCHAR(120),failure_code VARCHAR(160),
                worker_id VARCHAR(128) NOT NULL,fencing_token UUID NOT NULL,fence_generation BIGINT NOT NULL,
                lease_until TIMESTAMPTZ NOT NULL,heartbeat_at TIMESTAMPTZ NOT NULL,revision BIGINT NOT NULL,
                started_at TIMESTAMPTZ NOT NULL,updated_at TIMESTAMPTZ NOT NULL,completed_at TIMESTAMPTZ
            )
            """,
            """
            CREATE TABLE push_quality_golden_datasets(
                id UUID PRIMARY KEY,project_id UUID NOT NULL,program_id UUID NOT NULL,
                evaluator_code VARCHAR(120) NOT NULL,status VARCHAR(32) NOT NULL
            )
            """,
            """
            CREATE TABLE push_quality_golden_pipeline_run_datasets(
                run_id UUID NOT NULL,project_id UUID NOT NULL,golden_dataset_id UUID NOT NULL,
                evaluator_code VARCHAR(120) NOT NULL,stage VARCHAR(24) NOT NULL,stage_rank SMALLINT NOT NULL,
                status VARCHAR(32) NOT NULL,completed_count INTEGER NOT NULL,required_count INTEGER NOT NULL,
                failure_code VARCHAR(160),revision BIGINT NOT NULL,updated_at TIMESTAMPTZ NOT NULL,
                PRIMARY KEY(run_id,golden_dataset_id)
            )
            """,
            """
            CREATE TABLE push_quality_golden_pipeline_stage_attempts(
                run_id UUID NOT NULL,project_id UUID NOT NULL,golden_dataset_id UUID NOT NULL,
                state VARCHAR(32) NOT NULL,failure_code VARCHAR(160),lease_until TIMESTAMPTZ,
                heartbeat_at TIMESTAMPTZ,worker_id VARCHAR(128),fencing_token UUID,fence_generation BIGINT,
                revision BIGINT NOT NULL,updated_at TIMESTAMPTZ NOT NULL,
                completed_at TIMESTAMPTZ,PRIMARY KEY(run_id,golden_dataset_id)
            )
            """,
            """
            CREATE TABLE push_quality_golden_native_admissions(
                run_id UUID PRIMARY KEY,maximum_attempts INTEGER NOT NULL
            )
            """,
            """
            CREATE TABLE push_quality_golden_native_targets(
                run_id UUID NOT NULL,golden_dataset_id UUID NOT NULL,PRIMARY KEY(run_id,golden_dataset_id)
            )
            """,
            """
            CREATE TABLE push_quality_golden_native_run_dispatch(
                run_id UUID PRIMARY KEY,next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
                consecutive_failures INTEGER NOT NULL DEFAULT 0,last_failure_code VARCHAR(160),
                updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
            )
            """,
            """
            CREATE TABLE push_quality_golden_native_dataset_dispatch(
                run_id UUID NOT NULL,golden_dataset_id UUID NOT NULL,
                next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
                consecutive_failures INTEGER NOT NULL DEFAULT 0,last_failure_code VARCHAR(160),
                updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
                PRIMARY KEY(run_id,golden_dataset_id)
            )
            """,
            """
            CREATE TABLE push_quality_golden_wave_executions(
                run_id UUID NOT NULL,wave_id UUID NOT NULL,golden_dataset_id UUID NOT NULL
            )
            """,
            "CREATE TABLE push_quality_golden_dataset_source_items(golden_dataset_id UUID NOT NULL)",
            """
            CREATE TABLE push_quality_golden_native_controls(
                id UUID PRIMARY KEY,run_id UUID NOT NULL
            )
            """,
            """
            CREATE TABLE push_quality_golden_working_successors(
                id UUID PRIMARY KEY,native_control_id UUID,golden_dataset_id UUID NOT NULL,
                project_id UUID NOT NULL,state VARCHAR(32) NOT NULL,release_hash VARCHAR(64)
            )
            """,
            """
            CREATE TABLE push_quality_golden_working_release_receipts(
                successor_id UUID NOT NULL,release_hash VARCHAR(64)
            )
            """,
            """
            CREATE TABLE push_quality_golden_pipeline_run_events(
                run_id UUID NOT NULL,project_id UUID NOT NULL,event_sequence BIGINT NOT NULL,
                stage VARCHAR(24) NOT NULL,status VARCHAR(40) NOT NULL,stage_completed INTEGER NOT NULL,
                stage_required INTEGER NOT NULL,source_item_count INTEGER NOT NULL,packet_count INTEGER NOT NULL,
                current_evaluator_code VARCHAR(120),failure_code VARCHAR(160),worker_id VARCHAR(128) NOT NULL,
                fence_generation BIGINT NOT NULL,occurred_at TIMESTAMPTZ NOT NULL
            )
            """);
        for (String statement : statements) {
            database.sql(statement).fetch().rowsUpdated().block(Duration.ofSeconds(30));
        }
    }

    private record DatasetState(String status, String failureCode, String lastFailureCode, int consecutiveFailures) { }
}
