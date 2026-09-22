package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenPipelineStageStatePort.Attempt;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenPipelineStageStatePort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenPipelineStageStatePort.State;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenDatasetReleasePort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeControlService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeMaterializationService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeStageWorkflow;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeWaveBootstrap;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeWorkerPort.Work;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeReadinessService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenPipelineStageEvidencePort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenPipelineRunPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.Lease;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenReviewWaveCoordinator;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * PostgreSQL contract for V892 plus V895/V896 terminal-parent reconciliation.
 * Fixtures deliberately contain only synthetic IDs, statuses and hashes;
 * Golden test values, prompts and model responses never leave the isolated database.
 */
@Tag("push-quality-postgres")
class PostgresPushGoldenPipelineStageStatePostgresTest {
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("golden_stage_state_v892")
        .withUsername("qa")
        .withPassword("qa");
    private static final String EVALUATOR = "STAGE_STATE_V892";
    private static final String WORKER = "stage-state-v892-worker";
    private static final String FAILURE = "GOLDEN_STAGE_CRASH_UNCERTAIN";
    private static final String DATASET_FAILURE = "GOLDEN_STAGE_DATASET_FAILURE";
    private static final List<Stage> STAGES = List.of(
        new Stage("SOURCE", 3), new Stage("IMPORT", 4), new Stage("ANNOTATION", 6),
        new Stage("ADJUDICATION", 6), new Stage("READINESS", 7), new Stage("MATERIALIZE", 8),
        new Stage("CONTROL", 9), new Stage("DECISION", 10), new Stage("MANIFEST", 11)
    );
    private static PostgresPushGoldenPipelineStageStateRepository stageStates;
    private static PostgresPushGoldenNativeWorkerRepository workerRepository;
    private static DatabaseClient stageDatabase;
    private static R2dbcTransactionManager stageTransactions;

    @BeforeAll
    static void migrate() throws Exception {
        POSTGRES.start();
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE EXTENSION pgcrypto");
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            statement.execute(baseSchema());
            statement.execute(Files.readString(Path.of(
                "src/main/resources/db/migration/V815__Persist_golden_pipeline_run_heartbeats.sql"
            )));
            statement.execute(Files.readString(Path.of(
                "src/main/resources/db/migration/V892__Persist_golden_pipeline_stage_state.sql"
            )));
            statement.execute(Files.readString(Path.of(
                "src/main/resources/db/migration/V895__Allow_terminal_golden_stage_reconciliation.sql"
            )));
            statement.execute(Files.readString(Path.of(
                "src/main/resources/db/migration/V896__Permit_terminal_stage_reconciliation_with_dataset_specific_failure.sql"
            )));
        }
        var factory = ConnectionFactories.get("r2dbc:postgresql://qa:qa@" + POSTGRES.getHost() + ":"
            + POSTGRES.getMappedPort(5432) + "/golden_stage_state_v892");
        stageDatabase = DatabaseClient.create(factory);
        stageTransactions = new R2dbcTransactionManager(factory);
        stageStates = new PostgresPushGoldenPipelineStageStateRepository(stageDatabase, stageTransactions);
        workerRepository = new PostgresPushGoldenNativeWorkerRepository(stageDatabase, stageTransactions);
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void appendOnlyFencedStageHistorySurvivesAConnectionRestart() throws Exception {
        Fixture fixture = Fixture.create(1);
        try (Connection connection = jdbc()) {
            seedAndBind(connection, fixture);
            complete(connection, fixture, STAGES.getFirst());
        }

        try (Connection recovered = jdbc()) {
            assertThat(stageState(recovered, fixture, "SOURCE")).isEqualTo("SUCCEEDED");
            assertThat(eventCount(recovered, fixture)).isEqualTo(3L);
            for (Stage stage : STAGES.subList(1, STAGES.size())) {
                complete(recovered, fixture, stage);
            }
            assertThat(completedStageCount(recovered, fixture)).isEqualTo((long) STAGES.size());
            assertThat(eventCount(recovered, fixture)).isEqualTo((long) STAGES.size() * 3L);
            assertThat(stageState(recovered, fixture, "MANIFEST")).isEqualTo("SUCCEEDED");
            assertThat(singleBoolean(recovered, """
                SELECT has_table_privilege(
                    'qa_runtime', 'push_quality_golden_pipeline_stage_events',
                    'DELETE,UPDATE,TRUNCATE'
                )
                """)).isFalse();
        }
    }

    @Test
    void unknownPreventsRetryAndStaleFenceCannotAlterAnotherProject() throws Exception {
        Fixture primary = Fixture.create(1);
        Fixture peer = Fixture.create(1);
        try (Connection connection = jdbc()) {
            seedAndBind(connection, primary);
            seedAndBind(connection, peer);
            insertPending(connection, primary, STAGES.getFirst(), 1);
            insertPending(connection, peer, STAGES.getFirst(), 1);

            assertViolation(
                () -> claim(connection, primary, STAGES.getFirst(), UUID.randomUUID()),
                "GOLDEN_PIPELINE_STAGE_ATTEMPT_OWNER_FENCED"
            );
            assertThat(stageState(connection, peer, "SOURCE")).isEqualTo("PENDING");

            claim(connection, primary, STAGES.getFirst(), primary.fencingToken());
            markUnknown(connection, primary, STAGES.getFirst());
            assertThat(stageState(connection, primary, "SOURCE")).isEqualTo("UNKNOWN");
            assertViolation(
                () -> insertPending(connection, primary, STAGES.getFirst(), 2),
                "GOLDEN_PIPELINE_STAGE_RETRY_NOT_PERMITTED"
            );
            assertThat(attemptCount(connection, primary, "SOURCE")).isEqualTo(1L);
            assertThat(stageState(connection, peer, "SOURCE")).isEqualTo("PENDING");
        }
    }

