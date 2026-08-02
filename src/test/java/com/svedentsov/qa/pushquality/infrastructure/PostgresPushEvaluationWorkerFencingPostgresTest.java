package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluationBatchPorts
        .FencedBatchCommitter;
import com.svedentsov.qa.pushquality.application.PushEvaluationBatchPorts
        .StagedEvaluationBatch;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.IngestionArtifactBatch;
import com.svedentsov.qa.pushquality.application.PushImprovementPlanAssembler;
import com.svedentsov.qa.pushquality.application.PushMetricDefinitionRegistry;
import com.svedentsov.qa.pushquality.application.PushMetricSnapshotAssembler;
import com.svedentsov.qa.pushquality.application.PushRemediationDefinitionRegistry;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ContentField;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleEvidence;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.RowDecision;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.SoftScore;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.EvaluationContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.ContentMeasurements;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.PersistedRowEvaluation;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageOutcome;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ReviewAction;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ReviewCommand;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticCompletion;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.PushEvaluationFilter;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.DashboardPayload;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotDraft;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotIdentity;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotSelection;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer.RowDuplicateSignal;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.IngestedRow;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.IngestionContext;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.HARD_GATE_POLICY_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.SCORE_DEFINITION_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.THRESHOLD_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.FILTER_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.METRIC_CATALOG_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.METRIC_DEFINITION_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.sha256;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.stableSnapshotId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PostgresPushEvaluationWorkerFencingPostgresTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000001"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000002"
    );
    private static final UUID SEMANTIC_DISABLED_PROFILE_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000003"
    );
    private static final String OWNER_ID = "owner-1";
    private static final String CONFIG_FINGERPRINT = "a".repeat(64);
    private static final Instant STARTED_AT =
            Instant.parse("2026-07-28T08:00:00Z");

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("qa_agent_platform_push_worker_fencing")
                    .withUsername("qa")
                    .withPassword("qa");

    private static PostgresPushEvaluationWorkRepository workRepository;
    private static PostgresPushCsvIngestionRepository ingestionRepository;
    private static PostgresPushEvaluationRepository evaluationRepository;
    private static PostgresPushRowDetailRepository rowDetailRepository;
    private static PostgresPushMetricQueryRepository metricRepository;
    private static DatabaseClient database;
    private static R2dbcTransactionManager transactionManager;
    private static ObjectMapper objectMapper;

    @BeforeAll
    static void prepareDatabase() throws SQLException {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            statement.execute("""
                    CREATE TABLE test_case_projects (
                        id UUID PRIMARY KEY,
                        name VARCHAR(255) NOT NULL,
                        created_by VARCHAR(255) NOT NULL
                    )
                    """);
            statement.executeUpdate("""
                    INSERT INTO test_case_projects(id, name, created_by)
                    VALUES ('%s', 'Push worker fencing test', '%s')
                    """.formatted(PROJECT_ID, OWNER_ID));
            PushQualityMigrationTestSupport
                    .createChatSourceBindingBaseline(statement);
        }

        Flyway flyway = Flyway.configure()
                .dataSource(
                        POSTGRES.getJdbcUrl(),
                        POSTGRES.getUsername(),
                        POSTGRES.getPassword()
                )
                .locations("classpath:db/migration")
                .baselineVersion("466")
                .load();
        flyway.baseline();
        flyway.migrate();

        ConnectionFactory connectionFactory = ConnectionFactories.get(
                "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                        + POSTGRES.getPassword() + "@" + POSTGRES.getHost()
                        + ":" + POSTGRES.getMappedPort(5432) + "/"
                        + POSTGRES.getDatabaseName()
        );
        database = DatabaseClient.create(connectionFactory);
        transactionManager = new R2dbcTransactionManager(connectionFactory);
        objectMapper = new ObjectMapper().findAndRegisterModules();
        workRepository = new PostgresPushEvaluationWorkRepository(
                database,
                transactionManager,
                objectMapper
        );
        ingestionRepository = new PostgresPushCsvIngestionRepository(
                database,
                transactionManager,
                objectMapper
        );
        evaluationRepository = new PostgresPushEvaluationRepository(
                database,
                transactionManager,
                objectMapper
        );
        rowDetailRepository = new PostgresPushRowDetailRepository(
                database,
                transactionManager,
                objectMapper
        );
        metricRepository = new PostgresPushMetricQueryRepository(
                database,
                transactionManager,
                objectMapper
        );
    }

    @BeforeEach
    void resetDatabase() throws SQLException {
        execute("DROP TRIGGER IF EXISTS test_delay_evaluation_batch_staging "
                + "ON push_evaluation_batch_staging");
        execute("DROP FUNCTION IF EXISTS "
                + "test_delay_evaluation_batch_staging()");
        execute("DROP TRIGGER IF EXISTS test_suppress_terminal_job_update "
                + "ON push_evaluation_jobs");
        execute("DROP FUNCTION IF EXISTS test_suppress_terminal_job_update()");
        execute("DROP TRIGGER IF EXISTS test_fail_ingestion_commit "
                + "ON push_evaluation_jobs");
        execute("DROP FUNCTION IF EXISTS test_fail_ingestion_commit()");
        execute("TRUNCATE TABLE push_evaluation_profiles CASCADE");
        execute("""
                INSERT INTO push_evaluation_profiles (
                    id, project_id, name, version, status,
                    profile_schema_version, platform_profile, brand_policy,
                    rules_json, thresholds_json, model_capability_profile,
                    calibration_policy, config_fingerprint, created_by
                ) VALUES
                (
                    '%s', '%s', 'default', 1, 'PUBLISHED',
                    'push-evaluation-profile-v1', '{}', '{}', '{}', '{}',
                    '{}', '{}', '%s', '%s'
                ),
                (
                    '%s', '%s', 'semantic-disabled', 1, 'PUBLISHED',
                    'push-evaluation-profile-v1', '{}', '{}', '{}',
                    '{"semanticEvaluation":{"enabled":false}}',
                    '{}', '{}', '%s', '%s'
                )
                """.formatted(
                PROFILE_ID,
                PROJECT_ID,
                CONFIG_FINGERPRINT,
                OWNER_ID,
                SEMANTIC_DISABLED_PROFILE_ID,
                PROJECT_ID,
                CONFIG_FINGERPRINT,
                OWNER_ID
        ));
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void exactLeaseExpiryFencesEveryMutationAndAllowsImmediateReclaim()
            throws SQLException {
        UUID runId = seedRun(RunStatus.VALIDATING, 1, 0);
        seedJob(runId);
        var readySnapshot = workRepository.queueSnapshot().block();
        assertThat(readySnapshot).isNotNull();
        assertThat(readySnapshot.depth()).isOne();
        assertThat(readySnapshot.oldestReadyAge())
                .isGreaterThanOrEqualTo(Duration.ZERO);
        Instant beforeClaim = Instant.now();
        ClaimedJob firstClaim = workRepository.claimNext(
                "worker-a",
                Instant.parse("2099-01-01T00:00:00Z"),
                Duration.ofMinutes(1)
        ).block();
        Instant afterClaim = Instant.now();
        assertThat(firstClaim.profileVersion()).isEqualTo(1);
        assertThat(firstClaim.startedAt()).isEqualTo(STARTED_AT);
        assertThat(workRepository.queueSnapshot().block().depth()).isZero();

        assertThat(firstClaim).isNotNull();
        assertThat(firstClaim.leaseExpiresAt()).isBetween(
                beforeClaim.plusSeconds(55),
                afterClaim.plusSeconds(65)
        );
        assertThat(workRepository.renewLease(
                firstClaim,
                Instant.EPOCH,
                Duration.ofSeconds(5)
        ).block()).isTrue();
        assertThat(instant("""
                SELECT lease_expires_at
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId)))
                .isAfterOrEqualTo(firstClaim.leaseExpiresAt());
        execute("""
                UPDATE push_evaluation_jobs
                   SET lease_expires_at = clock_timestamp()
                 WHERE run_id = '%s'
                """.formatted(runId));
        assertThat(workRepository.renewLease(
                firstClaim,
                Instant.parse("2099-01-01T00:00:00Z"),
                Duration.ofMinutes(1)
        ).block()).isFalse();
        assertThat(workRepository.queueSnapshot().block().depth()).isOne();
        StageOutcome outcome = StageOutcome.progressed(
                1,
                1,
                0,
                0,
                "CSV_VALIDATED"
        );

        assertThatThrownBy(() -> workRepository.advance(
                firstClaim,
                outcome,
                RunStatus.EVALUATING,
                STARTED_AT.plusSeconds(2)
        ).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("lease was lost");
        assertThat(workRepository.retry(
                firstClaim,
                "TRANSIENT_FAILURE",
                Duration.ofSeconds(5)
        ).block()).isFalse();
        assertThatThrownBy(() -> workRepository.fail(
                firstClaim,
                "TERMINAL_FAILURE",
                STARTED_AT.plusSeconds(2)
        ).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("lease was lost");

        assertThat(runStatus(runId)).isEqualTo("VALIDATING");
        assertThat(jobStatus(runId)).isEqualTo("CLAIMED");
        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_state_events
                 WHERE run_id = '%s'
                """.formatted(runId))).isZero();

        ClaimedJob reclaimed = workRepository.claimNext(
                "worker-b",
                Instant.EPOCH,
                Duration.ofMinutes(1)
        ).block();
        assertThat(reclaimed).isNotNull();
        assertThat(reclaimed.attemptCount()).isEqualTo(2);
        assertThat(reclaimed.leaseToken()).isNotEqualTo(firstClaim.leaseToken());
        assertThat(workRepository.queueSnapshot().block().depth()).isZero();
        assertThat(workRepository.advance(
                reclaimed,
                outcome,
                RunStatus.EVALUATING,
                STARTED_AT.plusSeconds(3)
        ).block()).isTrue();
        assertThat(runStatus(runId)).isEqualTo("EVALUATING");
        assertThat(jobStatus(runId)).isEqualTo("QUEUED");
    }

    @Test
    void claimAndRenewUseDatabaseClockDespiteExtremeCallerClockSkew()
            throws SQLException {
        UUID runId = seedRun(RunStatus.VALIDATING, 1, 0);
        seedJob(runId);
        Instant beforeClaim = Instant.now();

        ClaimedJob claim = workRepository.claimNext(
                "clock-skew-worker",
                Instant.parse("2099-01-01T00:00:00Z"),
                Duration.ofMinutes(1)
        ).block();

        Instant afterClaim = Instant.now();
        assertThat(claim).isNotNull();
        assertThat(claim.leaseExpiresAt()).isBetween(
                beforeClaim.plusSeconds(55),
                afterClaim.plusSeconds(65)
        );
        assertThat(workRepository.claimNext(
                "future-clock-reclaimer",
                Instant.parse("2199-01-01T00:00:00Z"),
                Duration.ofMinutes(1)
        ).block()).isNull();

        Instant beforeRenew = Instant.now();
        assertThat(workRepository.renewLease(
                claim,
                Instant.EPOCH,
                Duration.ofMinutes(1)
        ).block()).isTrue();
        Instant afterRenew = Instant.now();
        assertThat(instant("""
                SELECT lease_expires_at
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId))).isBetween(
                beforeRenew.plusSeconds(55),
                afterRenew.plusSeconds(65)
        );
    }

    @Test
    void stageSchedulingUsesDatabaseClockAndResetsAttemptBudgetPerStage()
            throws SQLException {
        UUID runId = seedRun(RunStatus.VALIDATING, 1, 0);
        seedJob(runId);
        ClaimedJob validating = workRepository.claimNext(
                "database-clock-validation",
                Instant.parse("2199-01-01T00:00:00Z"),
                Duration.ofMinutes(1)
        ).block();
        assertThat(validating).isNotNull();
        assertThat(validating.attemptCount()).isEqualTo(1);
        Instant beforeValidation = instant("SELECT clock_timestamp()");

        assertThat(workRepository.advance(
                validating,
                StageOutcome.progressed(1, 1, 0, 0, "CSV_INGESTED"),
                RunStatus.EVALUATING,
                Instant.parse("2199-01-01T00:00:00Z")
        ).block()).isTrue();

        Instant afterValidation = instant("SELECT clock_timestamp()");
        Instant validationTransition = instant("""
                SELECT occurred_at
                  FROM push_evaluation_state_events
                 WHERE run_id = '%s'
                   AND new_status = 'EVALUATING'
                """.formatted(runId));
        assertThat(validationTransition).isBetween(
                beforeValidation,
                afterValidation
        );
        assertThat(instant("""
                SELECT next_attempt_at
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId))).isEqualTo(validationTransition);
        assertThat(count("""
                SELECT attempt_count
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId))).isZero();

        ClaimedJob firstEvaluation = workRepository.claimNext(
                "database-clock-evaluation-a",
                Instant.EPOCH,
                Duration.ofMinutes(1)
        ).block();
        assertThat(firstEvaluation).isNotNull();
        assertThat(firstEvaluation.attemptCount()).isEqualTo(1);
        Instant beforeRetry = instant("SELECT clock_timestamp()");
        assertThat(workRepository.retry(
                firstEvaluation,
                "EVALUATION_TRANSIENT",
                Duration.ofSeconds(5)
        ).block()).isTrue();
        Instant afterRetry = instant("SELECT clock_timestamp()");
        Instant retryDeadline = instant("""
                SELECT next_attempt_at
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId));
        assertThat(retryDeadline).isBetween(
                beforeRetry.plusSeconds(5),
                afterRetry.plusSeconds(5)
        );
        assertThat(workRepository.claimNext(
                "future-clock-cannot-bypass-backoff",
                Instant.parse("2199-01-01T00:00:00Z"),
                Duration.ofMinutes(1)
        ).block()).isNull();

        execute("""
                UPDATE push_evaluation_jobs
                   SET next_attempt_at = clock_timestamp()
                 WHERE run_id = '%s'
                """.formatted(runId));
        ClaimedJob retriedEvaluation = workRepository.claimNext(
                "database-clock-evaluation-b",
                Instant.EPOCH,
                Duration.ofMinutes(1)
        ).block();
        assertThat(retriedEvaluation).isNotNull();
        assertThat(retriedEvaluation.attemptCount()).isEqualTo(2);
        assertThat(workRepository.advance(
                retriedEvaluation,
                StageOutcome.progressed(
                        1,
                        1,
                        1,
                        0,
                        "DETERMINISTIC_EVALUATION_COMPLETED"
                ),
                RunStatus.AGGREGATING,
                Instant.parse("1900-01-01T00:00:00Z")
        ).block()).isTrue();
        assertThat(count("""
                SELECT count(*)
                  FROM push_agentops_publication_outbox
                 WHERE run_id = '%s'
                """.formatted(runId))).isZero();
        assertThat(count("""
                SELECT attempt_count
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId))).isZero();

        ClaimedJob aggregating = workRepository.claimNext(
                "database-clock-aggregation",
                Instant.parse("2199-01-01T00:00:00Z"),
                Duration.ofMinutes(1)
        ).block();
        assertThat(aggregating).isNotNull();
        assertThat(aggregating.attemptCount()).isEqualTo(1);
        assertThat(workRepository.retry(
                aggregating,
                "AGGREGATION_TRANSIENT",
                Duration.ofSeconds(1)
        ).block()).isTrue();
        assertThat(jobStatus(runId)).isEqualTo("RETRY_WAIT");
        execute("""
                UPDATE push_evaluation_jobs
                   SET next_attempt_at = clock_timestamp()
                 WHERE run_id = '%s'
                """.formatted(runId));
        ClaimedJob retriedAggregation = workRepository.claimNext(
                "database-clock-aggregation-retry",
                Instant.EPOCH,
                Duration.ofMinutes(1)
        ).block();
        assertThat(retriedAggregation).isNotNull();
        assertThat(retriedAggregation.attemptCount()).isEqualTo(2);
        StageOutcome completed = new StageOutcome(
                1,
                1,
                1,
                0,
                98.0,
                "PASS",
                "VERDICT_AGGREGATED",
                Map.of()
        );
        Instant beforeCompletion = instant("SELECT clock_timestamp()");
        assertThat(workRepository.advance(
                retriedAggregation,
                completed,
                RunStatus.COMPLETED,
                Instant.parse("1900-01-01T00:00:00Z")
        ).block()).isTrue();
        Instant afterCompletion = instant("SELECT clock_timestamp()");
        Instant completedAt = instant("""
                SELECT completed_at
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId));
        assertThat(completedAt).isBetween(beforeCompletion, afterCompletion);
        assertThat(instant("""
                SELECT updated_at
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId))).isEqualTo(completedAt);
        assertThat(instant("""
                SELECT occurred_at
                  FROM push_evaluation_state_events
                 WHERE run_id = '%s'
                   AND new_status = 'COMPLETED'
                """.formatted(runId))).isEqualTo(completedAt);
        assertThat(count("""
                SELECT count(*)
                  FROM push_agentops_publication_outbox
                 WHERE run_id = '%s'
                   AND project_id = '%s'
                   AND publication_type = 'COMPLETED_BATCH_SCORECARD'
                   AND status = 'PENDING'
                """.formatted(runId, PROJECT_ID))).isEqualTo(1);
    }

    @Test
    void reclaimedClaimResumesFromDurableCheckpointAndRejectsStaleBatch()
            throws SQLException {
        UUID runId = seedRun(RunStatus.VALIDATING, 2, 0);
        seedJob(runId);
        ClaimedJob firstClaim = workRepository.claimNext(
                "checkpoint-worker-a",
                Instant.EPOCH,
                Duration.ofMinutes(1)
        ).block();
        assertThat(firstClaim).isNotNull();
        IngestionContext context = ingestionRepository.loadContext(
                PROJECT_ID,
                runId
        ).block();
        assertThat(context).isNotNull();
        IngestedRow firstRow = ingestedRow(runId, 1);
        IngestedRow secondRow = ingestedRow(runId, 2);

        ingestionRepository.persistRows(
                firstClaim,
                context,
                List.of(firstRow)
        ).block();
        assertThat(count("""
                SELECT checkpoint_row_number
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId))).isEqualTo(1);
        execute("""
                UPDATE push_evaluation_jobs
                   SET lease_expires_at = clock_timestamp()
                 WHERE run_id = '%s'
                """.formatted(runId));

        ClaimedJob reclaimed = workRepository.claimNext(
                "checkpoint-worker-b",
                Instant.parse("2199-01-01T00:00:00Z"),
                Duration.ofMinutes(1)
        ).block();
        assertThat(reclaimed).isNotNull();
        assertThat(reclaimed.checkpointRowNumber()).isEqualTo(1);
        assertThat(reclaimed.leaseToken()).isNotEqualTo(firstClaim.leaseToken());

        assertThatThrownBy(() -> ingestionRepository.persistRows(
                firstClaim,
                context,
                List.of(secondRow)
        ).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("worker lease or checkpoint was lost");
        ingestionRepository.persistRows(
                reclaimed,
                context,
                List.of(secondRow)
        ).block();

        assertThat(count("""
                SELECT checkpoint_row_number
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId))).isEqualTo(2);
        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_rows
                 WHERE run_id = '%s'
                """.formatted(runId))).isEqualTo(2);
        assertThat(workRepository.advance(
                reclaimed,
                StageOutcome.progressed(2, 2, 0, 0, "CSV_INGESTED"),
                RunStatus.EVALUATING,
                STARTED_AT.plusSeconds(2)
        ).block()).isTrue();
        assertThat(count("""
                SELECT checkpoint_row_number
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId))).isZero();
    }

    @Test
    void exactReplayCrossingLeaseExpiryFailsFinalCasBeforeCommit()
            throws SQLException {
        UUID runId = seedRun(RunStatus.VALIDATING, 1, 0);
        seedJob(runId);
        ClaimedJob claim = workRepository.claimNext(
                "replay-expiry-worker",
                Instant.EPOCH,
                Duration.ofMinutes(1)
        ).block();
        assertThat(claim).isNotNull();
        IngestionContext context = ingestionRepository.loadContext(
                PROJECT_ID,
                runId
        ).block();
        assertThat(context).isNotNull();
        IngestedRow row = ingestedRow(runId, 1);
        ingestionRepository.persistRows(claim, context, List.of(row)).block();
        AtomicBoolean priorArtifactExists = new AtomicBoolean(true);
        AtomicBoolean rollbackObserved = new AtomicBoolean();
        IngestionArtifactBatch delayedReplay = new IngestionArtifactBatch() {
            @Override
            public Mono<Void> promote() {
                return Mono.delay(Duration.ofSeconds(2)).then();
            }

            @Override
            public Mono<Void> rollback(boolean advancingCheckpoint) {
                rollbackObserved.set(true);
                if (advancingCheckpoint) {
                    priorArtifactExists.set(false);
                }
                return Mono.empty();
            }

            @Override
            public Mono<Void> discardStaging() {
                return Mono.empty();
            }
        };
        execute("""
                UPDATE push_evaluation_jobs
                   SET lease_expires_at = clock_timestamp() + interval '1 second'
                 WHERE run_id = '%s'
                """.formatted(runId));

        assertThatThrownBy(() -> ingestionRepository.persistRows(
                claim,
                context,
                List.of(row),
                delayedReplay
        ).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("final batch fence was lost");

        assertThat(rollbackObserved).isTrue();
        assertThat(priorArtifactExists).isTrue();
        assertThat(count("""
                SELECT checkpoint_row_number
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId))).isEqualTo(1);
        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_rows
                 WHERE run_id = '%s'
                """.formatted(runId))).isEqualTo(1);
        ClaimedJob reclaimed = workRepository.claimNext(
                "replay-expiry-reclaimer",
                Instant.parse("1900-01-01T00:00:00Z"),
                Duration.ofMinutes(1)
        ).block();
        assertThat(reclaimed).isNotNull();
        assertThat(reclaimed.leaseToken()).isNotEqualTo(claim.leaseToken());
        assertThatThrownBy(() -> ingestionRepository.persistRows(
                claim,
                context,
                List.of(row)
        ).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("worker lease or checkpoint was lost");
    }

    @Test
    void deferredCommitFailureCompensatesPromotedArtifactUnderRunLock()
            throws SQLException {
        UUID runId = seedRun(RunStatus.VALIDATING, 1, 0);
        seedJob(runId);
        ClaimedJob claim = workRepository.claimNext(
                "commit-compensation-worker",
                Instant.EPOCH,
                Duration.ofMinutes(1)
        ).block();
        assertThat(claim).isNotNull();
        IngestionContext context = ingestionRepository.loadContext(
                PROJECT_ID,
                runId
        ).block();
        assertThat(context).isNotNull();
        IngestedRow row = ingestedRow(runId, 1);
        AtomicBoolean finalArtifactExists = new AtomicBoolean();
        AtomicBoolean rollbackObserved = new AtomicBoolean();
        IngestionArtifactBatch artifacts = new IngestionArtifactBatch() {
            @Override
            public Mono<Void> promote() {
                return Mono.fromRunnable(() -> finalArtifactExists.set(true));
            }

            @Override
            public Mono<Void> rollback(boolean advancingCheckpoint) {
                rollbackObserved.set(true);
                if (advancingCheckpoint) {
                    finalArtifactExists.set(false);
                }
                return Mono.empty();
            }

            @Override
            public Mono<Void> discardStaging() {
                return Mono.empty();
            }
        };
        installDeferredCommitFailure();

        try {
            assertThatThrownBy(() -> ingestionRepository.persistRows(
                    claim,
                    context,
                    List.of(row),
                    artifacts
            ).block())
                    .hasMessageContaining("test deferred ingestion commit failure");
        } finally {
            execute("DROP TRIGGER IF EXISTS test_fail_ingestion_commit "
                    + "ON push_evaluation_jobs");
            execute("DROP FUNCTION IF EXISTS test_fail_ingestion_commit()");
        }

        assertThat(rollbackObserved).isTrue();
        assertThat(finalArtifactExists).isFalse();
        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_rows
                 WHERE run_id = '%s'
                """.formatted(runId))).isZero();
        assertThat(count("""
                SELECT checkpoint_row_number
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId))).isZero();
    }

    @Test
    void projectLeaseOwnerAndTokenFenceWorkerMutations() throws SQLException {
        UUID runId = seedRun(RunStatus.VALIDATING, 1, 0);
        seedJob(runId);
        ClaimedJob claim = workRepository.claimNext(
                "worker-a",
                STARTED_AT.plusSeconds(1),
                Duration.ofMinutes(1)
        ).block();
        assertThat(claim).isNotNull();

        ClaimedJob wrongProject = copyClaim(
                claim,
                UUID.randomUUID(),
                claim.leaseOwner(),
                claim.leaseToken()
        );
        ClaimedJob wrongOwner = copyClaim(
                claim,
                claim.projectId(),
                "worker-b",
                claim.leaseToken()
        );
        ClaimedJob wrongToken = copyClaim(
                claim,
                claim.projectId(),
                claim.leaseOwner(),
                UUID.randomUUID()
        );

        assertThatThrownBy(() -> workRepository.advance(
                wrongProject,
                StageOutcome.progressed(1, 1, 0, 0, "CSV_VALIDATED"),
                RunStatus.EVALUATING,
                STARTED_AT.plusSeconds(2)
        ).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("run disappeared");
        assertThat(workRepository.retry(
                wrongOwner,
                "TRANSIENT_FAILURE",
                Duration.ofSeconds(5)
        ).block()).isFalse();
        assertThatThrownBy(() -> workRepository.fail(
                wrongToken,
                "TERMINAL_FAILURE",
                STARTED_AT.plusSeconds(2)
        ).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("lease was lost");

        assertThat(runStatus(runId)).isEqualTo("VALIDATING");
        assertThat(jobStatus(runId)).isEqualTo("CLAIMED");
        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_state_events
                 WHERE run_id = '%s'
                """.formatted(runId))).isZero();

        assertThat(workRepository.fail(
                claim,
                "TERMINAL_FAILURE",
                STARTED_AT.plusSeconds(3)
        ).block()).isTrue();
        assertThat(runStatus(runId)).isEqualTo("FAILED");
        assertThat(jobStatus(runId)).isEqualTo("FAILED");
    }

    @Test
    void terminalFailureUsesOneDatabaseTimestampDespiteFutureCallerClock()
            throws SQLException {
        UUID runId = seedRun(RunStatus.VALIDATING, 1, 0);
        seedJob(runId);
        ClaimedJob claim = workRepository.claimNext(
                "database-clock-failure",
                Instant.parse("2199-01-01T00:00:00Z"),
                Duration.ofMinutes(1)
        ).block();
        assertThat(claim).isNotNull();
        Instant beforeFailure = instant("SELECT clock_timestamp()");

        assertThat(workRepository.fail(
                claim,
                "CSV_CONTRACT_INVALID",
                Instant.parse("2199-01-01T00:00:00Z")
        ).block()).isTrue();

        Instant afterFailure = instant("SELECT clock_timestamp()");
        Instant failedAt = instant("""
                SELECT completed_at
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId));
        assertThat(failedAt).isBetween(beforeFailure, afterFailure);
        assertThat(instant("""
                SELECT occurred_at
                  FROM push_evaluation_state_events
                 WHERE run_id = '%s'
                   AND new_status = 'FAILED'
                """.formatted(runId))).isEqualTo(failedAt);
        assertThat(instant("""
                SELECT updated_at
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId))).isEqualTo(failedAt);
    }

    @Test
    void terminalJobWriteFailureRollsBackRunAndStateEvent() throws SQLException {
        installTerminalJobUpdateSuppressor();
        try {
            UUID completingRunId = seedRun(RunStatus.AGGREGATING, 1, 1);
            seedJob(completingRunId);
            ClaimedJob completing = workRepository.claimNext(
                    "worker-complete",
                    STARTED_AT.plusSeconds(1),
                    Duration.ofMinutes(1)
            ).block();
            assertThat(completing).isNotNull();
            StageOutcome completed = new StageOutcome(
                    1,
                    1,
                    1,
                    0,
                    98.0,
                    "PASS",
                    "VERDICT_AGGREGATED",
                    Map.of()
            );

            assertThatThrownBy(() -> workRepository.advance(
                    completing,
                    completed,
                    RunStatus.COMPLETED,
                    STARTED_AT.plusSeconds(2)
            ).block())
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("job stage update was fenced");
            assertAtomicRollback(completingRunId, "AGGREGATING");

            UUID failingRunId = seedRun(RunStatus.VALIDATING, 1, 0);
            seedJob(failingRunId);
            ClaimedJob failing = workRepository.claimNext(
                    "worker-fail",
                    STARTED_AT.plusSeconds(3),
                    Duration.ofMinutes(1)
            ).block();
            assertThat(failing).isNotNull();

            assertThatThrownBy(() -> workRepository.fail(
                    failing,
                    "CSV_CONTRACT_INVALID",
                    STARTED_AT.plusSeconds(4)
            ).block())
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("terminal job update was fenced");
            assertAtomicRollback(failingRunId, "VALIDATING");
        } finally {
            execute("DROP TRIGGER IF EXISTS test_suppress_terminal_job_update "
                    + "ON push_evaluation_jobs");
            execute("DROP FUNCTION IF EXISTS test_suppress_terminal_job_update()");
        }
    }

    @Test
    void cancelledValidationRejectsNewRowsAndPreservesCommittedRows()
            throws SQLException {
        UUID runId = seedRun(RunStatus.VALIDATING, 2, 0);
        seedJob(runId);
        ClaimedJob claim = workRepository.claimNext(
                "worker-validation-cancel",
                Instant.EPOCH,
                Duration.ofMinutes(1)
        ).block();
        assertThat(claim).isNotNull();
        IngestionContext context = ingestionRepository.loadContext(
                PROJECT_ID,
                runId
        ).block();
        assertThat(context).isNotNull();
        IngestedRow committed = ingestedRow(runId, 1);
        IngestedRow rejected = ingestedRow(runId, 2);

        IngestionContext forgedOwner = new IngestionContext(
                context.runId(),
                context.projectId(),
                "different-owner",
                context.sourceArtifactUri(),
                context.columnMapping(),
                context.expectedRows(),
                context.profileVersion(),
                context.configFingerprint(),
                context.startedAt()
        );
        assertThatThrownBy(() -> ingestionRepository.persistRows(
                claim,
                forgedOwner,
                List.of(committed)
        ).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no longer writable");
        assertThat(count("SELECT count(*) FROM push_evaluation_rows")).isZero();

        ingestionRepository.persistRows(
                claim,
                context,
                List.of(committed)
        ).block();
        cancelRun(runId, STARTED_AT.plusSeconds(3));

        assertThatThrownBy(() -> ingestionRepository.persistRows(
                claim,
                context,
                List.of(rejected)
        ).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no longer writable");
        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_rows
                 WHERE run_id = '%s'
                """.formatted(runId))).isOne();
        assertThat(count("""
                SELECT count(*)
                  FROM push_content_revisions
                 WHERE id = '%s'
                """.formatted(committed.contentRevisionId()))).isOne();
        assertThat(count("""
                SELECT count(*)
                  FROM push_content_revisions
                 WHERE id = '%s'
                """.formatted(rejected.contentRevisionId()))).isZero();
    }

    @Test
    void cancelledEvaluationRejectsNewEvaluationsAndPreservesDiagnostics()
            throws SQLException {
        UUID runId = seedRun(RunStatus.VALIDATING, 2, 0);
        seedJob(runId);
        ClaimedJob validating = workRepository.claimNext(
                "worker-evaluation-prepare",
                Instant.EPOCH,
                Duration.ofMinutes(1)
        ).block();
        assertThat(validating).isNotNull();
        IngestionContext ingestion = ingestionRepository.loadContext(
                PROJECT_ID,
                runId
        ).block();
        assertThat(ingestion).isNotNull();
        IngestedRow firstRow = ingestedRow(runId, 1);
        IngestedRow secondRow = ingestedRow(runId, 2);
        ingestionRepository.persistRows(
                validating,
                ingestion,
                List.of(firstRow, secondRow)
        ).block();
        assertThat(workRepository.advance(
                validating,
                StageOutcome.progressed(2, 2, 0, 0, "CSV_INGESTED"),
                RunStatus.EVALUATING,
                STARTED_AT.plusSeconds(2)
        ).block()).isTrue();
        ClaimedJob evaluating = workRepository.claimNext(
                "worker-evaluation-cancel",
                Instant.EPOCH,
                Duration.ofMinutes(1)
        ).block();
        assertThat(evaluating).isNotNull();

        EvaluationContext context = evaluationRepository.loadEvaluationContext(
                PROJECT_ID,
                runId
        ).block();
        assertThat(context).isNotNull();
        PersistedRowEvaluation committed = evaluation(firstRow, 1);
        PersistedRowEvaluation rejected = evaluation(secondRow, 2);
        evaluationRepository.persistEvaluations(
                evaluating,
                context,
                List.of(committed)
        ).block();
        assertThat(evaluationRepository.loadFindingCounts(
                PROJECT_ID,
                runId
        ).block()).containsExactly(
                Map.entry("CRITICAL|RECIPIENT_ID_EXPOSED", 1L)
        );
        cancelRun(runId, STARTED_AT.plusSeconds(4));

        assertThatThrownBy(() -> evaluationRepository.persistEvaluations(
                evaluating,
                context,
                List.of(rejected)
        ).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no longer writable");

        assertThat(count("""
                SELECT count(*)
                  FROM push_row_evaluations
                 WHERE id = '%s'
                """.formatted(committed.rowEvaluationId()))).isOne();
        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_findings
                 WHERE row_evaluation_id = '%s'
                """.formatted(committed.rowEvaluationId()))).isOne();
        assertThat(count("""
                SELECT count(*)
                  FROM push_row_evaluations
                 WHERE id = '%s'
                """.formatted(rejected.rowEvaluationId()))).isZero();
        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_findings
                 WHERE row_evaluation_id = '%s'
                """.formatted(rejected.rowEvaluationId()))).isZero();
        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_rows
                 WHERE id = '%s'
                   AND initial_row_evaluation_id = '%s'
                """.formatted(
                committed.rowId(),
                committed.rowEvaluationId()
        ))).isOne();
        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_rows
                 WHERE id = '%s'
                   AND initial_row_evaluation_id IS NULL
                """.formatted(rejected.rowId()))).isOne();
    }

    @Test
    void fiveHundredRowStagingSpansTwoHeartbeatsWithoutOwningRunJobLocks()
            throws Exception {
        EvaluationBatchFixture fixture = seedEvaluationBatch(
                500,
                Duration.ofSeconds(5)
        );
        execute("""
                CREATE FUNCTION test_delay_evaluation_batch_staging()
                RETURNS trigger
                LANGUAGE plpgsql
                AS $test_delay_evaluation_batch_staging$
                BEGIN
                    PERFORM pg_sleep(4);
                    RETURN NEW;
                END
                $test_delay_evaluation_batch_staging$
                """);
        execute("""
                CREATE TRIGGER test_delay_evaluation_batch_staging
                    AFTER INSERT ON push_evaluation_batch_staging
                    FOR EACH ROW
                    EXECUTE FUNCTION test_delay_evaluation_batch_staging()
                """);

        long started = System.nanoTime();
        CompletableFuture<Void> publication = CompletableFuture.runAsync(
                () -> evaluationRepository.persistEvaluations(
                        fixture.claim(),
                        fixture.context(),
                        fixture.evaluations()
                ).block()
        );
        try {
            for (int heartbeat = 0; heartbeat < 4; heartbeat++) {
                Thread.sleep(1_200);
                assertThat(workRepository.renewLease(
                        fixture.claim(),
                        Instant.EPOCH,
                        Duration.ofSeconds(5)
                ).block()).isTrue();
            }
            publication.get(20, TimeUnit.SECONDS);
        } finally {
            execute("DROP TRIGGER IF EXISTS "
                    + "test_delay_evaluation_batch_staging "
                    + "ON push_evaluation_batch_staging");
            execute("DROP FUNCTION IF EXISTS "
                    + "test_delay_evaluation_batch_staging()");
        }

        assertThat(Duration.ofNanos(System.nanoTime() - started))
                .isGreaterThan(Duration.ofSeconds(4));
        assertEvaluationBatchPublished(fixture.runId(), 500);
        assertThat(count("""
                SELECT transaction_millis
                  FROM push_evaluation_batch_promotions
                 WHERE run_id = '%s'
                """.formatted(fixture.runId())))
                .isLessThan(5_000);
        assertThat(count("""
                SELECT lock_wait_millis
                  FROM push_evaluation_batch_promotions
                 WHERE run_id = '%s'
                """.formatted(fixture.runId())))
                .isLessThan(2_000);
        assertThat(count("""
                SELECT lease_remaining_millis
                  FROM push_evaluation_batch_promotions
                 WHERE run_id = '%s'
                """.formatted(fixture.runId()))).isPositive();
    }

    @Test
    void runtimeRoleGetsOnlyExactBatchProtocolExecutionPrivileges()
            throws SQLException {
        assertThat(count("""
                SELECT (
                    has_table_privilege(
                        'qa_runtime',
                        'push_evaluation_batch_staging',
                        'SELECT'
                    )
                    OR has_table_privilege(
                        'qa_runtime',
                        'push_evaluation_batch_staging',
                        'INSERT'
                    )
                    OR has_table_privilege(
                        'qa_runtime',
                        'push_evaluation_batch_staging',
                        'UPDATE'
                    )
                    OR has_table_privilege(
                        'qa_runtime',
                        'push_evaluation_batch_staging',
                        'DELETE'
                    )
                )::INTEGER
                """)).isZero();
        assertThat(count("""
                SELECT (
                    has_table_privilege(
                        'qa_runtime',
                        'push_evaluation_batch_promotions',
                        'SELECT'
                    )
                    OR has_table_privilege(
                        'qa_runtime',
                        'push_evaluation_batch_promotions',
                        'INSERT'
                    )
                    OR has_table_privilege(
                        'qa_runtime',
                        'push_evaluation_batch_promotions',
                        'UPDATE'
                    )
                    OR has_table_privilege(
                        'qa_runtime',
                        'push_evaluation_batch_promotions',
                        'DELETE'
                    )
                )::INTEGER
                """)).isZero();
        assertThat(count("""
                SELECT has_function_privilege(
                    'qa_runtime',
                    'stage_push_evaluation_batch('
                        || 'uuid,uuid,uuid,varchar,uuid,'
                        || 'integer,integer,integer,varchar,jsonb)',
                    'EXECUTE'
                )::INTEGER
                """)).isOne();
        assertThat(count("""
                SELECT has_function_privilege(
                    'qa_runtime',
                    'promote_push_evaluation_batch(uuid)',
                    'EXECUTE'
                )::INTEGER
                """)).isOne();
        assertThat(count("""
                SELECT has_function_privilege(
                    'qa_runtime',
                    'protect_push_evaluation_batch_promotion()',
                    'EXECUTE'
                )::INTEGER
                """)).isZero();
    }

    @Test
    void crashReclaimAndReplayFiveHundredRowsWithoutDuplicateFacts()
            throws Exception {
        EvaluationBatchFixture fixture = seedEvaluationBatch(
                500,
                Duration.ofSeconds(30)
        );
        PostgresPushEvaluationBatchStagingStore staging =
                new PostgresPushEvaluationBatchStagingStore(database);
        PostgresPushFencedEvaluationBatchCommitter committer =
                new PostgresPushFencedEvaluationBatchCommitter(database);
        AtomicReference<StagedEvaluationBatch> abandoned =
                new AtomicReference<>();
        FencedBatchCommitter crashBeforePromotion = batch -> {
            abandoned.set(batch);
            return Mono.error(new IllegalStateException(
                    "simulated crash before promotion"
            ));
        };
        PostgresPushEvaluationRepository crashingRepository =
                new PostgresPushEvaluationRepository(
                        database,
                        transactionManager,
                        objectMapper,
                        new PushImprovementPlanAssembler(
                                new PushRemediationDefinitionRegistry()
                        ),
                        staging,
                        crashBeforePromotion
                );

        assertThatThrownBy(() -> crashingRepository.persistEvaluations(
                fixture.claim(),
                fixture.context(),
                fixture.evaluations()
        ).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("simulated crash before promotion");
        assertThat(abandoned.get()).isNotNull();
        assertEvaluationBatchUnpublished(fixture.runId());
        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_batch_staging
                 WHERE run_id = '%s'
                """.formatted(fixture.runId()))).isOne();

        execute("""
                UPDATE push_evaluation_jobs
                   SET lease_expires_at = clock_timestamp()
                 WHERE run_id = '%s'
                """.formatted(fixture.runId()));
        assertThatThrownBy(() -> committer.promote(abandoned.get()).block())
                .hasMessageContaining("evaluation batch worker lease was lost");
        assertEvaluationBatchUnpublished(fixture.runId());

        ClaimedJob reclaimed = workRepository.claimNext(
                "evaluation-batch-reclaimer",
                Instant.EPOCH,
                Duration.ofSeconds(30)
        ).block();
        assertThat(reclaimed).isNotNull();
        assertThat(reclaimed.leaseToken())
                .isNotEqualTo(fixture.claim().leaseToken());
        assertThat(reclaimed.checkpointRowNumber()).isZero();

        AtomicReference<StagedEvaluationBatch> committed =
                new AtomicReference<>();
        FencedBatchCommitter captureAndCommit = batch -> {
            committed.set(batch);
            return committer.promote(batch);
        };
        PostgresPushEvaluationRepository replayingRepository =
                new PostgresPushEvaluationRepository(
                        database,
                        transactionManager,
                        objectMapper,
                        new PushImprovementPlanAssembler(
                                new PushRemediationDefinitionRegistry()
                        ),
                        staging,
                        captureAndCommit
                );
        replayingRepository.persistEvaluations(
                reclaimed,
                fixture.context(),
                fixture.evaluations()
        ).block();
        assertEvaluationBatchPublished(fixture.runId(), 500);
        assertThat(committed.get()).isNotNull();
        assertThat(committer.promote(committed.get()).block().replay())
                .isTrue();
        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_batch_staging
                 WHERE run_id = '%s'
                """.formatted(fixture.runId()))).isZero();

        // Lost-response replay uses the durable logical receipt even though
        // the database checkpoint already covers this exact range.
        replayingRepository.persistEvaluations(
                reclaimed,
                fixture.context(),
                fixture.evaluations()
        ).block();
        assertEvaluationBatchPublished(fixture.runId(), 500);
        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_batch_promotions
                 WHERE run_id = '%s'
                """.formatted(fixture.runId()))).isOne();
    }

    @Test
    void batchSemanticCompletionAndCheckpointCommitAtomically()
            throws SQLException {
        BatchSemanticDraft draft = seedBatchSemanticDraft(
                "batch-semantic"
        );
        UUID approvalId = draft.approvalId();
        UUID runId = draft.runId();
        ClaimedJob evaluating = draft.job();
        EvaluationContext context = draft.context();
        PersistedRowEvaluation evaluation = draft.evaluation();
        assertThat(context.batchSemantic()).isNotNull();
        assertThat(context.batchSemantic().approvalId())
                .isEqualTo(approvalId);
        assertThat(context.batchSemantic().versions().modelFingerprint())
                .isEqualTo("2".repeat(64));

        assertThat(count("""
                SELECT count(*)
                  FROM push_row_evaluations
                 WHERE id = '%s'
                   AND status = 'EVALUATING'
                   AND semantic_state = 'RUNNING'
                   AND approval_id = '%s'
                """.formatted(
                evaluation.rowEvaluationId(),
                approvalId
        ))).isOne();
        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                   AND checkpoint_row_number = 0
                """.formatted(runId))).isOne();

        SemanticCompletion semantic = SemanticCompletion.partial(
                UUID.randomUUID(),
                context.batchSemantic().versions().promptVersion(),
                context.batchSemantic().versions().rubricVersion(),
                context.batchSemantic().versions()
                        .modelCapabilityProfileVersion(),
                context.batchSemantic().versions().modelFingerprint(),
                context.batchSemantic().versions()
                        .calibrationProfileVersion(),
                "SEMANTIC_REVIEW_REQUIRED",
                CacheStatus.MISS
        );
        evaluationRepository.completeSemanticEvaluation(
                evaluating,
                context,
                evaluation,
                semantic
        ).block();

        assertThat(count("""
                SELECT count(*)
                  FROM push_row_evaluations
                 WHERE id = '%s'
                   AND status = 'COMPLETED'
                   AND semantic_state = 'PARTIAL'
                   AND system_verdict = 'REVIEW'
                   AND requires_human_review
                """.formatted(evaluation.rowEvaluationId()))).isOne();
        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_rows
                 WHERE id = '%s'
                   AND initial_row_evaluation_id = '%s'
                   AND semantic_state = 'PARTIAL'
                   AND system_verdict = 'REVIEW'
                   AND effective_verdict = 'REVIEW'
                   AND requires_human_review
                """.formatted(
                evaluation.rowId(),
                evaluation.rowEvaluationId()
        ))).isOne();
        assertThat(count("""
                SELECT count(*)
                  FROM push_row_review_projections
                 WHERE row_evaluation_id = '%s'
                   AND project_id = '%s'
                   AND effective_verdict = 'REVIEW'
                   AND review_state = 'PENDING'
                   AND review_version = 0
                """.formatted(
                evaluation.rowEvaluationId(),
                PROJECT_ID
        ))).isOne();
        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                   AND checkpoint_row_number = 1
                """.formatted(runId))).isOne();
    }

    @Test
    void publishedProfileCanDisableRowSemanticEvaluation()
            throws SQLException {
        BatchSemanticDraft draft = seedBatchSemanticDraft(
                "semantic-disabled",
                SEMANTIC_DISABLED_PROFILE_ID
        );

        assertThat(draft.context().batchSemantic()).isNull();
    }

    @Test
    void batchSemanticCompletionProjectsTrustedImprovementPlan()
            throws SQLException {
        BatchSemanticDraft draft = seedBatchSemanticDraft(
                "batch-semantic-remediation"
        );
        UUID findingId = UUID.randomUUID();
        execute("""
                INSERT INTO push_evaluation_findings (
                    id, project_id, run_id, row_id, row_evaluation_id,
                    rule_code, severity, verification_status,
                    calibration_status, calibrated_reliability,
                    calibration_profile_version, evidence, details_json,
                    source, rule_version, remediation_status,
                    remediation_reason_code, remediation_action_code,
                    remediation_target_fields, remediation_guidance,
                    remediation_constraints_json,
                    requires_external_fact, remediation_source,
                    remediation_validation_status,
                    remediation_definition_version, created_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s',
                    'REQUIRES_FACT_CHECK', 'HIGH', 'VERIFIED',
                    'UNCALIBRATED', NULL, 'calibration-v1',
                    '[]', '{}', 'SEMANTIC', 'semantic-rule-v1',
                    'NEEDS_CONTEXT', 'REFERENCE_SOURCE_MISSING',
                    'VERIFY_OR_REMOVE_CLAIM', '["title"]',
                    'Verify the claim or remove it.',
                    '["DO_NOT_AUTO_APPLY"]', true,
                    'SEMANTIC_TEMPLATE', 'VALIDATED',
                    'push-remediation-v1', '%s'
                )
                """.formatted(
                findingId,
                PROJECT_ID,
                draft.runId(),
                draft.evaluation().rowId(),
                draft.evaluation().rowEvaluationId(),
                STARTED_AT.plusSeconds(4)
        ));
        SemanticCompletion semantic = SemanticCompletion.uncalibrated(
                UUID.randomUUID(),
                draft.context().batchSemantic().versions().promptVersion(),
                draft.context().batchSemantic().versions().rubricVersion(),
                draft.context().batchSemantic().versions()
                        .modelCapabilityProfileVersion(),
                draft.context().batchSemantic().versions()
                        .modelFingerprint(),
                draft.context().batchSemantic().versions()
                        .calibrationProfileVersion(),
                1
        );

        evaluationRepository.completeSemanticEvaluation(
                draft.job(),
                draft.context(),
                draft.evaluation(),
                semantic
        ).block();

        assertThat(count("""
                SELECT count(*)
                  FROM push_row_evaluations
                 WHERE id = '%s'
                   AND status = 'COMPLETED'
                   AND semantic_state = 'UNCALIBRATED'
                   AND system_verdict = 'REVIEW'
                   AND requires_human_review
                   AND improvement_plan_json ->> 'status' = 'AVAILABLE'
                   AND improvement_plan_json ->> 'reasonCode' IS NULL
                   AND improvement_plan_json ->> 'summary'
                       LIKE '%%Verify the claim or remove it.%%'
                   AND improvement_plan_json -> 'orderedFindingIds'
                       = jsonb_build_array('%s'::text)
                """.formatted(
                draft.evaluation().rowEvaluationId(),
                findingId
        ))).isOne();
        assertThat(count("""
                SELECT count(*)
                  FROM push_row_review_projections
                 WHERE row_evaluation_id = '%s'
                   AND project_id = '%s'
                   AND effective_verdict = 'REVIEW'
                   AND review_state = 'PENDING'
                   AND review_version = 0
                """.formatted(
                draft.evaluation().rowEvaluationId(),
                PROJECT_ID
        ))).isOne();
    }

    @Test
    void grandchildRouteCanReadAncestorRevisionWithinCanonicalLineage()
            throws SQLException {
        UUID rootRunId = seedRun(RunStatus.EVALUATING, 1, 0);
        UUID childRunId = UUID.randomUUID();
        UUID grandchildRunId = UUID.randomUUID();
        UUID childProfileId = UUID.randomUUID();
        UUID grandchildProfileId = UUID.randomUUID();
        seedHistoricalProfile(
                childProfileId,
                2,
                "2".repeat(64),
                "child-limits"
        );
        seedHistoricalProfile(
                grandchildProfileId,
                3,
                "3".repeat(64),
                "grandchild-limits"
        );
        seedHistoricalRescoreRun(
                childRunId,
                rootRunId,
                rootRunId,
                childProfileId,
                2,
                "2".repeat(64),
                "2".repeat(64),
                "IOS"
        );
        seedHistoricalRescoreRun(
                grandchildRunId,
                childRunId,
                rootRunId,
                grandchildProfileId,
                3,
                "3".repeat(64),
                "3".repeat(64),
                "WEB"
        );

        UUID originRowId = UUID.randomUUID();
        UUID rootRowId = UUID.randomUUID();
        UUID childRowId = UUID.randomUUID();
        UUID grandchildRowId = UUID.randomUUID();
        UUID rootContentId = UUID.randomUUID();
        UUID childContentId = UUID.randomUUID();
        UUID grandchildContentId = UUID.randomUUID();
        UUID rootEvaluationId = UUID.randomUUID();
        UUID childEvaluationId = UUID.randomUUID();
        UUID grandchildEvaluationId = UUID.randomUUID();

        seedHistoricalContent(
                rootContentId,
                originRowId,
                rootRunId,
                "4".repeat(64),
                1
        );
        seedHistoricalContent(
                childContentId,
                originRowId,
                childRunId,
                "5".repeat(64),
                2
        );
        seedHistoricalContent(
                grandchildContentId,
                originRowId,
                grandchildRunId,
                "6".repeat(64),
                3
        );
        seedHistoricalRow(
                rootRowId,
                rootRunId,
                originRowId,
                "4".repeat(64),
                11,
                1,
                false,
                "root"
        );
        seedHistoricalRow(
                childRowId,
                childRunId,
                originRowId,
                "5".repeat(64),
                22,
                2,
                false,
                "child"
        );
        seedHistoricalRow(
                grandchildRowId,
                grandchildRunId,
                originRowId,
                "6".repeat(64),
                33,
                7,
                true,
                "grandchild"
        );
        seedHistoricalEvaluation(
                rootEvaluationId,
                rootRunId,
                rootRunId,
                rootRowId,
                originRowId,
                null,
                rootContentId,
                1,
                "BATCH_INITIAL",
                1
        );
        seedHistoricalEvaluation(
                childEvaluationId,
                childRunId,
                rootRunId,
                childRowId,
                originRowId,
                rootEvaluationId,
                childContentId,
                2,
                "FULL_RESCORE",
                2
        );
        seedHistoricalEvaluation(
                grandchildEvaluationId,
                grandchildRunId,
                rootRunId,
                grandchildRowId,
                originRowId,
                childEvaluationId,
                grandchildContentId,
                3,
                "FULL_RESCORE",
                3
        );
        bindHistoricalRow(rootRowId, rootEvaluationId);
        bindHistoricalRow(childRowId, childEvaluationId);
        bindHistoricalRow(grandchildRowId, grandchildEvaluationId);
        seedHistoricalFinding(
                rootRunId,
                rootRowId,
                rootEvaluationId
        );
        seedHistoricalSemanticAttempt(rootRunId, rootEvaluationId);

        var ancestor = rowDetailRepository.find(
                PROJECT_ID,
                grandchildRunId,
                grandchildRowId,
                rootEvaluationId
        ).block();

        assertThat(ancestor).isNotNull();
        assertThat(ancestor.runId()).isEqualTo(grandchildRunId);
        assertThat(ancestor.rowId()).isEqualTo(grandchildRowId);
        assertThat(ancestor.rowEvaluationId())
                .isEqualTo(rootEvaluationId);
        assertThat(ancestor.latestRowEvaluationId())
                .isEqualTo(grandchildEvaluationId);
        assertThat(ancestor.rowNumber()).isEqualTo(33);
        assertThat(ancestor.rowVersion()).isEqualTo(7);
        assertThat(ancestor.requiresManualReview()).isFalse();
        assertThat(ancestor.persistedDisplayMetrics()
                .path("marker").asText()).isEqualTo("root");
        assertThat(ancestor.contentArtifactRunId()).isEqualTo(rootRunId);
        assertThat(ancestor.contentArtifactId()).isEqualTo(rootContentId);
        assertThat(ancestor.revisionNumber()).isEqualTo(1);
        assertThat(ancestor.profileVersion()).isEqualTo("1");
        assertThat(ancestor.providerProfileVersion())
                .isEqualTo("provider-limits-unbounded-v1");
        assertThat(ancestor.sourceSha256()).isEqualTo("b".repeat(64));
        assertThat(ancestor.configFingerprint())
                .isEqualTo(CONFIG_FINGERPRINT);
        assertThat(ancestor.findings())
                .extracting(finding -> finding.ruleCode())
                .containsExactly("HISTORICAL_RULE");
        assertThat(ancestor.semanticStages())
                .extracting(stage -> stage.taskType())
                .containsExactly("TONE_SAFETY_CLASSIFY");
        assertThat(ancestor.revisionHistory())
                .extracting(revision -> revision.rowEvaluationId())
                .containsExactly(
                        rootEvaluationId,
                        childEvaluationId,
                        grandchildEvaluationId
                );
        assertThat(rowDetailRepository.find(
                PROJECT_ID,
                grandchildRunId,
                UUID.randomUUID(),
                rootEvaluationId
        ).block()).isNull();
    }

    @Test
    void rowDetailIsRevisionSpecificAndReviewIsAppendOnlyVersioned()
            throws SQLException {
        UUID runId = seedRun(RunStatus.VALIDATING, 1, 0);
        seedJob(runId);
        ClaimedJob validating = workRepository.claimNext(
                "row-detail-validation",
                Instant.EPOCH,
                Duration.ofMinutes(1)
        ).block();
        assertThat(validating).isNotNull();
        IngestionContext ingestion = ingestionRepository.loadContext(
                PROJECT_ID,
                runId
        ).block();
        assertThat(ingestion).isNotNull();
        UUID artifactRunId = UUID.randomUUID();
        IngestedRow row = ingestedRow(runId, artifactRunId, 1);
        ingestionRepository.persistRows(
                validating,
                ingestion,
                List.of(row)
        ).block();
        assertThat(workRepository.advance(
                validating,
                StageOutcome.progressed(
                        1,
                        1,
                        0,
                        0,
                        "CSV_INGESTED"
                ),
                RunStatus.EVALUATING,
                STARTED_AT.plusSeconds(2)
        ).block()).isTrue();

        ClaimedJob evaluating = workRepository.claimNext(
                "row-detail-evaluation",
                Instant.EPOCH,
                Duration.ofMinutes(1)
        ).block();
        assertThat(evaluating).isNotNull();
        EvaluationContext evaluationContext =
                evaluationRepository.loadEvaluationContext(
                        PROJECT_ID,
                        runId
                ).block();
        assertThat(evaluationContext).isNotNull();
        PersistedRowEvaluation evaluation = evaluation(row, 1);
        evaluationRepository.persistEvaluations(
                evaluating,
                evaluationContext,
                List.of(evaluation)
        ).block();
        seedSemanticBatch(
                runId,
                UUID.fromString(
                        "82000000-0000-0000-0000-000000000001"
                ),
                "TONE_SAFETY_CLASSIFY"
        );
        seedSemanticBatch(
                runId,
                UUID.fromString(
                        "82000000-0000-0000-0000-000000000002"
                ),
                "CLAIM_EXTRACT"
        );
        execute("""
                INSERT INTO push_semantic_stage_attempts (
                    id, row_evaluation_id, semantic_batch_id,
                    semantic_task_type, candidate_ref, attempt_number,
                    status, model_fingerprint, prompt_version,
                    rubric_version, output_schema_version,
                    calibration_profile_version, semantic_execution_id,
                    failure_reason_code, input_fingerprint,
                    output_fingerprint, input_tokens, output_tokens,
                    latency_millis, started_at, completed_at
                ) VALUES
                (
                    '81000000-0000-0000-0000-000000000001',
                    '%s',
                    '82000000-0000-0000-0000-000000000001',
                    'TONE_SAFETY_CLASSIFY', NULL, 1,
                    'COMPLETED', '%s', 'prompt-v1',
                    'rubric-v1', 'tone-safety-v1',
                    'calibration-v1',
                    '83000000-0000-0000-0000-000000000001',
                    NULL, '%s', '%s', 42, 11, 125,
                    '2026-07-28T00:00:03Z',
                    '2026-07-28T00:00:04Z'
                ),
                (
                    '81000000-0000-0000-0000-000000000002',
                    '%s',
                    '82000000-0000-0000-0000-000000000002',
                    'CLAIM_EXTRACT', NULL, 1,
                    'ABSTAINED', '%s', 'prompt-v1',
                    'rubric-v1', 'claim-extract-v1',
                    'calibration-v1',
                    '83000000-0000-0000-0000-000000000002',
                    'INSUFFICIENT_CONTEXT', '%s', NULL, 36, 0, 90,
                    '2026-07-28T00:00:03Z',
                    '2026-07-28T00:00:04Z'
                )
                """.formatted(
                evaluation.rowEvaluationId(),
                "a".repeat(64),
                "b".repeat(64),
                "c".repeat(64),
                evaluation.rowEvaluationId(),
                "a".repeat(64),
                "d".repeat(64)
        ));
        assertThat(workRepository.advance(
                evaluating,
                StageOutcome.progressed(
                        1,
                        1,
                        1,
                        0,
                        "DETERMINISTIC_EVALUATION_COMPLETED"
                ),
                RunStatus.AGGREGATING,
                STARTED_AT.plusSeconds(4)
        ).block()).isTrue();

        ClaimedJob aggregating = workRepository.claimNext(
                "row-detail-aggregation",
                Instant.EPOCH,
                Duration.ofMinutes(1)
        ).block();
        assertThat(aggregating).isNotNull();
        assertThat(workRepository.advance(
                aggregating,
                new StageOutcome(
                        1,
                        1,
                        1,
                        0,
                        100.0,
                        "BLOCK",
                        "VERDICT_AGGREGATED",
                        Map.of()
                ),
                RunStatus.COMPLETED,
                STARTED_AT.plusSeconds(5)
        ).block()).isTrue();

        var latest = rowDetailRepository.find(
                PROJECT_ID,
                runId,
                row.rowId(),
                null
        ).block();
        assertThat(latest).isNotNull();
        assertThat(latest.rowEvaluationId())
                .isEqualTo(evaluation.rowEvaluationId());
        assertThat(latest.initialRowEvaluationId())
                .isEqualTo(evaluation.rowEvaluationId());
        assertThat(latest.latestRowEvaluationId())
                .isEqualTo(evaluation.rowEvaluationId());
        assertThat(latest.contentArtifactRunId()).isEqualTo(artifactRunId);
        assertThat(latest.revisionNumber()).isEqualTo(1);
        assertThat(latest.contributesToBatchVerdict()).isTrue();
        assertThat(latest.reviewVersion()).isZero();
        assertThat(latest.findings()).hasSize(1);
        assertThat(latest.revisionHistory()).hasSize(1);
        assertThat(latest.semanticStages())
                .extracting(
                        stage -> stage.taskType(),
                        stage -> stage.status(),
                        stage -> stage.failureReasonCode()
                )
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(
                                "CLAIM_EXTRACT",
                                "ABSTAINED",
                                "INSUFFICIENT_CONTEXT"
                        ),
                        org.assertj.core.groups.Tuple.tuple(
                                "TONE_SAFETY_CLASSIFY",
                                "COMPLETED",
                                null
                        )
                );
        var metricSourceBeforeReview = metricRepository.loadSource(
                PROJECT_ID,
                runId
        ).block();
        assertThat(metricSourceBeforeReview).isNotNull();
        Instant reviewAt = metricSourceBeforeReview.reviewCutoff()
                .plusSeconds(1);
        assertThat(count("""
                SELECT count(*)
                  FROM push_row_metric_results
                 WHERE project_id = '%s'
                   AND run_id = '%s'
                   AND row_evaluation_id = '%s'
                """.formatted(
                PROJECT_ID,
                runId,
                evaluation.rowEvaluationId()
        ))).isEqualTo(8);
        assertThat(rowDetailRepository.find(
                PROJECT_ID,
                runId,
                UUID.randomUUID(),
                evaluation.rowEvaluationId()
        ).block()).isNull();
        assertThat(rowDetailRepository.find(
                PROJECT_ID,
                runId,
                row.rowId(),
                UUID.randomUUID()
        ).block()).isNull();

        UUID findingId = latest.findings().getFirst().id();
        var reviewed = rowDetailRepository.review(new ReviewCommand(
                PROJECT_ID,
                runId,
                row.rowId(),
                evaluation.rowEvaluationId(),
                0,
                ReviewAction.ACCEPT_FINDING,
                findingId,
                "Confirmed deterministic evidence",
                "d".repeat(64),
                OWNER_ID,
                reviewAt
        )).block();
        assertThat(reviewed).isNotNull();
        assertThat(reviewed.reviewVersion()).isEqualTo(1);
        assertThat(reviewed.effectiveVerdict()).isEqualTo(Verdict.BLOCK);

        var revision = rowDetailRepository.find(
                PROJECT_ID,
                runId,
                row.rowId(),
                evaluation.rowEvaluationId()
        ).block();
        assertThat(revision).isNotNull();
        assertThat(revision.reviewVersion()).isEqualTo(1);
        assertThat(revision.findings().getFirst().resolution().name())
                .isEqualTo("ACCEPTED");
        assertThat(count("""
                SELECT count(*)
                  FROM push_row_review_decisions
                 WHERE row_evaluation_id = '%s'
                """.formatted(evaluation.rowEvaluationId()))).isOne();
        assertThat(count("""
                SELECT count(*)
                  FROM push_row_evaluations
                 WHERE id = '%s'
                   AND status = 'COMPLETED'
                   AND version = 0
                """.formatted(evaluation.rowEvaluationId()))).isOne();

        assertThatThrownBy(() -> rowDetailRepository.review(
                new ReviewCommand(
                        PROJECT_ID,
                        runId,
                        row.rowId(),
                        evaluation.rowEvaluationId(),
                        0,
                        ReviewAction.ACCEPT_FINDING,
                        findingId,
                        "Stale review",
                        null,
                        OWNER_ID,
                        reviewAt.plusSeconds(1)
                )
        ).block())
                .isInstanceOf(org.springframework.web.server
                        .ResponseStatusException.class)
                .hasMessageContaining("REVIEW_VERSION_MISMATCH");
        assertThat(count("""
                SELECT count(*)
                  FROM push_row_review_decisions
                 WHERE row_evaluation_id = '%s'
                """.formatted(evaluation.rowEvaluationId()))).isOne();

        assertThatThrownBy(() -> rowDetailRepository.review(
                new ReviewCommand(
                        PROJECT_ID,
                        runId,
                        row.rowId(),
                        evaluation.rowEvaluationId(),
                        1,
                        ReviewAction.ACCEPT_FINDING,
                        UUID.randomUUID(),
                        "Finding from another revision",
                        null,
                        OWNER_ID,
                        reviewAt.plusSeconds(2)
                )
        ).block())
                .isInstanceOf(org.springframework.web.server
                        .ResponseStatusException.class)
                .hasMessageContaining("FINDING_REVISION_MISMATCH");
        assertThat(count("""
                SELECT count(*)
                  FROM push_row_review_decisions
                 WHERE row_evaluation_id = '%s'
                """.formatted(evaluation.rowEvaluationId()))).isOne();

        execute("""
                UPDATE push_row_review_projections
                   SET effective_verdict = 'PASS',
                       review_state = 'APPROVED',
                       review_version = 99
                 WHERE row_evaluation_id = '%s'
                   AND project_id = '%s'
                """.formatted(evaluation.rowEvaluationId(), PROJECT_ID));
        rowDetailRepository.rebuildProjection(
                PROJECT_ID,
                evaluation.rowEvaluationId()
        ).block();
        var rebuilt = rowDetailRepository.find(
                PROJECT_ID,
                runId,
                row.rowId(),
                evaluation.rowEvaluationId()
        ).block();
        assertThat(rebuilt).isNotNull();
        assertThat(rebuilt.effectiveVerdict()).isEqualTo(Verdict.BLOCK);
        assertThat(rebuilt.reviewVersion()).isEqualTo(1);
        assertThat(rebuilt.storedReviewState()).isEqualTo("PENDING");
        assertThat(instant("""
                SELECT created_at
                  FROM push_row_review_decisions
                 WHERE row_evaluation_id = '%s'
                """.formatted(evaluation.rowEvaluationId())))
                .isEqualTo(reviewAt);

        var historicalAggregate = metricRepository.aggregate(
                metricSourceBeforeReview,
                PushEvaluationFilter.unfiltered()
        ).block();
        assertThat(historicalAggregate).isNotNull();
        assertThat(historicalAggregate.totalPopulation()).isEqualTo(1);
        assertThat(historicalAggregate.filteredPopulation()).isEqualTo(1);
        assertThat(historicalAggregate.effectiveBatchVerdict())
                .isEqualTo("BLOCK");
        assertThat(historicalAggregate.facts()
                .path("titleEvaluated").asLong()).isEqualTo(1);
        assertThat(historicalAggregate.facts()
                .path("exactDuplicateRows").asLong()).isZero();

        var registry = new PushMetricDefinitionRegistry();
        var assembler = new PushMetricSnapshotAssembler(registry);
        PushEvaluationFilter noFilters =
                PushEvaluationFilter.unfiltered();
        SnapshotIdentity snapshotIdentity = new SnapshotIdentity(
                PROJECT_ID,
                runId,
                metricSourceBeforeReview.decisionVersion(),
                metricSourceBeforeReview.reviewCutoff(),
                metricSourceBeforeReview.dataWatermark(),
                metricSourceBeforeReview.configFingerprint(),
                noFilters.fingerprint(),
                METRIC_CATALOG_VERSION,
                METRIC_DEFINITION_VERSION
        );
        Instant snapshotCreatedAt =
                metricRepository.databaseTime().block();
        assertThat(snapshotCreatedAt).isNotNull();
        Instant snapshotExpiresAt =
                snapshotCreatedAt.plus(Duration.ofMinutes(15));
        DashboardPayload dashboardPayload = new DashboardPayload(
                runId,
                metricSourceBeforeReview.decisionVersion(),
                metricSourceBeforeReview.reviewCutoff(),
                metricSourceBeforeReview.dataWatermark(),
                metricSourceBeforeReview.configFingerprint(),
                FILTER_SCHEMA_VERSION,
                noFilters.fingerprint(),
                noFilters.asMap(),
                METRIC_CATALOG_VERSION,
                registry.size(),
                historicalAggregate.systemBatchVerdict(),
                historicalAggregate.effectiveBatchVerdict(),
                historicalAggregate.totalPopulation(),
                historicalAggregate.filteredPopulation(),
                snapshotCreatedAt,
                snapshotExpiresAt,
                true,
                assembler.assemble(
                        snapshotIdentity,
                        historicalAggregate
                )
        );
        String snapshotTokenHash = sha256("snapshot-token");
        var storedSnapshot = metricRepository.createOrLoad(
                new SnapshotDraft(
                        stableSnapshotId(snapshotTokenHash),
                        snapshotTokenHash,
                        snapshotIdentity,
                        snapshotIdentity.etag(),
                        dashboardPayload,
                        snapshotCreatedAt,
                        snapshotExpiresAt
                )
        ).block();
        assertThat(storedSnapshot).isNotNull();
        assertThat(storedSnapshot.payload().metrics()).hasSize(30);
        assertThat(storedSnapshot.payload().metrics().stream()
                .filter(metric -> metric.metricKey().equals(
                        "exact_duplicate_rate"
                ))
                .findFirst()
                .orElseThrow()
                .payload()).containsEntry("numerator", 0);
        assertThat(metricRepository.findByTokenHash(
                snapshotTokenHash
        ).block().id()).isEqualTo(storedSnapshot.id());
        assertThat(metricRepository.createOrLoad(
                new SnapshotDraft(
                        UUID.randomUUID(),
                        sha256("competing-token"),
                        snapshotIdentity,
                        snapshotIdentity.etag(),
                        dashboardPayload,
                        snapshotCreatedAt,
                        snapshotExpiresAt
                )
        ).block().id()).isEqualTo(storedSnapshot.id());
        assertThatThrownBy(() -> execute("""
                UPDATE push_dashboard_snapshots
                   SET aggregate_payload = '{}'::jsonb
                 WHERE id = '%s'
                """.formatted(storedSnapshot.id())))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining(
                        "push dashboard snapshot facts are immutable"
                );

        for (int index = 0; index < 101; index++) {
            PushEvaluationFilter cachedFilter =
                    new PushEvaluationFilter(
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of("FILTER_" + index),
                            List.of(),
                            List.of(),
                            null,
                            null,
                            List.of(),
                            null,
                            null,
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of()
                    );
            String filterFingerprint = cachedFilter.fingerprint();
            SnapshotIdentity cachedIdentity = new SnapshotIdentity(
                    PROJECT_ID,
                    runId,
                    metricSourceBeforeReview.decisionVersion(),
                    metricSourceBeforeReview.reviewCutoff(),
                    metricSourceBeforeReview.dataWatermark(),
                    metricSourceBeforeReview.configFingerprint(),
                    filterFingerprint,
                    METRIC_CATALOG_VERSION,
                    METRIC_DEFINITION_VERSION
            );
            Instant createdAt = metricRepository.databaseTime().block();
            assertThat(createdAt).isNotNull();
            Instant expiresAt = createdAt.plus(Duration.ofMinutes(15));
            String tokenHash = sha256("cache-token-" + index);
            DashboardPayload cachedPayload = new DashboardPayload(
                    runId,
                    metricSourceBeforeReview.decisionVersion(),
                    metricSourceBeforeReview.reviewCutoff(),
                    metricSourceBeforeReview.dataWatermark(),
                    metricSourceBeforeReview.configFingerprint(),
                    FILTER_SCHEMA_VERSION,
                    filterFingerprint,
                    cachedFilter.asMap(),
                    METRIC_CATALOG_VERSION,
                    registry.size(),
                    historicalAggregate.systemBatchVerdict(),
                    historicalAggregate.effectiveBatchVerdict(),
                    historicalAggregate.totalPopulation(),
                    historicalAggregate.filteredPopulation(),
                    createdAt,
                    expiresAt,
                    true,
                    assembler.assemble(
                            cachedIdentity,
                            historicalAggregate
                    )
            );
            metricRepository.createOrLoad(new SnapshotDraft(
                    stableSnapshotId(tokenHash),
                    tokenHash,
                    cachedIdentity,
                    cachedIdentity.etag(),
                    cachedPayload,
                    createdAt,
                    expiresAt
            )).block();
        }
        assertThat(count("""
                SELECT count(*)
                  FROM push_dashboard_snapshots
                 WHERE project_id = '%s'
                   AND run_id = '%s'
                """.formatted(PROJECT_ID, runId))).isEqualTo(100);
        assertThat(metricRepository.findByTokenHash(
                snapshotTokenHash
        ).block()).isNull();
        assertThat(metricRepository.findToken(
                snapshotTokenHash
        ).block()).isNotNull();
        assertThatThrownBy(() -> execute("""
                DELETE FROM push_dashboard_snapshot_tokens
                 WHERE opaque_token_hash = '%s'
                """.formatted(snapshotTokenHash)))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining(
                        "active push dashboard snapshot token cannot be deleted"
                );

        var staleRows = metricRepository.findRows(
                new SnapshotSelection(
                        PROJECT_ID,
                        runId,
                        metricSourceBeforeReview.decisionVersion(),
                        metricSourceBeforeReview.reviewCutoff(),
                        metricSourceBeforeReview.dataWatermark(),
                        metricSourceBeforeReview.configFingerprint(),
                        PushEvaluationFilter.unfiltered(),
                        PushEvaluationFilter.unfiltered().fingerprint(),
                        "9".repeat(64),
                        false
                ),
                0,
                50
        ).block();
        assertThat(staleRows).isNotNull();
        assertThat(staleRows.items()).hasSize(1);
        assertThat(staleRows.items().getFirst().reviewVersion()).isZero();

        var noReviewRows = metricRepository.aggregate(
                metricRepository.loadSource(PROJECT_ID, runId).block(),
                new PushEvaluationFilter(
                        List.of(),
                        List.of("REVIEW"),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        null,
                        null,
                        List.of(),
                        null,
                        null,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of()
                )
        ).block();
        assertThat(noReviewRows).isNotNull();
        assertThat(noReviewRows.filteredPopulation()).isZero();

        assertThatThrownBy(() -> execute("""
                UPDATE push_row_review_decisions
                   SET reason = 'Mutation must fail'
                 WHERE row_evaluation_id = '%s'
                """.formatted(evaluation.rowEvaluationId())))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> execute("""
                DELETE FROM push_row_review_decisions
                 WHERE row_evaluation_id = '%s'
                """.formatted(evaluation.rowEvaluationId())))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("append-only");
        assertThat(count("""
                SELECT count(*)
                  FROM push_row_review_decisions
                 WHERE row_evaluation_id = '%s'
                """.formatted(evaluation.rowEvaluationId()))).isOne();
    }

    private static void seedHistoricalProfile(
            UUID profileId,
            int version,
            String configFingerprint,
            String providerProfileVersion
    ) throws SQLException {
        execute("""
                INSERT INTO push_evaluation_profiles (
                    id, project_id, name, version, status,
                    profile_schema_version, platform_profile, brand_policy,
                    rules_json, thresholds_json, model_capability_profile,
                    calibration_policy, config_fingerprint, created_by
                ) VALUES (
                    '%s', '%s', 'default', %d, 'PUBLISHED',
                    'push-evaluation-profile-v1',
                    jsonb_build_object(
                        'providerLimitProfile',
                        jsonb_build_object(
                            'providerFamily', 'TEST',
                            'profileVersion', '%s',
                            'titleGraphemeHardMax', 100
                        )
                    ),
                    '{}', '{}', '{}', '{}', '{}', '%s', '%s'
                )
                """.formatted(
                profileId,
                PROJECT_ID,
                version,
                providerProfileVersion,
                configFingerprint,
                OWNER_ID
        ));
    }

    private static void seedHistoricalRescoreRun(
            UUID runId,
            UUID parentRunId,
            UUID rootRunId,
            UUID profileId,
            int profileVersion,
            String sourceSha256,
            String configFingerprint,
            String platform
    ) throws SQLException {
        execute("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, owner_id, source_artifact_uri,
                    source_sha256, retention_deadline, preflight_status,
                    preflight_summary_json, column_mapping_json,
                    input_snapshot_json, profile_id, profile_version,
                    status, progress, total_rows, processed_rows,
                    partial_failure_count, created_at, uploaded_at,
                    started_at, updated_at, parent_run_id, root_run_id,
                    run_type, parent_decision_version,
                    input_snapshot_hash, config_fingerprint
                ) VALUES (
                    '%s', '%s', '%s',
                    'pushquality://projects/%s/runs/%s/source',
                    '%s', '%s', 'READY', '{}',
                    '{"userId":"user_id","title":"title","description":"description"}',
                    jsonb_build_object('platform', '%s'),
                    '%s', %d, 'EVALUATING', 0, 1, 0, 0,
                    '%s', '%s', '%s', '%s', '%s', '%s',
                    'FULL_RESCORE', 0, repeat('7', 64), '%s'
                )
                """.formatted(
                runId,
                PROJECT_ID,
                OWNER_ID,
                PROJECT_ID,
                runId,
                sourceSha256,
                STARTED_AT.plus(Duration.ofDays(7)),
                platform,
                profileId,
                profileVersion,
                STARTED_AT.minusSeconds(2),
                STARTED_AT.minusSeconds(1),
                STARTED_AT,
                STARTED_AT,
                parentRunId,
                rootRunId,
                configFingerprint
        ));
    }

    private static void seedHistoricalContent(
            UUID contentRevisionId,
            UUID originRowId,
            UUID artifactRunId,
            String contentHash,
            int secondOffset
    ) throws SQLException {
        execute("""
                INSERT INTO push_content_revisions (
                    id, project_id, origin_row_id, content_hash,
                    encrypted_artifact_locator, content_visibility,
                    created_by, created_at, retention_deadline
                ) VALUES (
                    '%s', '%s', '%s', '%s',
                    'pushquality://projects/%s/runs/%s/normalized/%s',
                    'AVAILABLE', '%s', '%s', '%s'
                )
                """.formatted(
                contentRevisionId,
                PROJECT_ID,
                originRowId,
                contentHash,
                PROJECT_ID,
                artifactRunId,
                contentRevisionId,
                OWNER_ID,
                STARTED_AT.plusSeconds(secondOffset),
                STARTED_AT.plus(Duration.ofDays(7))
        ));
    }

    private static void seedHistoricalRow(
            UUID rowId,
            UUID runId,
            UUID originRowId,
            String contentHash,
            int rowNumber,
            long rowVersion,
            boolean requiresReview,
            String marker
    ) throws SQLException {
        execute("""
                INSERT INTO push_evaluation_rows (
                    id, project_id, run_id, row_number, origin_row_id,
                    user_id_hmac, content_hash, system_verdict,
                    effective_verdict, quality_score, max_severity,
                    requires_human_review, semantic_state, review_state,
                    source_state, content_visibility,
                    display_metrics_json, row_version,
                    created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', %d, '%s',
                    repeat('8', 64), '%s', 'PASS', 'PASS', 90, 'LOW',
                    %s, 'COMPLETED', '%s', 'AVAILABLE', 'AVAILABLE',
                    jsonb_build_object('marker', '%s'), %d, '%s', '%s'
                )
                """.formatted(
                rowId,
                PROJECT_ID,
                runId,
                rowNumber,
                originRowId,
                contentHash,
                requiresReview,
                requiresReview ? "PENDING" : "UNREVIEWED",
                marker,
                rowVersion,
                STARTED_AT,
                STARTED_AT.plusSeconds(10)
        ));
    }

    private static void seedHistoricalEvaluation(
            UUID evaluationId,
            UUID sourceRunId,
            UUID rootRunId,
            UUID sourceRowId,
            UUID originRowId,
            UUID parentEvaluationId,
            UUID contentRevisionId,
            int revisionNumber,
            String trigger,
            int profileVersion
    ) throws SQLException {
        String parent = parentEvaluationId == null
                ? "NULL"
                : "'" + parentEvaluationId + "'";
        execute("""
                INSERT INTO push_row_evaluations (
                    id, project_id, source_run_id, root_run_id,
                    source_row_id, origin_row_id,
                    parent_row_evaluation_id, content_revision_id,
                    revision_number, trigger, status,
                    contributes_to_batch_verdict, system_verdict,
                    quality_score, max_severity, semantic_state,
                    profile_version, rule_version, prompt_version,
                    rubric_version, model_capability_profile_version,
                    model_fingerprint, calibration_profile_version,
                    calibration_status, recommendation_policy_version,
                    improvement_plan_json, semantic_cache_policy,
                    cache_status, attempt_count, version,
                    idempotency_key_hash, created_by, created_at,
                    started_at, completed_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s', %s, '%s',
                    %d, '%s', 'COMPLETED', true, 'PASS', 90, 'LOW',
                    '%s', %d, 'rules-v%d', 'prompt-v%d', 'rubric-v%d',
                    'model-capability-v%d', repeat('a', 64),
                    'calibration-v%d', 'CALIBRATED',
                    'push-remediation-v1',
                    jsonb_build_object(
                        'status', 'NOT_APPLICABLE',
                        'reasonCode', 'NO_ACTION_REQUIRED',
                        'summary', NULL,
                        'orderedFindingIds', '[]'::jsonb,
                        'generatedRewriteAvailable', false,
                        'definitionVersion', 'push-remediation-v1'
                    ),
                    'BYPASS', 'BYPASSED',
                    1, 0, '%s', '%s', '%s', '%s', '%s'
                )
                """.formatted(
                evaluationId,
                PROJECT_ID,
                sourceRunId,
                rootRunId,
                sourceRowId,
                originRowId,
                parent,
                contentRevisionId,
                revisionNumber,
                trigger,
                revisionNumber == 1 ? "COMPLETED" : "NOT_REQUESTED",
                profileVersion,
                profileVersion,
                profileVersion,
                profileVersion,
                profileVersion,
                profileVersion,
                stableHistoricalHash(evaluationId),
                OWNER_ID,
                STARTED_AT.plusSeconds(revisionNumber),
                STARTED_AT.plusSeconds(revisionNumber),
                STARTED_AT.plusSeconds(revisionNumber + 1)
        ));
        execute("""
                INSERT INTO push_row_review_projections (
                    row_evaluation_id, project_id, effective_verdict,
                    review_state, review_version, updated_at
                ) VALUES (
                    '%s', '%s', 'PASS', 'UNREVIEWED', 0, '%s'
                )
                """.formatted(
                evaluationId,
                PROJECT_ID,
                STARTED_AT.plusSeconds(revisionNumber + 1)
        ));
    }

    private static void bindHistoricalRow(
            UUID rowId,
            UUID evaluationId
    ) throws SQLException {
        execute("""
                UPDATE push_evaluation_rows
                   SET initial_row_evaluation_id = '%s',
                       latest_row_evaluation_id = '%s'
                 WHERE id = '%s'
                """.formatted(evaluationId, evaluationId, rowId));
    }

    private static void seedHistoricalFinding(
            UUID runId,
            UUID rowId,
            UUID evaluationId
    ) throws SQLException {
        execute("""
                INSERT INTO push_evaluation_findings (
                    id, project_id, run_id, row_id, row_evaluation_id,
                    rule_code, severity, verification_status,
                    calibration_status, evidence, details_json, source,
                    rule_version, remediation_status,
                    remediation_action_code, remediation_target_fields,
                    remediation_guidance, remediation_constraints_json,
                    requires_external_fact, remediation_source,
                    remediation_validation_status,
                    remediation_definition_version, created_at
                ) VALUES (
                    gen_random_uuid(), '%s', '%s', '%s', '%s',
                    'HISTORICAL_RULE', 'LOW', 'NOT_REQUIRED',
                    'NOT_APPLICABLE', '[]', '{}', 'DETERMINISTIC',
                    'rules-v1', 'AVAILABLE', 'FIX_LANGUAGE_OR_GRAMMAR',
                    '["title"]', 'Fix the historical row.',
                    '["DO_NOT_AUTO_APPLY"]', false,
                    'RULE_TEMPLATE', 'VALIDATED',
                    'push-remediation-v1', '%s'
                )
                """.formatted(
                PROJECT_ID,
                runId,
                rowId,
                evaluationId,
                STARTED_AT.plusSeconds(2)
        ));
    }

    private static void seedHistoricalSemanticAttempt(
            UUID runId,
            UUID evaluationId
    ) throws SQLException {
        UUID batchId = UUID.randomUUID();
        seedSemanticBatch(runId, batchId, "TONE_SAFETY_CLASSIFY");
        execute("""
                INSERT INTO push_semantic_stage_attempts (
                    id, row_evaluation_id, semantic_batch_id,
                    semantic_task_type, attempt_number, status,
                    model_fingerprint, prompt_version, rubric_version,
                    output_schema_version, calibration_profile_version,
                    semantic_execution_id, input_fingerprint,
                    output_fingerprint, input_tokens, output_tokens,
                    latency_millis, started_at, completed_at
                ) VALUES (
                    gen_random_uuid(), '%s', '%s',
                    'TONE_SAFETY_CLASSIFY', 1, 'COMPLETED',
                    repeat('a', 64), 'prompt-v1', 'rubric-v1',
                    'tone-safety-v1', 'calibration-v1',
                    gen_random_uuid(), repeat('b', 64),
                    repeat('c', 64), 10, 5, 25, '%s', '%s'
                )
                """.formatted(
                evaluationId,
                batchId,
                STARTED_AT.plusSeconds(1),
                STARTED_AT.plusSeconds(2)
        ));
    }

    private static void seedSemanticBatch(
            UUID runId,
            UUID batchId,
            String taskType
    ) throws SQLException {
        String fingerprint = stableHistoricalHash(batchId);
        execute("""
                INSERT INTO push_semantic_batches (
                    id, project_id, run_id, evaluation_subject_type,
                    evaluation_subject_id, artifact_id,
                    semantic_task_type, config_fingerprint,
                    task_input_fingerprint, batch_fingerprint,
                    versions_json, expected_references_json,
                    artifact_locator, artifact_plaintext_sha256,
                    artifact_plaintext_bytes, status,
                    retention_deadline, created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', 'BATCH_RUN', '%s', '%s',
                    '%s', repeat('e', 64), '%s', '%s', '{}',
                    '[{"itemKey":"fixture"}]',
                    'pushquality://projects/%s/runs/%s/semantic/batches/%s',
                    repeat('f', 64), 64, 'READY', '%s', '%s', '%s'
                )
                """.formatted(
                batchId,
                PROJECT_ID,
                runId,
                runId,
                batchId,
                taskType,
                fingerprint,
                fingerprint,
                PROJECT_ID,
                runId,
                batchId,
                STARTED_AT.plus(Duration.ofDays(1)),
                STARTED_AT,
                STARTED_AT
        ));
    }

    private static String stableHistoricalHash(UUID value) {
        String compact = value.toString().replace("-", "");
        return compact + compact;
    }

    private static EvaluationBatchFixture seedEvaluationBatch(
            int rowCount,
            Duration evaluationLease
    ) throws SQLException {
        UUID runId = seedRun(RunStatus.VALIDATING, rowCount, 0);
        seedJob(runId);
        ClaimedJob validating = workRepository.claimNext(
                "evaluation-batch-ingestion",
                Instant.EPOCH,
                Duration.ofMinutes(5)
        ).block();
        assertThat(validating).isNotNull();
        IngestionContext ingestion = ingestionRepository.loadContext(
                PROJECT_ID,
                runId
        ).block();
        assertThat(ingestion).isNotNull();

        List<IngestedRow> rows = new ArrayList<>(rowCount);
        for (int rowNumber = 1; rowNumber <= rowCount; rowNumber++) {
            rows.add(bulkIngestedRow(runId, rowNumber));
        }
        ingestionRepository.persistRows(validating, ingestion, rows).block();
        assertThat(workRepository.advance(
                validating,
                StageOutcome.progressed(
                        rowCount,
                        rowCount,
                        0,
                        0,
                        "CSV_INGESTED"
                ),
                RunStatus.EVALUATING,
                STARTED_AT.plusSeconds(2)
        ).block()).isTrue();

        ClaimedJob evaluating = workRepository.claimNext(
                "evaluation-batch-worker",
                Instant.EPOCH,
                evaluationLease
        ).block();
        assertThat(evaluating).isNotNull();
        EvaluationContext context = evaluationRepository.loadEvaluationContext(
                PROJECT_ID,
                runId
        ).block();
        assertThat(context).isNotNull();

        List<PersistedRowEvaluation> evaluations =
                new ArrayList<>(rowCount);
        for (int index = 0; index < rows.size(); index++) {
            evaluations.add(bulkEvaluation(rows.get(index), index + 1));
        }
        return new EvaluationBatchFixture(
                runId,
                evaluating,
                context,
                List.copyOf(evaluations)
        );
    }

    private static IngestedRow bulkIngestedRow(
            UUID runId,
            int rowNumber
    ) {
        UUID originRowId = UUID.randomUUID();
        UUID contentRevisionId = UUID.randomUUID();
        return new IngestedRow(
                UUID.randomUUID(),
                originRowId,
                contentRevisionId,
                rowNumber,
                sha256(runId + ":recipient:" + rowNumber),
                sha256(runId + ":content:" + rowNumber),
                "pushquality://projects/" + PROJECT_ID + "/runs/"
                        + runId + "/normalized/" + contentRevisionId,
                OWNER_ID,
                STARTED_AT.plusSeconds(1),
                null
        );
    }

    private static PersistedRowEvaluation bulkEvaluation(
            IngestedRow row,
            int ordinal
    ) {
        RuleFinding hardGate = new RuleFinding(
                "RECIPIENT_ID_EXPOSED",
                "recipient-id-leakage-rule-v1",
                Severity.CRITICAL,
                true,
                false,
                List.of(new RuleEvidence(
                        ContentField.TITLE,
                        0,
                        4,
                        sha256("bulk-evidence:" + ordinal)
                )),
                "REMOVE_RECIPIENT_IDENTIFIER",
                Map.of("matchCount", 1)
        );
        SoftScore score = new SoftScore(
                BigDecimal.valueOf(100),
                Map.of("clarity", BigDecimal.valueOf(100)),
                SCORE_DEFINITION_VERSION
        );
        RowDecision decision = new RowDecision(
                row.rowId(),
                score,
                Verdict.BLOCK,
                Severity.CRITICAL,
                false,
                1,
                THRESHOLD_VERSION,
                HARD_GATE_POLICY_VERSION
        );
        return new PersistedRowEvaluation(
                row.rowId(),
                row.originRowId(),
                row.contentRevisionId(),
                UUID.randomUUID(),
                row.rowNumber(),
                row.userIdHmac(),
                row.contentHash(),
                sha256("bulk-evaluation:" + ordinal),
                List.of(hardGate),
                decision,
                new RowDuplicateSignal(row.rowId(), null, 1, null, 1),
                new ContentMeasurements(
                        10,
                        10,
                        10,
                        20,
                        20,
                        20,
                        30,
                        false
                ),
                STARTED_AT.plusSeconds(3)
        );
    }

    private static void assertEvaluationBatchUnpublished(UUID runId)
            throws SQLException {
        assertThat(count("""
                SELECT checkpoint_row_number
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId))).isZero();
        assertThat(count("""
                SELECT count(*)
                  FROM push_row_evaluations
                 WHERE source_run_id = '%s'
                """.formatted(runId))).isZero();
        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_batch_promotions
                 WHERE run_id = '%s'
                """.formatted(runId))).isZero();
    }

    private static void assertEvaluationBatchPublished(
            UUID runId,
            int rowCount
    ) throws SQLException {
        assertThat(count("""
                SELECT checkpoint_row_number
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId))).isEqualTo(rowCount);
        assertThat(count("""
                SELECT count(*)
                  FROM push_row_evaluations
                 WHERE source_run_id = '%s'
                """.formatted(runId))).isEqualTo(rowCount);
        assertThat(count("""
                SELECT count(*)
                  FROM push_row_evaluation_attempts attempt
                  JOIN push_row_evaluations evaluation
                    ON evaluation.id = attempt.row_evaluation_id
                 WHERE evaluation.source_run_id = '%s'
                """.formatted(runId))).isEqualTo(rowCount);
        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_findings
                 WHERE run_id = '%s'
                """.formatted(runId))).isEqualTo(rowCount);
        assertThat(count("""
                SELECT count(*)
                  FROM push_row_metric_results
                 WHERE run_id = '%s'
                """.formatted(runId))).isEqualTo(rowCount * 8L);
        assertThat(count("""
                SELECT count(*)
                  FROM push_row_review_projections projection
                  JOIN push_row_evaluations evaluation
                    ON evaluation.id = projection.row_evaluation_id
                 WHERE evaluation.source_run_id = '%s'
                """.formatted(runId))).isEqualTo(rowCount);
        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_batch_promotions
                 WHERE run_id = '%s'
                """.formatted(runId))).isOne();
    }

    private static UUID seedRun(
            RunStatus status,
            int totalRows,
            int processedRows
    ) throws SQLException {
        UUID runId = UUID.randomUUID();
        double progress = switch (status) {
            case EVALUATING -> 0.1;
            case AGGREGATING -> 0.9;
            default -> 0.0;
        };
        execute("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, owner_id, source_artifact_uri, source_sha256,
                    retention_deadline, preflight_status, preflight_summary_json,
                    column_mapping_json, input_snapshot_json,
                    profile_id, profile_version, status, progress,
                    total_rows, processed_rows, partial_failure_count,
                    created_at, uploaded_at, started_at, updated_at,
                    run_type, input_snapshot_hash, config_fingerprint
                ) VALUES (
                    '%s', '%s', '%s',
                    'pushquality://projects/%s/runs/%s/source', '%s',
                    '%s', 'READY', '{}',
                    '{"userId":"user_id","title":"title","description":"description"}',
                    '{"platform":"ANDROID"}', '%s', 1, '%s', %s,
                    %d, %d, 0,
                    '%s', '%s', '%s', '%s',
                    'INITIAL', '%s', '%s'
                )
                """.formatted(
                runId,
                PROJECT_ID,
                OWNER_ID,
                PROJECT_ID,
                runId,
                "b".repeat(64),
                STARTED_AT.plus(Duration.ofDays(7)),
                PROFILE_ID,
                status.name(),
                progress,
                totalRows,
                processedRows,
                STARTED_AT.minusSeconds(2),
                STARTED_AT.minusSeconds(1),
                STARTED_AT,
                STARTED_AT,
                "c".repeat(64),
                CONFIG_FINGERPRINT
        ));
        return runId;
    }

    private static UUID seedBatchSemanticRun(
            UUID approvalId,
            UUID profileId
    ) throws SQLException {
        UUID runId = UUID.randomUUID();
        String runSql = """
                INSERT INTO push_evaluation_runs (
                    id, project_id, owner_id, source_artifact_uri,
                    source_sha256, retention_deadline, preflight_status,
                    preflight_summary_json, column_mapping_json,
                    input_snapshot_json, profile_id, profile_version,
                    status, progress, total_rows, processed_rows,
                    partial_failure_count, created_at, uploaded_at,
                    started_at, updated_at, run_type,
                    input_snapshot_hash, config_fingerprint,
                    semantic_approval_id
                ) VALUES (
                    '%s', '%s', '%s',
                    'pushquality://projects/%s/runs/%s/source',
                    '%s', NULL, 'READY', '{}',
                    '{"userId":"user_id","title":"title","description":"description"}'::jsonb,
                    jsonb_build_object(
                        'platform', 'ANDROID',
                        'campaignType', 'PROMO',
                        'locale', 'ru-RU',
                        'semanticVersions', jsonb_build_object(
                            'promptVersion',
                                'push-semantic-initial-prompts-v1',
                            'rubricVersion',
                                'push-semantic-rubrics-v1',
                            'modelCapabilityProfileVersion',
                                'gpt-oss-20b-local-v1',
                            'modelFingerprint', repeat('2', 64),
                            'calibrationProfileVersion',
                                'gpt-oss-20b-ru-v1',
                            'recommendationPolicyVersion',
                                'push-remediation-v1'
                        )
                    ),
                    '%s', 1, 'VALIDATING', 0, 1, 0, 0,
                    '%s', '%s', '%s', '%s',
                    'INITIAL', '%s', '%s', '%s'
                )
                """.formatted(
                runId,
                PROJECT_ID,
                OWNER_ID,
                PROJECT_ID,
                runId,
                "b".repeat(64),
                profileId,
                STARTED_AT.minusSeconds(2),
                STARTED_AT.minusSeconds(1),
                STARTED_AT,
                STARTED_AT,
                "c".repeat(64),
                CONFIG_FINGERPRINT,
                approvalId
        );
        String approvalSql = """
                INSERT INTO push_semantic_execution_approvals (
                    id, project_id, run_id,
                    evaluation_subject_type, evaluation_subject_id,
                    agent_name, config_fingerprint, permission_code,
                    authorized_read_scopes, authorized_write_scopes,
                    status, created_by, created_at, expires_at
                ) VALUES (
                    '%s', '%s', '%s', 'BATCH_RUN', '%s',
                    'push-message-semantic-evaluator', '%s',
                    'PUSHQUALITY_SEMANTIC_EVALUATE',
                    '["PUSHQUALITY_SEMANTIC_BATCH_READ"]',
                    '["PUSHQUALITY_SEMANTIC_STAGE_RESULTS_WRITE"]',
                    'ACTIVE', '%s', '%s', '%s'
                )
                """.formatted(
                approvalId,
                PROJECT_ID,
                runId,
                runId,
                CONFIG_FINGERPRINT,
                OWNER_ID,
                STARTED_AT,
                STARTED_AT.plus(Duration.ofDays(7))
        );
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.execute(runSql);
            statement.execute(approvalSql);
            connection.commit();
        }
        return runId;
    }

    private static void seedJob(UUID runId) throws SQLException {
        execute("""
                INSERT INTO push_evaluation_jobs (
                    run_id, project_id, status, checkpoint_row_number,
                    attempt_count, next_attempt_at, created_at, updated_at
                ) VALUES (
                    '%s', '%s', 'QUEUED', 0,
                    0, '%s', '%s', '%s'
                )
                """.formatted(
                runId,
                PROJECT_ID,
                STARTED_AT,
                STARTED_AT,
                STARTED_AT
        ));
    }

    private static ClaimedJob copyClaim(
            ClaimedJob source,
            UUID projectId,
            String leaseOwner,
            UUID leaseToken
    ) {
        return new ClaimedJob(
                source.runId(),
                projectId,
                source.runStatus(),
                source.checkpointRowNumber(),
                source.attemptCount(),
                leaseOwner,
                leaseToken,
                source.leaseExpiresAt()
        );
    }

    private static IngestedRow ingestedRow(UUID runId, int rowNumber) {
        return ingestedRow(runId, runId, rowNumber);
    }

    private static IngestedRow ingestedRow(
            UUID runId,
            UUID artifactRunId,
            int rowNumber
    ) {
        UUID originRowId = UUID.randomUUID();
        return new IngestedRow(
                UUID.randomUUID(),
                originRowId,
                UUID.randomUUID(),
                rowNumber,
                Integer.toHexString(rowNumber).repeat(64),
                Integer.toHexString(rowNumber + 2).repeat(64),
                "pushquality://projects/" + PROJECT_ID + "/runs/"
                        + artifactRunId
                        + "/normalized/" + originRowId,
                OWNER_ID,
                STARTED_AT.plusSeconds(1),
                null
        );
    }

    private static PersistedRowEvaluation evaluation(
            IngestedRow row,
            int ordinal
    ) {
        RuleFinding hardGate = new RuleFinding(
                "RECIPIENT_ID_EXPOSED",
                "recipient-id-leakage-rule-v1",
                Severity.CRITICAL,
                true,
                false,
                List.of(new RuleEvidence(
                        ContentField.TITLE,
                        0,
                        4,
                        "f".repeat(64)
                )),
                "REMOVE_RECIPIENT_IDENTIFIER",
                Map.of("matchCount", 1)
        );
        SoftScore score = new SoftScore(
                BigDecimal.valueOf(100),
                Map.of("clarity", BigDecimal.valueOf(100)),
                SCORE_DEFINITION_VERSION
        );
        RowDecision decision = new RowDecision(
                row.rowId(),
                score,
                Verdict.BLOCK,
                Severity.CRITICAL,
                false,
                1,
                THRESHOLD_VERSION,
                HARD_GATE_POLICY_VERSION
        );
        return new PersistedRowEvaluation(
                row.rowId(),
                row.originRowId(),
                row.contentRevisionId(),
                UUID.randomUUID(),
                row.rowNumber(),
                row.userIdHmac(),
                row.contentHash(),
                Integer.toHexString(ordinal + 8).repeat(64),
                List.of(hardGate),
                decision,
                new RowDuplicateSignal(row.rowId(), null, 1, null, 1),
                new ContentMeasurements(
                        10,
                        10,
                        10,
                        20,
                        20,
                        20,
                        30,
                        false
                ),
                STARTED_AT.plusSeconds(3)
        );
    }

    private static PersistedRowEvaluation semanticPassEvaluation(
            IngestedRow row,
            int ordinal
    ) {
        PersistedRowEvaluation blocked = evaluation(row, ordinal);
        RowDecision pass = new RowDecision(
                row.rowId(),
                blocked.decision().softScore(),
                Verdict.PASS,
                null,
                false,
                0,
                THRESHOLD_VERSION,
                HARD_GATE_POLICY_VERSION
        );
        return new PersistedRowEvaluation(
                blocked.rowId(),
                blocked.originRowId(),
                blocked.contentRevisionId(),
                blocked.rowEvaluationId(),
                blocked.rowNumber(),
                blocked.userIdHmac(),
                blocked.contentHash(),
                blocked.evaluationFingerprint(),
                List.of(),
                pass,
                blocked.duplicateSignal(),
                blocked.contentMeasurements(),
                blocked.evaluatedAt()
        );
    }

    private static BatchSemanticDraft seedBatchSemanticDraft(
            String workerPrefix
    ) throws SQLException {
        return seedBatchSemanticDraft(workerPrefix, PROFILE_ID);
    }

    private static BatchSemanticDraft seedBatchSemanticDraft(
            String workerPrefix,
            UUID profileId
    ) throws SQLException {
        UUID approvalId = UUID.randomUUID();
        UUID runId = seedBatchSemanticRun(approvalId, profileId);
        seedJob(runId);
        ClaimedJob validating = workRepository.claimNext(
                workerPrefix + "-validation",
                Instant.EPOCH,
                Duration.ofMinutes(1)
        ).block();
        assertThat(validating).isNotNull();
        IngestionContext ingestion = ingestionRepository.loadContext(
                PROJECT_ID,
                runId
        ).block();
        assertThat(ingestion).isNotNull();
        IngestedRow row = ingestedRow(runId, 1);
        ingestionRepository.persistRows(
                validating,
                ingestion,
                List.of(row)
        ).block();
        assertThat(workRepository.advance(
                validating,
                StageOutcome.progressed(1, 1, 0, 0, "CSV_INGESTED"),
                RunStatus.EVALUATING,
                STARTED_AT.plusSeconds(2)
        ).block()).isTrue();
        ClaimedJob evaluating = workRepository.claimNext(
                workerPrefix + "-evaluation",
                Instant.EPOCH,
                Duration.ofMinutes(1)
        ).block();
        assertThat(evaluating).isNotNull();
        EvaluationContext context =
                evaluationRepository.loadEvaluationContext(
                        PROJECT_ID,
                        runId
                ).block();
        assertThat(context).isNotNull();
        PersistedRowEvaluation evaluation = semanticPassEvaluation(row, 1);
        evaluationRepository.persistEvaluationDraft(
                evaluating,
                context,
                evaluation
        ).block();
        return new BatchSemanticDraft(
                approvalId,
                runId,
                evaluating,
                context,
                evaluation
        );
    }

    private static void transitionRun(
            UUID runId,
            RunStatus status,
            Instant occurredAt
    ) throws SQLException {
        execute("""
                UPDATE push_evaluation_runs
                   SET status = '%s',
                       progress = %s,
                       updated_at = '%s',
                       version = version + 1
                 WHERE id = '%s'
                   AND project_id = '%s'
                """.formatted(
                status.name(),
                status == RunStatus.EVALUATING ? 0.1 : 0.0,
                occurredAt,
                runId,
                PROJECT_ID
        ));
    }

    private static void cancelRun(UUID runId, Instant occurredAt)
            throws SQLException {
        execute("""
                UPDATE push_evaluation_runs
                   SET status = 'CANCELLED',
                       completed_at = '%s',
                       updated_at = '%s',
                       version = version + 1
                 WHERE id = '%s'
                   AND project_id = '%s'
                """.formatted(occurredAt, occurredAt, runId, PROJECT_ID));
    }

    private static void installTerminalJobUpdateSuppressor() throws SQLException {
        execute("""
                CREATE FUNCTION test_suppress_terminal_job_update()
                RETURNS trigger
                LANGUAGE plpgsql
                AS $$
                BEGIN
                    IF NEW.status IN ('COMPLETED', 'FAILED') THEN
                        RETURN NULL;
                    END IF;
                    RETURN NEW;
                END
                $$
                """);
        execute("""
                CREATE TRIGGER test_suppress_terminal_job_update
                BEFORE UPDATE ON push_evaluation_jobs
                FOR EACH ROW
                EXECUTE FUNCTION test_suppress_terminal_job_update()
                """);
    }

    private static void installDeferredCommitFailure() throws SQLException {
        execute("""
                CREATE FUNCTION test_fail_ingestion_commit()
                RETURNS trigger
                LANGUAGE plpgsql
                AS $$
                BEGIN
                    RAISE EXCEPTION 'test deferred ingestion commit failure';
                END
                $$
                """);
        execute("""
                CREATE CONSTRAINT TRIGGER test_fail_ingestion_commit
                AFTER UPDATE ON push_evaluation_jobs
                DEFERRABLE INITIALLY DEFERRED
                FOR EACH ROW
                WHEN (
                    NEW.checkpoint_row_number
                        IS DISTINCT FROM OLD.checkpoint_row_number
                )
                EXECUTE FUNCTION test_fail_ingestion_commit()
                """);
    }

    private static void assertAtomicRollback(UUID runId, String expectedStatus)
            throws SQLException {
        assertThat(runStatus(runId)).isEqualTo(expectedStatus);
        assertThat(jobStatus(runId)).isEqualTo("CLAIMED");
        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                   AND status = '%s'
                   AND completed_at IS NULL
                   AND failure_code IS NULL
                   AND decision_version = 0
                """.formatted(runId, expectedStatus))).isOne();
        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                   AND status = 'CLAIMED'
                   AND lease_owner IS NOT NULL
                   AND lease_token IS NOT NULL
                   AND lease_expires_at IS NOT NULL
                """.formatted(runId))).isOne();
        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_state_events
                 WHERE run_id = '%s'
                """.formatted(runId))).isZero();
    }

    private static String runStatus(UUID runId) throws SQLException {
        return text("""
                SELECT status
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId));
    }

    private static String jobStatus(UUID runId) throws SQLException {
        return text("""
                SELECT status
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId));
    }

    private static long count(String sql) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static String text(String sql) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private static Instant instant(String sql) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getTimestamp(1).toInstant();
        }
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private record EvaluationBatchFixture(
            UUID runId,
            ClaimedJob claim,
            EvaluationContext context,
            List<PersistedRowEvaluation> evaluations
    ) {
    }

    private record BatchSemanticDraft(
            UUID approvalId,
            UUID runId,
            ClaimedJob job,
            EvaluationContext context,
            PersistedRowEvaluation evaluation
    ) {
    }
}
