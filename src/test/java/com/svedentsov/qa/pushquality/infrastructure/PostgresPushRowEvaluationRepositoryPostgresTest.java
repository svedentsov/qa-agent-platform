package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluationBatchPorts
        .EvaluationBatchStagingStore;
import com.svedentsov.qa.pushquality.application.PushEvaluationBatchPorts
        .FencedBatchCommitter;
import com.svedentsov.qa.pushquality.application.PushSemanticArtifactLifecyclePort;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .ExpectedReference;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchFingerprint;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort
        .PersistedSemanticBatch;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort
        .SemanticBatchStatus;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchSanitizer;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchService;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchVersions;
import com.svedentsov.qa.pushquality.application
        .PushSemanticResolvedInferenceManifest;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .StoredSemanticArtifact;
import com.svedentsov.qa.pushquality.application
        .PushSemanticPrivatePayloadCodec;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .EvaluationContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .RowEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .CreateCommand;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .EvaluationMode;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .Resource;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .RetryCommand;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticVersionSnapshot;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.pushquality.infrastructure
        .PushRowEvaluationPersistenceStores.AuditOutboxWriter;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Mono;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("push-quality-postgres")
class PostgresPushRowEvaluationRepositoryPostgresTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "73000000-0000-0000-0000-000000000001"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
            "73000000-0000-0000-0000-000000000002"
    );
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("qa_push_row_evaluation")
                    .withUsername("qa")
                    .withPassword("qa");

    private static PostgresPushRowEvaluationRepository repository;
    private static PostgresPushEvaluationPersistence contextPersistence;
    private static PostgresPushSemanticExecutionApprovalAdapter
            approvalAdapter;
    private static PostgresPushSemanticRepository semanticRepository;
    private static PushSemanticBatchService semanticBatchService;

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
                    VALUES ('%s', 'Row evaluation repository test', 'qa-owner')
                    """.formatted(PROJECT_ID));
            PushQualityMigrationPostgresTest.createAuditBaseline(statement);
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
                // This fixture contains only the Push Quality schema. The later J7
                // release-contract migrations are covered by AgentRuntimeMigrationGate
                // against a complete empty database.
                .target("872")
                .load();
        flyway.baseline();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);

        execute("""
                INSERT INTO push_evaluation_profiles (
                    id, project_id, name, version, status,
                    profile_schema_version, platform_profile,
                    brand_policy, rules_json, thresholds_json,
                    model_capability_profile, config_fingerprint,
                    created_by
                ) VALUES (
                    '%s', '%s', 'row-evaluation', 1, 'PUBLISHED',
                    'push-evaluation-profile-v1', '{}', '{}', '{}', '{}',
                    '{}', repeat('a', 64), 'qa-owner'
                )
                """.formatted(PROFILE_ID, PROJECT_ID));

        ConnectionFactory connectionFactory = ConnectionFactories.get(
                "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                        + POSTGRES.getPassword() + "@" + POSTGRES.getHost()
                        + ":" + POSTGRES.getMappedPort(5432) + "/"
                        + POSTGRES.getDatabaseName()
        );
        AuditOutboxWriter outbox = mock(AuditOutboxWriter.class);
        when(outbox.started(
                any(), any(), any(), anyInt(), any(), any(), any()
        )).thenReturn(Mono.empty());
        when(outbox.retryRequested(
                any(), any(), anyInt(), any(), any()
        )).thenReturn(Mono.empty());
        DatabaseClient database = DatabaseClient.create(connectionFactory);
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        PostgresPushRowEvaluationPersistence persistence =
                new PostgresPushRowEvaluationPersistence(
                        database,
                        mapper,
                        outbox
                );
        repository = new PostgresPushRowEvaluationRepository(
                new R2dbcTransactionManager(connectionFactory),
                persistence,
                persistence,
                persistence,
                persistence,
                persistence
        );
        contextPersistence = new PostgresPushEvaluationPersistence(
                database,
                mapper,
                mock(EvaluationBatchStagingStore.class),
                mock(FencedBatchCommitter.class)
        );
        approvalAdapter = new PostgresPushSemanticExecutionApprovalAdapter(
                database
        );
        semanticRepository = new PostgresPushSemanticRepository(
                database,
                mapper
        );
        semanticBatchService = new PushSemanticBatchService(
                semanticRepository,
                mock(PushSemanticPrivateArtifactPort.class),
                mock(PushSemanticArtifactLifecyclePort.class),
                new PushSemanticPrivatePayloadCodec(mapper),
                new PushSemanticBatchSanitizer()
        );
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void individualCreateSupportsCancelledAndFailedRetainedRuns()
            throws SQLException {
        for (String status : List.of("CANCELLED", "FAILED")) {
            SourceFixture fixture = seedSource(status, true);

            Resource created = repository.create(
                    createCommand(fixture, 0)
            ).block();

            assertThat(created).isNotNull();
            assertThat(created.status()).isEqualTo(RowEvaluationStatus.QUEUED);
            assertThat(created.revisionNumber()).isEqualTo(2);
            assertThat(created.parentRowEvaluationId())
                    .isEqualTo(fixture.parentEvaluationId());
            assertThat(created.contributesToBatchVerdict()).isFalse();
            assertThat(created.rowVersion()).isEqualTo(1);
            assertThat(text("""
                    SELECT latest_row_evaluation_id::text
                      FROM push_evaluation_rows
                     WHERE id = '%s'
                    """.formatted(fixture.rowId())))
                    .isEqualTo(created.rowEvaluationId().toString());
            assertThat(activeCount(fixture)).isOne();
            assertThat(scalar("""
                    SELECT count(*)
                      FROM push_row_evaluations
                     WHERE source_run_id = '%s'
                       AND source_row_id = '%s'
                    """.formatted(fixture.runId(), fixture.rowId())))
                    .isEqualTo(2L);
            assertThat(text("""
                    SELECT status || ':' || source_state || ':' ||
                           (source_expires_at > clock_timestamp())::text
                      FROM push_evaluation_runs
                     WHERE id = '%s'
                    """.formatted(fixture.runId())))
                    .isEqualTo(status + ":AVAILABLE:true");
        }
    }

    @Test
    void individualCreateRejectsActiveAndExpiredSourceRuns()
            throws SQLException {
        SourceFixture active = seedSource("EVALUATING", true);
        assertFailure(
                () -> repository.create(createCommand(active, 0)).block(),
                "SOURCE_RUN_NOT_COMPLETED"
        );
        assertThat(evaluationCount(active)).isOne();

        SourceFixture expired = seedSource("CANCELLED", false);
        assertFailure(
                () -> repository.create(createCommand(expired, 0)).block(),
                "SOURCE_EXPIRED"
        );
        assertThat(evaluationCount(expired)).isOne();
    }

    @Test
    void individualCreateRejectsStaleVersionLatestPointerAndSecondActive()
            throws SQLException {
        SourceFixture staleVersion = seedSource("FAILED", true);
        assertFailure(
                () -> repository.create(
                        createCommand(staleVersion, 1)
                ).block(),
                "ROW_VERSION_MISMATCH"
        );
        assertThat(evaluationCount(staleVersion)).isOne();

        SourceFixture historical = seedSource("FAILED", true);
        seedUnpointedCompletedRevision(historical);
        assertThat(text("""
                SELECT latest_row_evaluation_id::text
                  FROM push_evaluation_rows
                 WHERE id = '%s'
                """.formatted(historical.rowId())))
                .isEqualTo(historical.parentEvaluationId().toString());
        assertThat(scalar("""
                SELECT max(revision_number)
                  FROM push_row_evaluations
                 WHERE root_run_id = '%s'
                   AND origin_row_id = '%s'
                """.formatted(
                historical.runId(),
                historical.originId()
        ))).isEqualTo(2L);
        assertFailure(
                () -> repository.create(createCommand(historical, 0)).block(),
                "HISTORICAL_REVISION_IMMUTABLE"
        );
        assertThat(activeCount(historical)).isZero();
        assertThat(evaluationCount(historical)).isEqualTo(2L);

        SourceFixture oneActive = seedSource("CANCELLED", true);
        Resource first = repository.create(
                createCommand(oneActive, 0)
        ).block();
        assertThat(first).isNotNull();
        assertFailure(
                () -> repository.create(createCommand(oneActive, 1)).block(),
                "SOURCE_ROW_EVALUATION_NOT_COMPLETED"
        );
        assertThat(activeCount(oneActive)).isOne();
        assertThat(evaluationCount(oneActive)).isEqualTo(2L);
    }

    @Test
    void technicalRetrySupportsCancelledAndFailedRetainedRuns()
            throws SQLException {
        for (String status : List.of("CANCELLED", "FAILED")) {
            SourceFixture fixture = seedSource(status, true);
            UUID failedEvaluationId = seedFailedIndividualRevision(fixture);

            Resource retried = repository.retry(new RetryCommand(
                    PROJECT_ID,
                    fixture.runId(),
                    fixture.rowId(),
                    failedEvaluationId,
                    hash(UUID.randomUUID()),
                    hash(UUID.randomUUID()),
                    1,
                    "qa-owner",
                    Instant.now()
            )).block();

            assertThat(retried).isNotNull();
            assertThat(retried.status()).isEqualTo(RowEvaluationStatus.QUEUED);
            assertThat(retried.contributesToBatchVerdict()).isFalse();
            assertThat(retried.rowVersion()).isEqualTo(2);
            assertThat(text("""
                    SELECT status || ':' || (failure_code IS NULL)::text || ':' ||
                           (completed_at IS NULL)::text
                      FROM push_row_evaluations
                     WHERE id = '%s'
                    """.formatted(failedEvaluationId)))
                    .isEqualTo("QUEUED:true:true");
            assertThat(text("""
                    SELECT status || ':' || (failure_code IS NULL)::text || ':' ||
                           (completed_at IS NULL)::text
                      FROM push_row_evaluation_jobs
                     WHERE row_evaluation_id = '%s'
                    """.formatted(failedEvaluationId)))
                    .isEqualTo("READY:true:true");
            assertThat(text("""
                    SELECT count(*)::text || ':' || max(attempt_number)::text
                      FROM push_row_evaluation_attempts
                     WHERE row_evaluation_id = '%s'
                    """.formatted(failedEvaluationId)))
                    .isEqualTo("2:2");
            assertThat(activeCount(fixture)).isOne();
        }
    }

    @Test
    void technicalRetryRejectsActiveExpiredAndHistoricalSources()
            throws SQLException {
        SourceFixture active = seedSource("EVALUATING", true);
        UUID activeFailed = seedFailedIndividualRevision(active);
        assertFailure(
                () -> repository.retry(
                        retryCommand(active, activeFailed)
                ).block(),
                "SOURCE_RUN_NOT_COMPLETED"
        );

        SourceFixture expired = seedSource("FAILED", false);
        UUID expiredFailed = seedFailedIndividualRevision(expired);
        assertFailure(
                () -> repository.retry(
                        retryCommand(expired, expiredFailed)
                ).block(),
                "SOURCE_EXPIRED"
        );

        SourceFixture historical = seedSource("CANCELLED", true);
        UUID historicalFailed = seedFailedIndividualRevision(historical);
        execute("""
                UPDATE push_evaluation_rows
                   SET latest_row_evaluation_id = '%s',
                       row_version = row_version + 1,
                       updated_at = clock_timestamp()
                 WHERE id = '%s'
                """.formatted(
                historical.parentEvaluationId(),
                historical.rowId()
        ));
        assertFailure(
                () -> repository.retry(
                        retryCommand(historical, historicalFailed)
                ).block(),
                "HISTORICAL_REVISION_IMMUTABLE"
        );
    }

    @Test
    void workerClaimsIndividualJobsFromCancelledAndFailedRuns()
            throws SQLException {
        clearEvaluationJobs();
        SourceFixture cancelled = seedSource("CANCELLED", true);
        SourceFixture failed = seedSource("FAILED", true);
        Resource cancelledRevision = repository.create(
                createCommand(cancelled, 0)
        ).block();
        Resource failedRevision = repository.create(
                createCommand(failed, 0)
        ).block();
        assertThat(cancelledRevision).isNotNull();
        assertThat(failedRevision).isNotNull();

        var queued = repository.queueSnapshot().block();
        assertThat(queued).isNotNull();
        assertThat(queued.depth()).isEqualTo(2);

        var first = repository.claimNext(
                "terminal-row-worker-1",
                Instant.now(),
                Duration.ofMinutes(5)
        ).block();
        var second = repository.claimNext(
                "terminal-row-worker-2",
                Instant.now(),
                Duration.ofMinutes(5)
        ).block();
        assertThat(first).isNotNull();
        assertThat(second).isNotNull();
        assertThat(List.of(
                first.resource().rowEvaluationId(),
                second.resource().rowEvaluationId()
        )).containsExactlyInAnyOrder(
                cancelledRevision.rowEvaluationId(),
                failedRevision.rowEvaluationId()
        );
        assertClaimed(cancelledRevision.rowEvaluationId());
        assertClaimed(failedRevision.rowEvaluationId());

        var drained = repository.queueSnapshot().block();
        assertThat(drained).isNotNull();
        assertThat(drained.depth()).isZero();
        assertThat(repository.claimNext(
                "terminal-row-worker-3",
                Instant.now(),
                Duration.ofMinutes(5)
        ).block()).isNull();
    }

    @Test
    void workerRejectsActiveParentAndBatchContributingRevision()
            throws SQLException {
        clearEvaluationJobs();
        SourceFixture active = seedSource("EVALUATING", true);
        UUID activeRevision = seedReadyWork(active, false);

        SourceFixture batch = seedSource("CANCELLED", true);
        UUID batchRevision = seedReadyWork(batch, true);

        var snapshot = repository.queueSnapshot().block();
        assertThat(snapshot).isNotNull();
        assertThat(snapshot.depth()).isZero();
        assertThat(repository.claimNext(
                "negative-row-worker",
                Instant.now(),
                Duration.ofMinutes(5)
        ).block()).isNull();
        assertThat(text("""
                SELECT status
                  FROM push_row_evaluation_jobs
                 WHERE row_evaluation_id = '%s'
                """.formatted(activeRevision))).isEqualTo("READY");
        assertThat(text("""
                SELECT status
                  FROM push_row_evaluation_jobs
                 WHERE row_evaluation_id = '%s'
                """.formatted(batchRevision))).isEqualTo("READY");
    }

    @Test
    void terminalContextReaderAcceptsOnlyRetainedTerminalSources()
            throws SQLException {
        for (String status : List.of(
                "COMPLETED",
                "FAILED",
                "CANCELLED"
        )) {
            UUID runId = seedContextRun(
                    status,
                    "AVAILABLE",
                    true,
                    true,
                    1,
                    null,
                    null
            );

            EvaluationContext context = contextPersistence
                    .loadCompletedEvaluationContext(PROJECT_ID, runId)
                    .block();

            assertThat(context).isNotNull();
            assertThat(context.runId()).isEqualTo(runId);
            assertThat(context.projectId()).isEqualTo(PROJECT_ID);
            assertThat(context.profileVersion()).isEqualTo(1);
            assertThat(contextPersistence.loadEvaluationContext(
                    PROJECT_ID,
                    runId
            ).block()).isNull();
            assertThat(contextPersistence.loadAggregationContext(
                    PROJECT_ID,
                    runId
            ).block()).isNull();
        }
    }

    @Test
    void terminalContextReaderRejectsActiveAndUnavailableSources()
            throws SQLException {
        UUID evaluating = seedContextRun(
                "EVALUATING", "AVAILABLE", true, true, 1, null, null
        );
        UUID aggregating = seedContextRun(
                "AGGREGATING", "AVAILABLE", true, true, 1, null, null
        );
        UUID validating = seedContextRun(
                "VALIDATING", "AVAILABLE", true, true, 1, null, null
        );
        UUID paused = seedContextRun(
                "EVALUATING", "AVAILABLE", true, true, 1, null, null
        );
        markAuditPaused(paused);
        UUID expired = seedContextRun(
                "FAILED", "AVAILABLE", false, true, 1, null, null
        );
        UUID unavailable = seedContextRun(
                "CANCELLED", "EXPIRED", true, true, 1, null, null
        );
        UUID neverStarted = seedContextRun(
                "CANCELLED", "AVAILABLE", true, false, 1, null, null
        );
        UUID missingProfileVersion = seedContextRun(
                "COMPLETED", "AVAILABLE", true, true, 99, null, null
        );

        assertThat(contextPersistence.loadCompletedEvaluationContext(
                PROJECT_ID,
                evaluating
        ).block()).isNull();
        assertThat(contextPersistence.loadCompletedEvaluationContext(
                PROJECT_ID,
                aggregating
        ).block()).isNull();
        assertThat(contextPersistence.loadCompletedEvaluationContext(
                PROJECT_ID,
                validating
        ).block()).isNull();
        assertThat(contextPersistence.loadCompletedEvaluationContext(
                PROJECT_ID,
                paused
        ).block()).isNull();
        assertThat(text("""
                SELECT run.status || ':' || job.status
                  FROM push_evaluation_runs run
                  JOIN push_evaluation_jobs job ON job.run_id = run.id
                 WHERE run.id = '%s'
                """.formatted(paused))).isEqualTo("EVALUATING:PAUSED");
        assertThat(contextPersistence.loadCompletedEvaluationContext(
                PROJECT_ID,
                expired
        ).block()).isNull();
        assertThat(contextPersistence.loadCompletedEvaluationContext(
                PROJECT_ID,
                unavailable
        ).block()).isNull();
        assertThat(contextPersistence.loadCompletedEvaluationContext(
                PROJECT_ID,
                neverStarted
        ).block()).isNull();
        assertThat(contextPersistence.loadCompletedEvaluationContext(
                PROJECT_ID,
                missingProfileVersion
        ).block()).isNull();

        assertThat(contextPersistence.loadEvaluationContext(
                PROJECT_ID,
                evaluating
        ).block()).isNotNull();
        assertThat(contextPersistence.loadAggregationContext(
                PROJECT_ID,
                aggregating
        ).block()).isNotNull();
        assertThat(contextPersistence.loadEvaluationContext(
                PROJECT_ID,
                aggregating
        ).block()).isNull();
        assertThat(contextPersistence.loadAggregationContext(
                PROJECT_ID,
                evaluating
        ).block()).isNull();
    }

    @Test
    void terminalContextReaderMirrorsRootSourceRetention()
            throws SQLException {
        UUID expiredRoot = seedContextRun(
                "FAILED", "AVAILABLE", false, true, 1, null, null
        );
        UUID childOfExpiredRoot = seedContextRun(
                "COMPLETED",
                "AVAILABLE",
                true,
                true,
                1,
                expiredRoot,
                null
        );
        UUID unavailableRoot = seedContextRun(
                "FAILED", "EXPIRED", true, true, 1, null, null
        );
        UUID childOfUnavailableRoot = seedContextRun(
                "COMPLETED",
                "AVAILABLE",
                true,
                true,
                1,
                unavailableRoot,
                null
        );

        assertThat(contextPersistence.loadCompletedEvaluationContext(
                PROJECT_ID,
                childOfExpiredRoot
        ).block()).isNull();
        assertThat(contextPersistence.loadCompletedEvaluationContext(
                PROJECT_ID,
                childOfUnavailableRoot
        ).block()).isNull();
    }

    @Test
    void rowRevisionApprovalAcceptsTerminalParentsAfterRealClaim()
            throws SQLException {
        for (String status : List.of(
                "COMPLETED",
                "FAILED",
                "CANCELLED"
        )) {
            clearEvaluationJobs();
            SourceFixture fixture = seedSource(status, true);
            Resource revision = repository.create(
                    createCommand(fixture, 0)
            ).block();
            assertThat(revision).isNotNull();
            var claimed = repository.claimNext(
                    "approval-worker-" + status.toLowerCase(),
                    Instant.now(),
                    Duration.ofMinutes(5)
            ).block();
            assertThat(claimed).isNotNull();
            assertThat(claimed.resource().rowEvaluationId())
                    .isEqualTo(revision.rowEvaluationId());
            UUID approvalId = UUID.fromString(text("""
                    SELECT approval_id::text
                      FROM push_row_evaluations
                     WHERE id = '%s'
                    """.formatted(revision.rowEvaluationId())));
            PushSemanticBatchAccess access = seedSemanticBatch(
                    fixture.runId(),
                    EvaluationSubjectType.ROW_REVISION,
                    revision.rowEvaluationId()
            );

            approvalAdapter.requireActive(approvalId, access).block();
        }
    }

    @Test
    void rowRevisionApprovalRejectsActiveContributingAndInvalidBindings()
            throws SQLException {
        SemanticApprovalFixture active = seedRowApprovalScenario(
                seedSource("EVALUATING", true),
                false,
                "ACTIVE",
                false
        );
        SemanticApprovalFixture contributing = seedRowApprovalScenario(
                seedSource("FAILED", true),
                true,
                "ACTIVE",
                false
        );
        SemanticApprovalFixture revoked = seedRowApprovalScenario(
                seedSource("FAILED", true),
                false,
                "REVOKED",
                false
        );
        SemanticApprovalFixture expired = seedRowApprovalScenario(
                seedSource("CANCELLED", true),
                false,
                "ACTIVE",
                true
        );

        assertApprovalDenied(active.approvalId(), active.access());
        assertApprovalDenied(
                contributing.approvalId(),
                contributing.access()
        );
        assertApprovalDenied(revoked.approvalId(), revoked.access());
        assertApprovalDenied(expired.approvalId(), expired.access());
        assertApprovalDenied(UUID.randomUUID(), expired.access());
    }

    @Test
    void batchRunApprovalKeepsItsOriginalStatusBoundary()
            throws SQLException {
        for (String status : List.of(
                "VALIDATING",
                "EVALUATING",
                "AGGREGATING",
                "COMPLETED"
        )) {
            SemanticApprovalFixture fixture = seedBatchRunApproval(status);
            approvalAdapter.requireActive(
                    fixture.approvalId(),
                    fixture.access()
            ).block();
        }
        for (String status : List.of("FAILED", "CANCELLED")) {
            SemanticApprovalFixture fixture = seedBatchRunApproval(status);
            assertApprovalDenied(fixture.approvalId(), fixture.access());
        }
    }

    private static UUID seedContextRun(
            String status,
            String sourceState,
            boolean retained,
            boolean started,
            int profileVersion,
            UUID rootRunId,
            UUID semanticApprovalId
    ) throws SQLException {
        UUID runId = UUID.randomUUID();
        boolean terminal = List.of(
                "COMPLETED", "FAILED", "CANCELLED"
        ).contains(status);
        String startedAt = started
                ? "clock_timestamp() - interval '3 hours'"
                : "NULL";
        String completedAt = terminal
                ? started
                  ? "clock_timestamp() - interval '2 hours'"
                  : "clock_timestamp() - interval '1 hour'"
                : "NULL";
        String sourceExpiresAt = terminal && started
                ? retained
                  ? "clock_timestamp() + interval '1 day'"
                  : "clock_timestamp() - interval '1 hour'"
                : "NULL";
        String metadataExpiresAt = terminal
                ? "clock_timestamp() + interval '365 days'"
                : "NULL";
        String mapping = started
                ? "'" + inputSchemaJson() + "'::jsonb"
                : "NULL";
        String snapshot = started ? "'{}'::jsonb" : "NULL";
        String profileId = started ? "'" + PROFILE_ID + "'" : "NULL";
        String storedProfileVersion = started
                ? Integer.toString(profileVersion)
                : "NULL";
        String inputHash = started ? "repeat('6', 64)" : "NULL";
        String configFingerprint = started
                ? "repeat('7', 64)"
                : "NULL";
        String parentRun = rootRunId == null
                ? "NULL"
                : "'" + rootRunId + "'";
        String rootRun = rootRunId == null
                ? "NULL"
                : "'" + rootRunId + "'";
        String runType = rootRunId == null ? "INITIAL" : "FULL_RESCORE";
        String parentDecision = rootRunId == null ? "NULL" : "1";
        String approval = semanticApprovalId == null
                ? "NULL"
                : "'" + semanticApprovalId + "'";
        String failureCode = switch (status) {
            case "FAILED" -> "'TEST_CONTEXT_FAILED'";
            case "CANCELLED" -> "'TEST_CONTEXT_CANCELLED'";
            default -> "NULL";
        };
        String runSql = """
                INSERT INTO push_evaluation_runs (
                    id, project_id, owner_id, source_artifact_uri,
                    source_sha256, source_state, retention_deadline,
                    retention_policy_version, source_expires_at,
                    metadata_expires_at, preflight_status,
                    preflight_summary_json, column_mapping_json,
                    input_snapshot_json, profile_id, profile_version,
                    status, progress, total_rows, processed_rows,
                    decision_version, created_at, uploaded_at,
                    started_at, updated_at, completed_at, failure_code,
                    parent_run_id, root_run_id, run_type,
                    input_snapshot_hash, config_fingerprint,
                    parent_decision_version, semantic_approval_id
                ) VALUES (
                    '%s', '%s', 'qa-owner', 'pushquality://source/%s',
                    repeat('b', 64), '%s', %s,
                    'push-retention-v1', %s, %s, 'READY', '{}',
                    %s, %s, %s, %s,
                    '%s', %s, 1, %d, 1,
                    clock_timestamp() - interval '5 hours',
                    clock_timestamp() - interval '4 hours',
                    %s, clock_timestamp(), %s, %s,
                    %s, %s, '%s', %s, %s, %s, %s
                )
                """.formatted(
                runId,
                PROJECT_ID,
                runId,
                sourceState,
                sourceExpiresAt,
                sourceExpiresAt,
                metadataExpiresAt,
                mapping,
                snapshot,
                profileId,
                storedProfileVersion,
                status,
                terminal ? "1" : "0.5",
                terminal ? 1 : 0,
                startedAt,
                completedAt,
                failureCode,
                parentRun,
                rootRun,
                runType,
                inputHash,
                configFingerprint,
                parentDecision,
                approval
        );
        if (semanticApprovalId == null) {
            execute(runSql);
        } else {
            executeTransaction(runSql, batchApprovalSql(
                    semanticApprovalId,
                    runId
            ));
        }
        return runId;
    }

    private static void markAuditPaused(UUID runId) throws SQLException {
        execute("""
                INSERT INTO push_evaluation_jobs (
                    run_id, project_id, status, checkpoint_row_number,
                    pause_requested_at, attempt_count,
                    next_attempt_at, created_at, updated_at
                ) VALUES (
                    '%s', '%s', 'PAUSED', 0,
                    clock_timestamp() - interval '1 minute', 0,
                    clock_timestamp(),
                    clock_timestamp() - interval '2 minutes',
                    clock_timestamp() - interval '1 minute'
                )
                """.formatted(runId, PROJECT_ID));
    }

    private static SemanticApprovalFixture seedBatchRunApproval(
            String status
    ) throws SQLException {
        UUID approvalId = UUID.randomUUID();
        UUID runId = seedContextRun(
                status,
                "AVAILABLE",
                true,
                true,
                1,
                null,
                approvalId
        );
        return new SemanticApprovalFixture(
                approvalId,
                seedSemanticBatch(
                        runId,
                        EvaluationSubjectType.BATCH_RUN,
                        runId
                )
        );
    }

    private static String batchApprovalSql(
            UUID approvalId,
            UUID runId
    ) {
        return """
                INSERT INTO push_semantic_execution_approvals (
                    id, project_id, run_id,
                    evaluation_subject_type, evaluation_subject_id,
                    agent_name, config_fingerprint, permission_code,
                    authorized_read_scopes, authorized_write_scopes,
                    status, created_by, created_at, expires_at
                ) VALUES (
                    '%s', '%s', '%s', 'BATCH_RUN', '%s',
                    'push-message-semantic-evaluator', repeat('7', 64),
                    'PUSHQUALITY_SEMANTIC_EVALUATE',
                    '["PUSHQUALITY_SEMANTIC_BATCH_READ"]',
                    '["PUSHQUALITY_SEMANTIC_STAGE_RESULTS_WRITE"]',
                    'ACTIVE', 'qa-owner',
                    clock_timestamp() - interval '1 hour',
                    clock_timestamp() + interval '1 day'
                )
                """.formatted(approvalId, PROJECT_ID, runId, runId);
    }

    private static SemanticApprovalFixture seedRowApprovalScenario(
            SourceFixture fixture,
            boolean contributesToBatchVerdict,
            String approvalStatus,
            boolean expired
    ) throws SQLException {
        UUID approvalId = UUID.randomUUID();
        UUID evaluationId = UUID.randomUUID();
        String createdAt = expired
                ? "clock_timestamp() - interval '2 days'"
                : "clock_timestamp() - interval '1 hour'";
        String expiresAt = expired
                ? "clock_timestamp() - interval '1 day'"
                : "clock_timestamp() + interval '1 day'";
        String revokedAt = "REVOKED".equals(approvalStatus)
                ? "clock_timestamp() - interval '30 minutes'"
                : "NULL";
        String revocationReason = "REVOKED".equals(approvalStatus)
                ? "'TEST_REVOKED'"
                : "NULL";
        execute("""
                INSERT INTO push_semantic_execution_approvals (
                    id, project_id, run_id,
                    evaluation_subject_type, evaluation_subject_id,
                    agent_name, config_fingerprint, permission_code,
                    authorized_read_scopes, authorized_write_scopes,
                    status, created_by, created_at, expires_at,
                    revoked_at, revocation_reason
                ) VALUES (
                    '%s', '%s', '%s', 'ROW_REVISION', '%s',
                    'push-message-semantic-evaluator', repeat('7', 64),
                    'PUSHQUALITY_SEMANTIC_EVALUATE',
                    '["PUSHQUALITY_SEMANTIC_BATCH_READ"]',
                    '["PUSHQUALITY_SEMANTIC_STAGE_RESULTS_WRITE"]',
                    '%s', 'qa-owner', %s, %s, %s, %s
                )
                """.formatted(
                approvalId,
                PROJECT_ID,
                fixture.runId(),
                evaluationId,
                approvalStatus,
                createdAt,
                expiresAt,
                revokedAt,
                revocationReason
        ));
        String trigger = contributesToBatchVerdict
                ? "BATCH_CHILD"
                : "SAME_CONTENT";
        String reason = contributesToBatchVerdict
                ? "SYSTEM_BATCH_EVALUATION"
                : "USER_REQUESTED";
        execute("""
                INSERT INTO push_row_evaluations (
                    id, project_id, source_run_id, root_run_id,
                    source_row_id, origin_row_id,
                    parent_row_evaluation_id, content_revision_id,
                    revision_number, trigger, status,
                    contributes_to_batch_verdict, semantic_state,
                    profile_version, rule_version,
                    prompt_version, rubric_version,
                    model_capability_profile_version, model_fingerprint,
                    semantic_cache_policy, cache_status, approval_id,
                    attempt_count, version, idempotency_key_hash,
                    request_fingerprint, command_reason,
                    display_metrics_json, requires_human_review,
                    created_by, created_at, started_at
                ) VALUES (
                    '%s', '%s', '%s', '%s',
                    '%s', '%s', '%s', '%s',
                    2, '%s', 'EVALUATING', %s, 'RUNNING',
                    1, 'rules-v1', 'prompts-v1', 'rubrics-v1',
                    'model-capability-v1', repeat('d', 64),
                    'BYPASS', 'BYPASSED', '%s',
                    1, 1, '%s', '%s', '%s',
                    '{}', false, 'qa-owner',
                    clock_timestamp() - interval '10 minutes',
                    clock_timestamp() - interval '5 minutes'
                )
                """.formatted(
                evaluationId,
                PROJECT_ID,
                fixture.runId(),
                fixture.runId(),
                fixture.rowId(),
                fixture.originId(),
                fixture.parentEvaluationId(),
                fixture.contentRevisionId(),
                trigger,
                contributesToBatchVerdict,
                approvalId,
                hash(UUID.randomUUID()),
                hash(UUID.randomUUID()),
                reason
        ));
        return new SemanticApprovalFixture(
                approvalId,
                seedSemanticBatch(
                        fixture.runId(),
                        EvaluationSubjectType.ROW_REVISION,
                        evaluationId
                )
        );
    }

    private static PushSemanticBatchAccess seedSemanticBatch(
            UUID runId,
            EvaluationSubjectType subjectType,
            UUID subjectId
    ) {
        UUID batchId = UUID.randomUUID();
        UUID artifactId = UUID.randomUUID();
        Instant createdAt = Instant.now()
                .minusSeconds(60)
                .truncatedTo(ChronoUnit.MICROS);
        Instant retentionDeadline = Instant.now()
                .plusSeconds(3_600)
                .truncatedTo(ChronoUnit.MICROS);
        String configFingerprint = "7".repeat(64);
        String taskInputFingerprint = "8".repeat(64);
        PushSemanticBatchVersions versions = semanticBatchVersions();
        List<ExpectedReference> references = List.of(
                new ExpectedReference(
                        "item-1",
                        "a".repeat(64),
                        null
                )
        );
        String batchFingerprint = PushSemanticBatchFingerprint.digest(
                PROJECT_ID,
                runId,
                subjectType,
                subjectId,
                batchId,
                artifactId,
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                configFingerprint,
                taskInputFingerprint,
                versions,
                retentionDeadline,
                references
        );
        PersistedSemanticBatch batch = new PersistedSemanticBatch(
                PROJECT_ID,
                runId,
                subjectType,
                subjectId,
                batchId,
                artifactId,
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                configFingerprint,
                taskInputFingerprint,
                batchFingerprint,
                versions,
                references,
                new StoredSemanticArtifact(
                        "pushquality://projects/" + PROJECT_ID
                                + "/runs/" + runId
                                + "/semantic/batches/" + artifactId,
                        "9".repeat(64),
                        64
                ),
                SemanticBatchStatus.READY,
                retentionDeadline,
                createdAt
        );
        assertThat(semanticRepository.putBatchIfAbsent(batch).block())
                .isNotNull();
        return semanticBatchService.loadBatchAccess(
                PROJECT_ID,
                batchId
        ).block();
    }

    private static PushSemanticBatchVersions semanticBatchVersions() {
        return new PushSemanticBatchVersions(
                "profile-v1",
                "prompt-v1",
                "1".repeat(64),
                "rubric-v1",
                "2".repeat(64),
                "output-v1",
                "3".repeat(64),
                "model-capability-v1",
                "4".repeat(64),
                PushSemanticBatchSanitizer.VERSION,
                "content-only-v1",
                PushSemanticResolvedInferenceManifest.resolve(
                        SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                        null
                )
        );
    }

    private static void assertApprovalDenied(
            UUID approvalId,
            PushSemanticBatchAccess access
    ) {
        assertThatThrownBy(() -> approvalAdapter.requireActive(
                approvalId,
                access
        ).block())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(
                        "semantic execution approval binding is invalid"
                );
    }

    private static String inputSchemaJson() {
        return """
                {
                  "schemaVersion":"push-candidate-row-v2",
                  "requiredHeaders":["push_title","push_text"],
                  "ignoredHeaders":[],
                  "columnMapping":{
                    "id":"id",
                    "insightTitle":"insight_title",
                    "insightDescription":"insight_description",
                    "pushTitle":"push_title",
                    "pushText":"push_text"
                  }
                }
                """.replace("\n", "").trim();
    }

    private static SourceFixture seedSource(
            String status,
            boolean retained
    ) throws SQLException {
        UUID runId = UUID.randomUUID();
        UUID rowId = UUID.randomUUID();
        UUID originId = UUID.randomUUID();
        UUID contentRevisionId = UUID.randomUUID();
        UUID parentEvaluationId = UUID.randomUUID();
        boolean terminal = List.of(
                "COMPLETED", "FAILED", "CANCELLED"
        ).contains(status);
        String sourceState = retained ? "AVAILABLE" : "EXPIRED";
        String completedAt = terminal
                ? "clock_timestamp() - interval '2 hours'"
                : "NULL";
        String sourceExpiresAt = terminal
                ? retained
                  ? "clock_timestamp() + interval '1 day'"
                  : "clock_timestamp() - interval '1 hour'"
                : "NULL";
        String metadataExpiresAt = terminal
                ? "clock_timestamp() + interval '365 days'"
                : "NULL";
        String failureCode = switch (status) {
            case "FAILED" -> "'TEST_SOURCE_FAILED'";
            case "CANCELLED" -> "'TEST_SOURCE_CANCELLED'";
            default -> "NULL";
        };

        execute("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, owner_id, source_artifact_uri,
                    source_sha256, source_state, retention_deadline,
                    retention_policy_version, source_expires_at,
                    metadata_expires_at, preflight_status,
                    preflight_summary_json, column_mapping_json,
                    input_snapshot_json, profile_id, profile_version,
                    status, progress,
                    total_rows, processed_rows, decision_version,
                    created_at, uploaded_at, started_at, updated_at,
                    completed_at, failure_code, run_type,
                    input_snapshot_hash, config_fingerprint
                ) VALUES (
                    '%s', '%s', 'qa-owner', 'pushquality://source/%s',
                    repeat('b', 64), '%s', %s,
                    'push-retention-v1', %s, %s, 'READY', '{}',
                    '%s'::jsonb, '{}'::jsonb, '%s', 1, '%s', %s,
                    1, 1, 1,
                    clock_timestamp() - interval '5 hours',
                    clock_timestamp() - interval '4 hours',
                    clock_timestamp() - interval '3 hours',
                    clock_timestamp(), %s, %s, 'INITIAL',
                    repeat('6', 64), repeat('7', 64)
                )
                """.formatted(
                runId,
                PROJECT_ID,
                runId,
                sourceState,
                sourceExpiresAt,
                sourceExpiresAt,
                metadataExpiresAt,
                inputSchemaJson(),
                PROFILE_ID,
                status,
                terminal ? "1" : "0.5",
                completedAt,
                failureCode
        ));
        execute("""
                INSERT INTO push_content_revisions (
                    id, project_id, origin_row_id, content_hash,
                    artifact_locator, content_visibility,
                    created_by, created_at, retention_deadline
                ) VALUES (
                    '%s', '%s', '%s', '%s',
                    'pushquality://projects/%s/runs/%s/normalized/%s',
                    'AVAILABLE', 'qa-owner',
                    clock_timestamp() - interval '3 hours',
                    clock_timestamp() + interval '1 day'
                )
                """.formatted(
                contentRevisionId,
                PROJECT_ID,
                originId,
                hash(contentRevisionId),
                PROJECT_ID,
                runId,
                contentRevisionId
        ));
        execute("""
                INSERT INTO push_evaluation_rows (
                    id, project_id, run_id, row_number, origin_row_id,
                    user_id_hmac, content_hash, source_state,
                    content_visibility, requires_human_review,
                    display_metrics_json, row_version,
                    created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', 1, '%s',
                    '%s', '%s', 'AVAILABLE', 'AVAILABLE', false,
                    '{}', 0,
                    clock_timestamp() - interval '3 hours',
                    clock_timestamp() - interval '2 hours'
                )
                """.formatted(
                rowId,
                PROJECT_ID,
                runId,
                originId,
                hash(rowId),
                hash(contentRevisionId)
        ));
        execute("""
                INSERT INTO push_row_evaluations (
                    id, project_id, source_run_id, root_run_id,
                    source_row_id, origin_row_id, content_revision_id,
                    revision_number, trigger, status,
                    contributes_to_batch_verdict, system_verdict,
                    quality_score, max_severity, semantic_state,
                    profile_version, rule_version,
                    semantic_cache_policy, cache_status,
                    attempt_count, version, idempotency_key_hash,
                    request_fingerprint, command_reason,
                    display_metrics_json, requires_human_review,
                    created_by, created_at, started_at, completed_at
                ) VALUES (
                    '%s', '%s', '%s', '%s',
                    '%s', '%s', '%s',
                    1, 'BATCH_INITIAL', 'COMPLETED',
                    true, 'PASS', 100, 'INFO', 'COMPLETED',
                    1, 'rules-v1', 'ALLOW_REUSE', 'MISS',
                    1, 0, '%s', '%s', 'SYSTEM_BATCH_EVALUATION',
                    '{}', false, 'qa-owner',
                    clock_timestamp() - interval '3 hours',
                    clock_timestamp() - interval '150 minutes',
                    clock_timestamp() - interval '2 hours'
                )
                """.formatted(
                parentEvaluationId,
                PROJECT_ID,
                runId,
                runId,
                rowId,
                originId,
                contentRevisionId,
                hash(UUID.randomUUID()),
                hash(UUID.randomUUID())
        ));
        execute("""
                UPDATE push_evaluation_rows
                   SET initial_row_evaluation_id = '%s',
                       latest_row_evaluation_id = '%s'
                 WHERE id = '%s'
                """.formatted(
                parentEvaluationId,
                parentEvaluationId,
                rowId
        ));
        return new SourceFixture(
                runId,
                rowId,
                originId,
                contentRevisionId,
                parentEvaluationId
        );
    }

    private static UUID seedUnpointedCompletedRevision(
            SourceFixture fixture
    ) throws SQLException {
        UUID evaluationId = UUID.randomUUID();
        insertIndividualEvaluation(
                fixture,
                evaluationId,
                "COMPLETED",
                "COMPLETED",
                null
        );
        return evaluationId;
    }

    private static UUID seedFailedIndividualRevision(
            SourceFixture fixture
    ) throws SQLException {
        UUID evaluationId = UUID.randomUUID();
        insertIndividualEvaluation(
                fixture,
                evaluationId,
                "FAILED",
                "FAILED",
                "TECHNICAL_FAILURE"
        );
        UUID commandId = UUID.randomUUID();
        execute("""
                INSERT INTO push_row_evaluation_commands (
                    id, project_id, source_run_id, source_row_id,
                    row_evaluation_id, command_type,
                    idempotency_key_hash, request_fingerprint,
                    operation_generation, actor_id, reason, reason_code,
                    previous_evaluation_status,
                    result_evaluation_status,
                    next_attempt_number, occurred_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', 'CREATE',
                    '%s', '%s', 1, 'qa-owner',
                    'Initial individual evaluation',
                    'CREATE_SAME_CONTENT', NULL, 'QUEUED', 1,
                    clock_timestamp() - interval '90 minutes'
                )
                """.formatted(
                commandId,
                PROJECT_ID,
                fixture.runId(),
                fixture.rowId(),
                evaluationId,
                hash(UUID.randomUUID()),
                hash(UUID.randomUUID())
        ));
        execute("""
                INSERT INTO push_row_evaluation_attempts (
                    id, row_evaluation_id, attempt_number,
                    trigger, status, cache_status, failure_code,
                    started_at, completed_at
                ) VALUES (
                    '%s', '%s', 1,
                    'INITIAL', 'FAILED', 'MISS', 'TECHNICAL_FAILURE',
                    clock_timestamp() - interval '80 minutes',
                    clock_timestamp() - interval '70 minutes'
                )
                """.formatted(UUID.randomUUID(), evaluationId));
        execute("""
                INSERT INTO push_row_evaluation_jobs (
                    row_evaluation_id, project_id, source_run_id,
                    source_row_id, status, last_command_id,
                    available_at, attempt_count, version, failure_code,
                    created_at, updated_at, started_at,
                    failed_at, completed_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', 'FAILED', '%s',
                    clock_timestamp() - interval '90 minutes',
                    1, 0, 'TECHNICAL_FAILURE',
                    clock_timestamp() - interval '100 minutes',
                    clock_timestamp() - interval '70 minutes',
                    clock_timestamp() - interval '80 minutes',
                    clock_timestamp() - interval '70 minutes',
                    clock_timestamp() - interval '70 minutes'
                )
                """.formatted(
                evaluationId,
                PROJECT_ID,
                fixture.runId(),
                fixture.rowId(),
                commandId
        ));
        execute("""
                UPDATE push_evaluation_rows
                   SET latest_row_evaluation_id = '%s',
                       row_version = 1,
                       updated_at = clock_timestamp()
                 WHERE id = '%s'
                """.formatted(evaluationId, fixture.rowId()));
        return evaluationId;
    }

    private static UUID seedReadyWork(
            SourceFixture fixture,
            boolean contributesToBatchVerdict
    ) throws SQLException {
        UUID evaluationId = UUID.randomUUID();
        UUID commandId = UUID.randomUUID();
        UUID approvalId = UUID.randomUUID();
        String trigger = contributesToBatchVerdict
                ? "BATCH_CHILD"
                : "SAME_CONTENT";
        String reason = contributesToBatchVerdict
                ? "SYSTEM_BATCH_EVALUATION"
                : "USER_REQUESTED";
        execute("""
                INSERT INTO push_row_evaluations (
                    id, project_id, source_run_id, root_run_id,
                    source_row_id, origin_row_id,
                    parent_row_evaluation_id, content_revision_id,
                    revision_number, trigger, status,
                    contributes_to_batch_verdict,
                    semantic_state, profile_version, rule_version,
                    prompt_version, rubric_version,
                    model_capability_profile_version, model_fingerprint,
                    semantic_cache_policy, cache_status, approval_id,
                    attempt_count, version, idempotency_key_hash,
                    request_fingerprint, command_reason,
                    display_metrics_json, requires_human_review,
                    created_by, created_at, started_at, completed_at
                ) VALUES (
                    '%s', '%s', '%s', '%s',
                    '%s', '%s', '%s', '%s',
                    2, '%s', 'QUEUED', %s,
                    'NOT_REQUESTED', 1, 'rules-v1',
                    'prompts-v1', 'rubrics-v1',
                    'model-capability-v1', repeat('d', 64),
                    'BYPASS', 'BYPASSED', '%s',
                    0, 0, '%s', '%s', '%s',
                    '{}', false, 'qa-owner',
                    clock_timestamp() - interval '10 minutes',
                    NULL, NULL
                )
                """.formatted(
                evaluationId,
                PROJECT_ID,
                fixture.runId(),
                fixture.runId(),
                fixture.rowId(),
                fixture.originId(),
                fixture.parentEvaluationId(),
                fixture.contentRevisionId(),
                trigger,
                contributesToBatchVerdict,
                approvalId,
                hash(UUID.randomUUID()),
                hash(UUID.randomUUID()),
                reason
        ));
        execute("""
                INSERT INTO push_row_evaluation_commands (
                    id, project_id, source_run_id, source_row_id,
                    row_evaluation_id, command_type,
                    idempotency_key_hash, request_fingerprint,
                    operation_generation, actor_id, reason, reason_code,
                    previous_evaluation_status,
                    result_evaluation_status,
                    next_attempt_number, occurred_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', 'CREATE',
                    '%s', '%s', 1, 'qa-owner',
                    'Queued worker eligibility fixture',
                    'CREATE_SAME_CONTENT', NULL, 'QUEUED', 1,
                    clock_timestamp() - interval '10 minutes'
                )
                """.formatted(
                commandId,
                PROJECT_ID,
                fixture.runId(),
                fixture.rowId(),
                evaluationId,
                hash(UUID.randomUUID()),
                hash(UUID.randomUUID())
        ));
        execute("""
                INSERT INTO push_row_evaluation_attempts (
                    id, row_evaluation_id, attempt_number,
                    trigger, status, cache_status,
                    started_at, completed_at
                ) VALUES (
                    '%s', '%s', 1, 'INITIAL', 'QUEUED', 'BYPASSED',
                    clock_timestamp() - interval '10 minutes', NULL
                )
                """.formatted(UUID.randomUUID(), evaluationId));
        execute("""
                INSERT INTO push_row_evaluation_jobs (
                    row_evaluation_id, project_id, source_run_id,
                    source_row_id, status, last_command_id,
                    available_at, attempt_count, version, failure_code,
                    created_at, updated_at, started_at,
                    failed_at, completed_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', 'READY', '%s',
                    clock_timestamp() - interval '9 minutes',
                    0, 0, NULL,
                    clock_timestamp() - interval '10 minutes',
                    clock_timestamp() - interval '10 minutes',
                    NULL, NULL, NULL
                )
                """.formatted(
                evaluationId,
                PROJECT_ID,
                fixture.runId(),
                fixture.rowId(),
                commandId
        ));
        execute("""
                UPDATE push_evaluation_rows
                   SET latest_row_evaluation_id = '%s',
                       row_version = 1,
                       updated_at = clock_timestamp()
                 WHERE id = '%s'
                """.formatted(evaluationId, fixture.rowId()));
        return evaluationId;
    }

    private static void insertIndividualEvaluation(
            SourceFixture fixture,
            UUID evaluationId,
            String status,
            String semanticState,
            String failureCode
    ) throws SQLException {
        String failure = failureCode == null
                ? "NULL"
                : "'" + failureCode + "'";
        execute("""
                INSERT INTO push_row_evaluations (
                    id, project_id, source_run_id, root_run_id,
                    source_row_id, origin_row_id,
                    parent_row_evaluation_id, content_revision_id,
                    revision_number, trigger, status,
                    contributes_to_batch_verdict, system_verdict,
                    quality_score, max_severity, semantic_state,
                    profile_version, rule_version,
                    semantic_cache_policy, cache_status,
                    attempt_count, version, idempotency_key_hash,
                    request_fingerprint, command_reason,
                    display_metrics_json, requires_human_review,
                    failure_code, created_by,
                    created_at, started_at, completed_at
                ) VALUES (
                    '%s', '%s', '%s', '%s',
                    '%s', '%s', '%s', '%s',
                    2, 'SAME_CONTENT', '%s', false,
                    NULL, NULL, NULL, '%s',
                    1, 'rules-v1', 'ALLOW_REUSE', 'MISS',
                    1, 0, '%s', '%s', 'USER_REQUESTED',
                    '{}', false, %s, 'qa-owner',
                    clock_timestamp() - interval '100 minutes',
                    clock_timestamp() - interval '90 minutes',
                    clock_timestamp() - interval '70 minutes'
                )
                """.formatted(
                evaluationId,
                PROJECT_ID,
                fixture.runId(),
                fixture.runId(),
                fixture.rowId(),
                fixture.originId(),
                fixture.parentEvaluationId(),
                fixture.contentRevisionId(),
                status,
                semanticState,
                hash(UUID.randomUUID()),
                hash(UUID.randomUUID()),
                failure
        ));
    }

    private static CreateCommand createCommand(
            SourceFixture fixture,
            long expectedRowVersion
    ) {
        return new CreateCommand(
                PROJECT_ID,
                fixture.runId(),
                fixture.rowId(),
                expectedRowVersion,
                hash(UUID.randomUUID()),
                hash(UUID.randomUUID()),
                1,
                EvaluationMode.SAME_CONTENT,
                SemanticCachePolicy.BYPASS,
                "USER_REASON_SHA256:" + hash(UUID.randomUUID()),
                "qa-owner",
                Instant.now(),
                new SemanticVersionSnapshot(
                        "prompts-v1",
                        "rubrics-v1",
                        "model-capability-v1",
                        "d".repeat(64)
                ),
                null
        );
    }

    private static RetryCommand retryCommand(
            SourceFixture fixture,
            UUID evaluationId
    ) {
        return new RetryCommand(
                PROJECT_ID,
                fixture.runId(),
                fixture.rowId(),
                evaluationId,
                hash(UUID.randomUUID()),
                hash(UUID.randomUUID()),
                1,
                "qa-owner",
                Instant.now()
        );
    }

    private static long evaluationCount(SourceFixture fixture)
            throws SQLException {
        return scalar("""
                SELECT count(*)
                  FROM push_row_evaluations
                 WHERE source_run_id = '%s'
                   AND source_row_id = '%s'
                """.formatted(fixture.runId(), fixture.rowId()));
    }

    private static long activeCount(SourceFixture fixture)
            throws SQLException {
        return scalar("""
                SELECT count(*)
                  FROM push_row_evaluations
                 WHERE source_run_id = '%s'
                   AND origin_row_id = '%s'
                   AND status IN (
                       'QUEUED', 'VALIDATING',
                       'EVALUATING', 'AGGREGATING'
                   )
                """.formatted(fixture.runId(), fixture.originId()));
    }

    private static void clearEvaluationJobs() throws SQLException {
        execute("TRUNCATE TABLE push_row_evaluation_jobs");
    }

    private static void assertClaimed(UUID evaluationId)
            throws SQLException {
        assertThat(text("""
                SELECT evaluation.status || ':' || job.status || ':' ||
                       evaluation.attempt_count::text || ':' ||
                       job.attempt_count::text
                  FROM push_row_evaluations evaluation
                  JOIN push_row_evaluation_jobs job
                    ON job.row_evaluation_id = evaluation.id
                 WHERE evaluation.id = '%s'
                """.formatted(evaluationId)))
                .isEqualTo("EVALUATING:RUNNING:1:1");
    }

    private static void assertFailure(
            ThrowingOperation operation,
            String reasonCode
    ) {
        assertThatThrownBy(operation::execute)
                .hasMessageContaining(reasonCode);
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static void executeTransaction(String... statements)
            throws SQLException {
        try (Connection connection = POSTGRES.createConnection("")) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                for (String sql : statements) {
                    statement.execute(sql);
                }
                connection.commit();
            } catch (SQLException | RuntimeException failure) {
                connection.rollback();
                throw failure;
            }
        }
    }

    private static long scalar(String sql) throws SQLException {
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

    private static String hash(UUID value) {
        return value.toString().replace("-", "").repeat(2);
    }

    private record SourceFixture(
            UUID runId,
            UUID rowId,
            UUID originId,
            UUID contentRevisionId,
            UUID parentEvaluationId
    ) {
    }

    private record SemanticApprovalFixture(
            UUID approvalId,
            PushSemanticBatchAccess access
    ) {
    }

    @FunctionalInterface
    private interface ThrowingOperation {
        void execute() throws Exception;
    }
}