    @Test
    void terminalParentReconciliationClosesOnlyPendingAndInFlightAttemptsWithoutAWorkerLease()
        throws Exception {
        Fixture pending = Fixture.create(1);
        Fixture inFlight = Fixture.create(1);
        try (Connection connection = jdbc()) {
            seedAndBind(connection, pending);
            seedAndBind(connection, inFlight);
            insertPending(connection, pending, STAGES.getFirst(), 1);
            insertPending(connection, inFlight, STAGES.getFirst(), 1);
            claim(connection, inFlight, STAGES.getFirst(), inFlight.fencingToken());
            markParentAndDatasetFailed(connection, pending);
            markParentAndDatasetFailed(connection, inFlight);

            workerRepository.reconcileTerminalParents().block(Duration.ofSeconds(10));

            assertThat(stageState(connection, pending, "SOURCE")).isEqualTo("FAILED");
            assertThat(stageState(connection, inFlight, "SOURCE")).isEqualTo("UNKNOWN");
            assertThat(stageFailureCode(connection, pending, "SOURCE")).isEqualTo(FAILURE);
            assertThat(stageFailureCode(connection, inFlight, "SOURCE")).isEqualTo(FAILURE);
            assertThat(datasetFailureCode(connection, pending)).isEqualTo(DATASET_FAILURE);
            assertThat(datasetFailureCode(connection, inFlight)).isEqualTo(DATASET_FAILURE);
            assertThat(stageCompleted(connection, pending, "SOURCE")).isTrue();
            assertThat(stageCompleted(connection, inFlight, "SOURCE")).isTrue();
            assertThat(count(connection, """
                SELECT count(*) FROM push_quality_golden_pipeline_stage_attempts
                 WHERE run_id IN (?,?) AND state IN ('PENDING','IN_FLIGHT')
                """, pending.runId(), inFlight.runId())).isZero();
        }
    }

    @Test
    void incompleteImportSnapshotCannotEnterSourceAndBindingsRemainImmutable() throws Exception {
        Fixture incomplete = Fixture.create(2);
        try (Connection connection = jdbc()) {
            connection.setAutoCommit(false);
            try {
                seedBase(connection, incomplete);
                bindImport(connection, incomplete);
                bindSource(connection, incomplete, incomplete.sourceItemIds().getFirst());
                assertThat(count(connection, """
                    SELECT count(*)
                      FROM push_quality_golden_pipeline_source_bindings
                     WHERE run_id=? AND golden_dataset_id=? AND import_id=?
                    """, incomplete.runId(), incomplete.datasetId(), incomplete.importId())).isOne();
                assertThat(count(connection, """
                    SELECT row_count
                      FROM push_quality_golden_pipeline_import_bindings
                     WHERE run_id=? AND golden_dataset_id=? AND import_id=?
                    """, incomplete.runId(), incomplete.datasetId(), incomplete.importId())).isEqualTo(2L);
                connection.commit();
            } catch (Throwable failure) {
                connection.rollback();
                throw failure;
            } finally {
                connection.setAutoCommit(true);
            }
            assertThat(count(connection, """
                SELECT count(*)
                  FROM (
                    SELECT 1
                      FROM push_quality_golden_pipeline_import_bindings binding
                      LEFT JOIN push_quality_golden_pipeline_source_bindings source
                        ON source.run_id=binding.run_id
                       AND source.golden_dataset_id=binding.golden_dataset_id
                       AND source.import_id=binding.import_id
                     WHERE binding.run_id=? AND binding.golden_dataset_id=?
                     GROUP BY binding.run_id,binding.golden_dataset_id,binding.import_id,binding.row_count
                    HAVING count(source.source_item_id) <> binding.row_count
                  ) AS incomplete_binding
                """, incomplete.runId(), incomplete.datasetId())).isOne();
            assertViolation(() -> insertPending(connection, incomplete, STAGES.getFirst(), 1),
                "GOLDEN_PIPELINE_SOURCE_BINDING_INCOMPLETE");
            assertThat(count(connection, """
                SELECT count(*)
                  FROM push_quality_golden_pipeline_import_bindings
                 WHERE run_id=? AND golden_dataset_id=?
                """, incomplete.runId(), incomplete.datasetId())).isOne();

            Fixture valid = Fixture.create(1);
            seedAndBind(connection, valid);
            assertViolation(() -> update(connection, """
                UPDATE push_quality_golden_pipeline_import_bindings
                   SET artifact_sha256=artifact_sha256
                 WHERE run_id=? AND golden_dataset_id=? AND import_id=?
                """, valid.runId(), valid.datasetId(), valid.importId()),
                "GOLDEN_PIPELINE_IMPORT_BINDING_IMMUTABLE"
            );
            assertThat(count(connection, """
                SELECT count(*)
                  FROM push_quality_golden_pipeline_source_bindings
                 WHERE run_id=? AND golden_dataset_id=?
                """, valid.runId(), valid.datasetId())).isOne();
        }
    }

    @Test
    void eventMustMatchTheCurrentRevisionAndCannotBeRewritten() throws Exception {
        Fixture fixture = Fixture.create(1);
        try (Connection connection = jdbc()) {
            seedAndBind(connection, fixture);
            Stage source = STAGES.getFirst();
            insertPending(connection, fixture, source, 1);
            assertViolation(() -> appendEvent(
                connection, fixture, source, 1, 1, "SUCCEEDED", outputHash(source), null, WORKER, 1L
            ), "GOLDEN_PIPELINE_STAGE_EVENT_MISMATCH");
            appendEvent(connection, fixture, source, 1, 1, "PENDING", null, null, null, null);
            assertViolation(() -> update(connection, """
                UPDATE push_quality_golden_pipeline_stage_events
                   SET state=state
                 WHERE run_id=? AND golden_dataset_id=? AND event_sequence=1
                """, fixture.runId(), fixture.datasetId()),
                "GOLDEN_PIPELINE_STAGE_EVENT_IMMUTABLE"
            );
            assertThat(eventCount(connection, fixture)).isOne();
        }
    }

    @Test
    void repositorySnapshotsDatabaseInputsAndRetainsOneLogicalOperationAcrossKnownRetry()
        throws Exception {
        Fixture fixture = Fixture.create(1);
        Lease lease = new Lease(
            fixture.projectId(), fixture.programId(), fixture.runId(), WORKER, fixture.fencingToken(), 1L
        );
        try (Connection connection = jdbc()) {
            seedBase(connection, fixture);
            stageStates.bindInputSnapshot(lease, fixture.datasetId()).block(Duration.ofSeconds(10));
            assertThat(count(connection, """
                SELECT count(*) FROM push_quality_golden_pipeline_import_bindings
                 WHERE run_id=? AND golden_dataset_id=?
                """, fixture.runId(), fixture.datasetId())).isOne();
            assertThat(count(connection, """
                SELECT count(*) FROM push_quality_golden_pipeline_source_bindings
                 WHERE run_id=? AND golden_dataset_id=?
                """, fixture.runId(), fixture.datasetId())).isOne();

            String input = hash("repository-source-input:" + fixture.datasetId());
            Attempt started = stageStates.start(lease, fixture.datasetId(), PushGoldenPipelineStageStatePort.Stage.SOURCE, input)
                .block(Duration.ofSeconds(10));
            assertThat(started).isNotNull();
            assertThat(started.state()).isEqualTo(State.IN_FLIGHT);
            assertThat(started.attempt()).isEqualTo(1);

            var afterRestart = new PostgresPushGoldenPipelineStageStateRepository(
                stageDatabase, stageTransactions
            ).start(lease, fixture.datasetId(), PushGoldenPipelineStageStatePort.Stage.SOURCE, input)
                .block(Duration.ofSeconds(10));
            assertThat(afterRestart).isNotNull();
            assertThat(afterRestart.state()).isEqualTo(State.IN_FLIGHT);
            assertThat(afterRestart.revision()).isEqualTo(started.revision());

            stageStates.heartbeat(lease, fixture.datasetId()).block(Duration.ofSeconds(10));
            Attempt heartbeated = stageStates.history(lease, fixture.datasetId()).single().block(Duration.ofSeconds(10));
            assertThat(heartbeated.revision()).isEqualTo(started.revision() + 1);
            assertThat(heartbeated.leaseUntil().isBefore(started.leaseUntil())).isFalse();

            Attempt failed = stageStates.fail(
                lease, fixture.datasetId(), PushGoldenPipelineStageStatePort.Stage.SOURCE, 1,
                "GOLDEN_STAGE_PROVIDER_REJECTED"
            ).block(Duration.ofSeconds(10));
            assertThat(failed).isNotNull();
            assertThat(failed.state()).isEqualTo(State.FAILED);
            Attempt retried = stageStates.start(
                lease, fixture.datasetId(), PushGoldenPipelineStageStatePort.Stage.SOURCE, input
            )
                .block(Duration.ofSeconds(10));
            assertThat(retried).isNotNull();
            assertThat(retried.attempt()).isEqualTo(2);
            assertThat(retried.state()).isEqualTo(State.IN_FLIGHT);
            assertThat(retried.logicalOperationSha256()).isEqualTo(started.logicalOperationSha256());
            assertThat(count(connection, """
                SELECT count(*) FROM push_quality_golden_pipeline_stage_events
                 WHERE run_id=? AND golden_dataset_id=?
                """, fixture.runId(), fixture.datasetId())).isEqualTo(5L);
        }
    }

    @Test
    void expiredInFlightStageBecomesUnknownOnlyUnderANewerParentFence() throws Exception {
        Fixture fixture = Fixture.create(1);
        Instant now = Instant.now();
        try (Connection connection = jdbc()) {
            seedBase(connection, fixture, now.plusSeconds(4));
        }
        Lease initial = new Lease(
            fixture.projectId(), fixture.programId(), fixture.runId(), WORKER, fixture.fencingToken(), 1L
        );
        stageStates.bindInputSnapshot(initial, fixture.datasetId()).block(Duration.ofSeconds(10));
        String input = hash("repository-expired-stage:" + fixture.datasetId());
        Attempt inFlight = stageStates.start(initial, fixture.datasetId(),
            PushGoldenPipelineStageStatePort.Stage.SOURCE, input).block(Duration.ofSeconds(10));
        assertThat(inFlight).isNotNull();
        assertThat(inFlight.state()).isEqualTo(State.IN_FLIGHT);

        org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(10)).until(
            () -> Instant.now().isAfter(inFlight.leaseUntil())
        );
        var runs = new PostgresPushGoldenPipelineRunRepository(stageDatabase, stageTransactions);
        Instant recoveredAt = Instant.now();
        var recovered = runs.startOrResume(new PushGoldenPipelineRunPort.StartCommand(
            fixture.runId(), fixture.projectId(), fixture.programId(),
            hash("configuration:" + fixture.runId()), hash("request:" + fixture.runId()),
            hash("idempotency:" + fixture.runId()), "recovered-stage-owner", UUID.randomUUID(), 1,
            recoveredAt, recoveredAt.plusSeconds(120)
        )).block(Duration.ofSeconds(10));
        assertThat(recovered).isNotNull();
        assertThat(recovered.fenceGeneration()).isGreaterThan(initial.fenceGeneration());
        Lease reclaimed = new Lease(fixture.projectId(), fixture.programId(), fixture.runId(), recovered.workerId(),
            recovered.fencingToken(), recovered.fenceGeneration());

        Attempt unknown = stageStates.recoverExpiredAsUnknown(reclaimed, fixture.datasetId(),
            PushGoldenPipelineStageStatePort.Stage.SOURCE, 1, FAILURE).block(Duration.ofSeconds(10));
        assertThat(unknown).isNotNull();
        assertThat(unknown.state()).isEqualTo(State.UNKNOWN);
        assertThat(unknown.fenceGeneration()).isEqualTo(reclaimed.fenceGeneration());
        assertThatThrownBy(() -> stageStates.start(reclaimed, fixture.datasetId(),
            PushGoldenPipelineStageStatePort.Stage.SOURCE, input).block(Duration.ofSeconds(10)))
            .hasMessageContaining("GOLDEN_PIPELINE_STAGE_UNKNOWN_REQUIRES_RESOLUTION");
    }

    @Test
    void expiredInFlightStageCanBeReclaimedWithoutCreatingANewLogicalOperation() throws Exception {
        Fixture fixture = Fixture.create(1);
        try (Connection connection = jdbc()) {
            seedBase(connection, fixture, Instant.now().plusSeconds(4));
        }
        Lease initial = new Lease(
            fixture.projectId(), fixture.programId(), fixture.runId(), WORKER, fixture.fencingToken(), 1L
        );
        stageStates.bindInputSnapshot(initial, fixture.datasetId()).block(Duration.ofSeconds(10));
        String input = hash("repository-reclaim-stage:" + fixture.datasetId());
        Attempt started = stageStates.start(initial, fixture.datasetId(),
            PushGoldenPipelineStageStatePort.Stage.SOURCE, input).block(Duration.ofSeconds(10));
        assertThat(started).isNotNull();

        org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(10)).until(
            () -> Instant.now().isAfter(started.leaseUntil())
        );
        var runs = new PostgresPushGoldenPipelineRunRepository(stageDatabase, stageTransactions);
        Instant recoveredAt = Instant.now();
        var recovered = runs.startOrResume(new PushGoldenPipelineRunPort.StartCommand(
            fixture.runId(), fixture.projectId(), fixture.programId(),
            hash("configuration:" + fixture.runId()), hash("request:" + fixture.runId()),
            hash("idempotency:" + fixture.runId()), "reclaim-stage-owner", UUID.randomUUID(), 1,
            recoveredAt, recoveredAt.plusSeconds(120)
        )).block(Duration.ofSeconds(10));
        assertThat(recovered).isNotNull();
        Lease reclaimedLease = new Lease(fixture.projectId(), fixture.programId(), fixture.runId(), recovered.workerId(),
            recovered.fencingToken(), recovered.fenceGeneration());

        Attempt reclaimed = stageStates.reclaimExpired(reclaimedLease, fixture.datasetId(),
            PushGoldenPipelineStageStatePort.Stage.SOURCE, 1).block(Duration.ofSeconds(10));
        assertThat(reclaimed).isNotNull();
        assertThat(reclaimed.state()).isEqualTo(State.IN_FLIGHT);
        assertThat(reclaimed.attempt()).isEqualTo(started.attempt());
        assertThat(reclaimed.logicalOperationSha256()).isEqualTo(started.logicalOperationSha256());
        assertThat(reclaimed.fenceGeneration()).isEqualTo(reclaimedLease.fenceGeneration());
        assertThatThrownBy(() -> stageStates.heartbeat(initial, fixture.datasetId()).block(Duration.ofSeconds(10)))
            .hasMessageContaining("GOLDEN_PIPELINE_STAGE_OWNER_FENCED");

        Attempt replay = stageStates.start(reclaimedLease, fixture.datasetId(),
            PushGoldenPipelineStageStatePort.Stage.SOURCE, input).block(Duration.ofSeconds(10));
        assertThat(replay).isNotNull();
        assertThat(replay.attempt()).isEqualTo(1);
        assertThat(replay.logicalOperationSha256()).isEqualTo(started.logicalOperationSha256());
        Attempt completed = stageStates.succeed(reclaimedLease, fixture.datasetId(),
            PushGoldenPipelineStageStatePort.Stage.SOURCE, 1, hash("repository-reclaim-output:" + fixture.datasetId()))
            .block(Duration.ofSeconds(10));
        assertThat(completed).isNotNull();
        assertThat(completed.state()).isEqualTo(State.SUCCEEDED);
    }

    @Test
    void fullStageWorkflowResumesCommittedStagesAfterRepositoryRestartWithoutReplayingThem() throws Exception {
        Fixture fixture = Fixture.create(1);
        Lease lease = new Lease(
            fixture.projectId(), fixture.programId(), fixture.runId(), WORKER, fixture.fencingToken(), 1L
        );
        Work work = new Work(lease, fixture.datasetId(), null);
        try (Connection connection = jdbc()) {
            seedAndBind(connection, fixture);
            complete(connection, fixture, STAGES.getFirst());
            complete(connection, fixture, STAGES.get(1));
        }

        PushGoldenPipelineStageEvidencePort evidence = mock(PushGoldenPipelineStageEvidencePort.class);
        PushGoldenReviewWaveCoordinator reviews = mock(PushGoldenReviewWaveCoordinator.class);
        PushGoldenNativeReadinessService readiness = mock(PushGoldenNativeReadinessService.class);
        PushGoldenNativeWaveBootstrap bootstrap = mock(PushGoldenNativeWaveBootstrap.class);
        PushGoldenNativeMaterializationService materializations = mock(PushGoldenNativeMaterializationService.class);
        PushGoldenNativeControlService controls = mock(PushGoldenNativeControlService.class);
        PushGoldenDatasetReleasePort releases = mock(PushGoldenDatasetReleasePort.class);
        UUID waveId = UUID.randomUUID();
        UUID controlId = UUID.randomUUID();
        UUID controlRunId = UUID.randomUUID();
        UUID successorId = UUID.randomUUID();
        String readinessHash = hash("workflow-ready:" + fixture.datasetId());
        String selectionHash = hash("workflow-selection:" + fixture.datasetId());
        String releaseHash = hash("workflow-release:" + fixture.datasetId());
        when(evidence.dataset(eq(lease), eq(fixture.datasetId()))).thenReturn(Mono.just(
            new PushGoldenPipelineStageEvidencePort.DatasetProgress(
                "RUNNING", null, null, "READY_TO_PUBLISH", readinessHash, waveId,
                "READY", selectionHash, 1, 1
            )
        ));
        when(evidence.control(eq(lease), eq(fixture.datasetId()))).thenReturn(Mono.just(
            new PushGoldenPipelineStageEvidencePort.ControlProgress(
                controlId, "RUNNING", null, controlRunId, "COMPLETED", successorId,
                "RELEASED", "APPROVED", null, releaseHash
            )
        ));
        when(releases.findContext(eq(fixture.projectId()), eq(fixture.datasetId()))).thenReturn(Mono.just(
            new PushGoldenDatasetReleasePort.ReleaseContext(
                fixture.datasetId(), fixture.programId(), fixture.projectId(), EVALUATOR,
                UUID.randomUUID(), 1, "READY_TO_PUBLISH", 1L, 1,
                hash("registry:" + fixture.datasetId()), hash("source:" + fixture.datasetId()), readinessHash,
                "ISOLATED", UUID.randomUUID(), hash("attestation:" + fixture.datasetId()),
                hash("oracle-contract:" + fixture.datasetId()), hash("compatibility:" + fixture.datasetId()),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), hash("revision:" + fixture.datasetId()),
                hash("oracle-manifest:" + fixture.datasetId()), releaseHash, null,
                "authority", hash("authority:" + fixture.datasetId()), "assurance", UUID.randomUUID()
            )
        ));
        when(controls.drain(eq(work))).thenReturn(Mono.just(PushGoldenNativeControlService.Disposition.COMPLETED));

        for (int index = 0; index < 7; index++) {
            PushGoldenPipelineStageStatePort restartedStates = new PostgresPushGoldenPipelineStageStateRepository(
                stageDatabase, stageTransactions
            );
            PushGoldenNativeStageWorkflow workflow = new PushGoldenNativeStageWorkflow(
                restartedStates, evidence, reviews, readiness, bootstrap, materializations, controls, releases
            );
            assertThat(workflow.advance(work).block(Duration.ofSeconds(10)))
                .isEqualTo(PushGoldenNativeStageWorkflow.Outcome.progressed());
        }

        List<Attempt> history = new PostgresPushGoldenPipelineStageStateRepository(stageDatabase, stageTransactions)
            .history(lease, fixture.datasetId()).collectList().block(Duration.ofSeconds(10));
        assertThat(history).hasSize(STAGES.size());
        assertThat(history).allSatisfy(attempt -> assertThat(attempt.state()).isEqualTo(State.SUCCEEDED));
        assertThat(history).extracting(Attempt::stage).containsExactlyInAnyOrder(
            PushGoldenPipelineStageStatePort.Stage.SOURCE,
            PushGoldenPipelineStageStatePort.Stage.IMPORT,
            PushGoldenPipelineStageStatePort.Stage.ANNOTATION,
            PushGoldenPipelineStageStatePort.Stage.ADJUDICATION,
            PushGoldenPipelineStageStatePort.Stage.READINESS,
            PushGoldenPipelineStageStatePort.Stage.MATERIALIZE,
            PushGoldenPipelineStageStatePort.Stage.CONTROL,
            PushGoldenPipelineStageStatePort.Stage.DECISION,
            PushGoldenPipelineStageStatePort.Stage.MANIFEST
        );
        verifyNoInteractions(reviews, readiness, bootstrap, materializations);
        verify(controls, times(2)).drain(work);
        verify(releases).findContext(fixture.projectId(), fixture.datasetId());
    }

    private static void seedAndBind(Connection connection, Fixture fixture) throws Exception {
        connection.setAutoCommit(false);
        try {
            seedBase(connection, fixture);
            bindImport(connection, fixture);
            for (UUID sourceItemId : fixture.sourceItemIds()) {
                bindSource(connection, fixture, sourceItemId);
            }
            connection.commit();
        } catch (Throwable failure) {
            connection.rollback();
            throw failure;
        } finally {
            connection.setAutoCommit(true);
        }
    }

    private static void seedBase(Connection connection, Fixture fixture) throws SQLException {
        seedBase(connection, fixture, Instant.now().plus(Duration.ofHours(1)));
    }

    private static void seedBase(Connection connection, Fixture fixture, Instant leaseUntil) throws SQLException {
        update(connection, "INSERT INTO test_case_projects(id) VALUES (?)", fixture.projectId());
        update(connection, """
            INSERT INTO push_quality_golden_programs(id,project_id,status)
            VALUES (?,?,'ACTIVE')
            """, fixture.programId(), fixture.projectId());
        update(connection, """
            INSERT INTO push_quality_golden_datasets(
                id,project_id,program_id,evaluator_code,status,authority_model,authority_manifest_hash
            ) VALUES (?,?,?,?, 'CORPUS_FROZEN', 'isolated-test-model', ?)
            """, fixture.datasetId(), fixture.projectId(), fixture.programId(), EVALUATOR,
            hash("authority:" + fixture.datasetId()));
        update(connection, """
            INSERT INTO push_quality_golden_pipeline_runs(
                id,project_id,program_id,configuration_fingerprint,request_fingerprint,idempotency_key_hash,
                stage,stage_rank,status,stage_completed,stage_required,source_item_count,packet_count,
                current_evaluator_code,failure_code,worker_id,fencing_token,fence_generation,lease_until,
                heartbeat_at,revision,started_at,updated_at,completed_at
            ) VALUES (?,?,?,?,?,?,'SOURCE',3,'RUNNING',0,9,?,0,?,NULL,?,?,1,
                ?,current_timestamp,1,current_timestamp,current_timestamp,NULL)
            """, fixture.runId(), fixture.projectId(), fixture.programId(), hash("configuration:" + fixture.runId()),
            hash("request:" + fixture.runId()), hash("idempotency:" + fixture.runId()),
            fixture.sourceItemIds().size(), EVALUATOR, WORKER, fixture.fencingToken(),
            leaseUntil.atOffset(ZoneOffset.UTC));
        update(connection, """
            INSERT INTO push_quality_golden_pipeline_run_datasets(
                run_id,project_id,golden_dataset_id,evaluator_code,stage,stage_rank,status,
                completed_count,required_count,failure_code,revision,updated_at
            ) VALUES (?,?,?,?,'SOURCE',3,'PENDING',0,9,NULL,1,clock_timestamp())
            """, fixture.runId(), fixture.projectId(), fixture.datasetId(), EVALUATOR);
        update(connection, """
            INSERT INTO push_quality_golden_dataset_imports(
                id,golden_dataset_id,project_id,evaluator_code,artifact_sha256,import_manifest_hash,row_count
            ) VALUES (?,?,?,?,?,?,?)
            """, fixture.importId(), fixture.datasetId(), fixture.projectId(), EVALUATOR,
            hash("artifact:" + fixture.importId()), hash("manifest:" + fixture.importId()),
            fixture.sourceItemIds().size());
        for (int index = 0; index < fixture.sourceItemIds().size(); index++) {
            UUID sourceId = fixture.sourceItemIds().get(index);
            int ordinal = index + 1;
            update(connection, """
                INSERT INTO push_quality_golden_dataset_source_items(
                    id,import_id,golden_dataset_id,project_id,evaluator_code,ordinal,content_sha256,
                    normalized_sha256,semantic_fingerprint,template_family_fingerprint
                ) VALUES (?,?,?,?,?,?,?,?,?,?)
                """, sourceId, fixture.importId(), fixture.datasetId(), fixture.projectId(), EVALUATOR, ordinal,
                hash("content:" + sourceId), hash("normalized:" + sourceId),
                hash("semantic:" + sourceId), hash("template:" + sourceId));
        }
    }

    private static void bindImport(Connection connection, Fixture fixture) throws SQLException {
        update(connection, """
            INSERT INTO push_quality_golden_pipeline_import_bindings(
                run_id,golden_dataset_id,project_id,evaluator_code,import_id,artifact_sha256,
                import_manifest_hash,row_count,binding_sha256
            ) VALUES (?,?,?,?,?,?,?,?,?)
            """, fixture.runId(), fixture.datasetId(), fixture.projectId(), EVALUATOR, fixture.importId(),
            hash("artifact:" + fixture.importId()), hash("manifest:" + fixture.importId()),
            fixture.sourceItemIds().size(), hash("import-binding:" + fixture.runId()));
    }

    private static void bindSource(Connection connection, Fixture fixture, UUID sourceItemId) throws SQLException {
        int ordinal = fixture.sourceItemIds().indexOf(sourceItemId) + 1;
        update(connection, """
            INSERT INTO push_quality_golden_pipeline_source_bindings(
                run_id,golden_dataset_id,project_id,evaluator_code,import_id,source_item_id,ordinal,
                content_sha256,normalized_sha256,semantic_fingerprint,template_family_fingerprint,binding_sha256
            ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)
            """, fixture.runId(), fixture.datasetId(), fixture.projectId(), EVALUATOR, fixture.importId(),
            sourceItemId, ordinal, hash("content:" + sourceItemId), hash("normalized:" + sourceItemId),
            hash("semantic:" + sourceItemId), hash("template:" + sourceItemId),
            hash("source-binding:" + fixture.runId() + ':' + sourceItemId));
    }

    private static void markParentAndDatasetFailed(Connection connection, Fixture fixture) throws SQLException {
        update(connection, """
            UPDATE push_quality_golden_pipeline_runs SET
                status='FAILED',failure_code=?,heartbeat_at=clock_timestamp(),
                updated_at=clock_timestamp(),completed_at=clock_timestamp(),revision=revision+1
             WHERE id=? AND project_id=?
            """, FAILURE, fixture.runId(), fixture.projectId());
        update(connection, """
            UPDATE push_quality_golden_pipeline_run_datasets SET
                status='FAILED',failure_code=?,revision=revision+1,updated_at=clock_timestamp()
             WHERE run_id=? AND golden_dataset_id=?
            """, DATASET_FAILURE, fixture.runId(), fixture.datasetId());
    }

    private static void complete(Connection connection, Fixture fixture, Stage stage) throws Exception {
        connection.setAutoCommit(false);
        try {
            insertPending(connection, fixture, stage, 1);
            appendEvent(connection, fixture, stage, 1, 1, "PENDING", null, null, null, null);
            claim(connection, fixture, stage, fixture.fencingToken());
            appendEvent(connection, fixture, stage, 1, 2, "IN_FLIGHT", null, null, WORKER, 1L);
            markSucceeded(connection, fixture, stage);
            appendEvent(connection, fixture, stage, 1, 3, "SUCCEEDED", outputHash(stage), null, WORKER, 1L);
            connection.commit();
        } catch (Throwable failure) {
            connection.rollback();
            throw failure;
        } finally {
            connection.setAutoCommit(true);
        }
    }

    private static void insertPending(Connection connection, Fixture fixture, Stage stage, int attempt)
        throws SQLException {
        update(connection, """
            INSERT INTO push_quality_golden_pipeline_stage_attempts(
                run_id,golden_dataset_id,project_id,evaluator_code,stage,stage_rank,attempt,state,
                logical_operation_sha256,input_sha256
            ) VALUES (?,?,?,?,?,?,?,'PENDING',?,?)
            """, fixture.runId(), fixture.datasetId(), fixture.projectId(), EVALUATOR, stage.name(), stage.rank(),
            attempt, operationHash(stage, attempt), inputHash(stage, attempt));
    }

    private static void claim(Connection connection, Fixture fixture, Stage stage, UUID fencingToken)
        throws SQLException {
        update(connection, """
            UPDATE push_quality_golden_pipeline_stage_attempts
               SET state='IN_FLIGHT', worker_id=?, fencing_token=?, fence_generation=1,
                   lease_until=clock_timestamp()+interval '30 minutes', heartbeat_at=clock_timestamp(),
                   revision=revision+1, updated_at=clock_timestamp()
             WHERE run_id=? AND golden_dataset_id=? AND stage=? AND attempt=1
            """, WORKER, fencingToken, fixture.runId(), fixture.datasetId(), stage.name());
    }

    private static void markSucceeded(Connection connection, Fixture fixture, Stage stage) throws SQLException {
        update(connection, """
            UPDATE push_quality_golden_pipeline_stage_attempts
               SET state='SUCCEEDED', output_sha256=?, heartbeat_at=clock_timestamp(),
                   completed_at=clock_timestamp(), revision=revision+1, updated_at=clock_timestamp()
             WHERE run_id=? AND golden_dataset_id=? AND stage=? AND attempt=1
            """, outputHash(stage), fixture.runId(), fixture.datasetId(), stage.name());
    }

    private static void markUnknown(Connection connection, Fixture fixture, Stage stage) throws SQLException {
        update(connection, """
            UPDATE push_quality_golden_pipeline_stage_attempts
               SET state='UNKNOWN', failure_code=?, heartbeat_at=clock_timestamp(),
                   completed_at=clock_timestamp(), revision=revision+1, updated_at=clock_timestamp()
             WHERE run_id=? AND golden_dataset_id=? AND stage=? AND attempt=1
            """, FAILURE, fixture.runId(), fixture.datasetId(), stage.name());
    }

    private static void appendEvent(
        Connection connection,
        Fixture fixture,
        Stage stage,
        int attempt,
        long revision,
        String state,
        String outputHash,
        String failureCode,
        String worker,
        Long fenceGeneration
    ) throws SQLException {
        long nextSequence = eventCount(connection, fixture) + 1;
        update(connection, """
            INSERT INTO push_quality_golden_pipeline_stage_events(
                run_id,golden_dataset_id,project_id,event_sequence,stage,attempt,attempt_revision,state,
                logical_operation_sha256,input_sha256,output_sha256,failure_code,worker_id,fence_generation,occurred_at
            ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,clock_timestamp())
            """, fixture.runId(), fixture.datasetId(), fixture.projectId(), nextSequence, stage.name(), attempt,
            revision, state, operationHash(stage, attempt), inputHash(stage, attempt), outputHash, failureCode,
            worker, fenceGeneration);
    }

    private static long eventCount(Connection connection, Fixture fixture) throws SQLException {
        return count(connection, """
            SELECT count(*) FROM push_quality_golden_pipeline_stage_events
             WHERE run_id=? AND golden_dataset_id=?
            """, fixture.runId(), fixture.datasetId());
    }

    private static long completedStageCount(Connection connection, Fixture fixture) throws SQLException {
        return count(connection, """
            SELECT count(*) FROM push_quality_golden_pipeline_stage_attempts
             WHERE run_id=? AND golden_dataset_id=? AND state='SUCCEEDED'
            """, fixture.runId(), fixture.datasetId());
    }

    private static long attemptCount(Connection connection, Fixture fixture, String stage) throws SQLException {
        return count(connection, """
            SELECT count(*) FROM push_quality_golden_pipeline_stage_attempts
             WHERE run_id=? AND golden_dataset_id=? AND stage=?
            """, fixture.runId(), fixture.datasetId(), stage);
    }

    private static String stageState(Connection connection, Fixture fixture, String stage) throws SQLException {
        return singleString(connection, """
            SELECT state FROM push_quality_golden_pipeline_stage_attempts
             WHERE run_id=? AND golden_dataset_id=? AND stage=? AND attempt=1
            """, fixture.runId(), fixture.datasetId(), stage);
    }

    private static String stageFailureCode(Connection connection, Fixture fixture, String stage) throws SQLException {
        return singleString(connection, """
            SELECT failure_code FROM push_quality_golden_pipeline_stage_attempts
             WHERE run_id=? AND golden_dataset_id=? AND stage=? AND attempt=1
            """, fixture.runId(), fixture.datasetId(), stage);
    }

    private static String datasetFailureCode(Connection connection, Fixture fixture) throws SQLException {
        return singleString(connection, """
            SELECT failure_code FROM push_quality_golden_pipeline_run_datasets
             WHERE run_id=? AND golden_dataset_id=?
            """, fixture.runId(), fixture.datasetId());
    }

    private static String singleString(Connection connection, String sql, Object... values) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, values);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getString(1);
            }
        }
    }

    private static boolean stageCompleted(Connection connection, Fixture fixture, String stage) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
            SELECT completed_at IS NOT NULL FROM push_quality_golden_pipeline_stage_attempts
             WHERE run_id=? AND golden_dataset_id=? AND stage=? AND attempt=1
            """)) {
            statement.setObject(1, fixture.runId());
            statement.setObject(2, fixture.datasetId());
            statement.setString(3, stage);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getBoolean(1);
            }
        }
    }

    private static long count(Connection connection, String sql, Object... values) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, values);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getLong(1);
            }
        }
    }

    private static boolean singleBoolean(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getBoolean(1);
        }
    }

    private static int update(Connection connection, String sql, Object... values) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, values);
            return statement.executeUpdate();
        }
    }

    private static void bind(PreparedStatement statement, Object... values) throws SQLException {
        for (int index = 0; index < values.length; index++) {
            statement.setObject(index + 1, values[index]);
        }
    }

    private static void assertViolation(SqlAction action, String code) {
        Throwable failure = catchThrowable(action::run);
        assertThat(failure).isInstanceOf(SQLException.class);
        assertThat(((SQLException) failure).getSQLState()).isEqualTo("23514");
        assertThat(failure).hasMessageContaining(code);
    }

    private static Connection jdbc() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private static String operationHash(Stage stage, int attempt) {
        return hash("operation:" + stage.name() + ':' + attempt);
    }

    private static String inputHash(Stage stage, int attempt) {
        return hash("input:" + stage.name() + ':' + attempt);
    }

    private static String outputHash(Stage stage) {
        return hash("output:" + stage.name());
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static String baseSchema() {
        return """
            CREATE TABLE test_case_projects(id UUID PRIMARY KEY);
            CREATE TABLE push_quality_golden_programs(
                id UUID PRIMARY KEY,
                project_id UUID NOT NULL REFERENCES test_case_projects(id),
                status TEXT NOT NULL,
                UNIQUE(id,project_id)
            );
            CREATE TABLE push_quality_golden_datasets(
                id UUID PRIMARY KEY,
                project_id UUID NOT NULL,
                program_id UUID NOT NULL,
                evaluator_code VARCHAR(120) NOT NULL,
                status TEXT NOT NULL,
                authority_model TEXT NOT NULL,
                authority_manifest_hash TEXT NOT NULL,
                UNIQUE(id,project_id,evaluator_code)
            );
            CREATE TABLE push_quality_golden_dataset_imports(
                id UUID PRIMARY KEY,
                golden_dataset_id UUID NOT NULL,
                project_id UUID NOT NULL,
                evaluator_code VARCHAR(120) NOT NULL,
                artifact_sha256 CHAR(64) NOT NULL,
                import_manifest_hash CHAR(64) NOT NULL,
                row_count INTEGER NOT NULL,
                UNIQUE(id,golden_dataset_id,project_id,evaluator_code)
            );
            CREATE TABLE push_quality_golden_dataset_source_items(
                id UUID PRIMARY KEY,
                import_id UUID NOT NULL,
                golden_dataset_id UUID NOT NULL,
                project_id UUID NOT NULL,
                evaluator_code VARCHAR(120) NOT NULL,
                ordinal INTEGER NOT NULL,
                content_sha256 CHAR(64) NOT NULL,
                normalized_sha256 CHAR(64) NOT NULL,
                semantic_fingerprint CHAR(64) NOT NULL,
                template_family_fingerprint CHAR(64) NOT NULL,
                UNIQUE(id,golden_dataset_id,project_id,evaluator_code)
            );
            """;
    }

    private record Stage(String name, int rank) { }

    private record Fixture(
        UUID projectId,
        UUID programId,
        UUID datasetId,
        UUID runId,
        UUID importId,
        UUID fencingToken,
        List<UUID> sourceItemIds
    ) {
        static Fixture create(int sourceCount) {
            List<UUID> sourceItems = new ArrayList<>();
            for (int index = 0; index < sourceCount; index++) {
                sourceItems.add(UUID.randomUUID());
            }
            return new Fixture(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), List.copyOf(sourceItems)
            );
        }
    }

    @FunctionalInterface
    private interface SqlAction {
        void run() throws Exception;
    }
}
