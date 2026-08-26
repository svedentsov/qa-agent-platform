package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.CancelRun;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.ExpireDraft;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightError;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RescoreCommit;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartCommit;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageOutcome;
import com.svedentsov.qa.pushquality.application.PushBatchAggregationService;
import com.svedentsov.qa.pushquality.application.PushEvaluationControlPort.ControlCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluationAggregator;
import com.svedentsov.qa.pushquality.application.PushSemanticClusteringService;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.IngestionArtifactBatch;
import com.svedentsov.qa.pushquality.application.PushQualityAuditReceiptBoundary;
import com.svedentsov.qa.pushquality.application.PushSoftScoringAdapter;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort;
import com.svedentsov.qa.audit.application.AuditOutboxWriter;
import com.svedentsov.qa.audit.application.AuditRuntimeCompletenessSnapshot;
import com.svedentsov.qa.audit.application.AuditRuntimeSourceReceiptOwnershipValidator;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.infrastructure.AuditRuntimeCompletenessRepository;
import com.svedentsov.qa.audit.infrastructure.PostgresAuditRuntimeSourceReceiptWriter;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ContentField;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleEvidence;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.RowDecision;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.SoftScore;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.PersistedRowEvaluation;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer.RowDuplicateSignal;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .ClusteringOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .ClusteringReceipt;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .ClusteringStatus;
import com.svedentsov.qa.agentops.domain.scoring.service.HardGateEvaluator;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricAggregationService;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricNormalizationService;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricThresholdEvaluator;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import com.svedentsov.qa.agentops.domain.scoring.service.VerdictResolver;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.IngestedRow;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.IngestionContext;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts.AuditScoreSnapshot;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts.ScoreState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.Duration;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("push-quality-postgres")
class PushEvaluationLifecyclePostgresTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "50000000-0000-0000-0000-000000000001"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
            "50000000-0000-0000-0000-000000000002"
    );
    private static final UUID PROFILE_FAMILY_ID = UUID.fromString(
            "50000000-0000-0000-0000-000000000003"
    );

    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_push_lifecycle")
            .withUsername("qa")
            .withPassword("qa");

    private static PostgresPushEvaluationRunRepository repository;
    private static PostgresPushEvaluationCommandRepository commandRepository;
    private static PostgresPushEvaluationWorkRepository workRepository;
    private static PostgresPushEvaluationControlRepository controlRepository;
    private static PostgresPushCsvIngestionRepository ingestionRepository;
    private static PostgresPushEvaluationRepository evaluationRepository;
    private static PushQualityAuditPort audit;
    private static PushQualityAuditReceiptBoundary auditReceipts;
    private static ConnectionFactory connectionFactory;
    private static com.svedentsov.qa.pushquality.domain
            .PushEvaluatorProfileContracts.Publication defaultPublication;

    @BeforeAll
    static void prepareDatabase() throws SQLException {
        postgres.start();
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            PushQualityMigrationTestSupport
                    .createChatSourceBindingBaseline(statement);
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
                    VALUES ('%s', 'Push lifecycle test', 'owner-1')
                    """.formatted(PROJECT_ID));
            createAuditBaseline(statement);
        }
        Flyway flyway = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .baselineVersion("466")
                .load();
        flyway.baseline();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);

        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_profiles (
                        id, project_id, name, version, status, profile_schema_version,
                        platform_profile, brand_policy, rules_json, thresholds_json,
                        model_capability_profile, config_fingerprint,
                        created_by
                    ) VALUES (
                        '%s', '%s', 'default', 1, 'PUBLISHED', 'push-evaluation-profile-v1',
                        '{}', '{}', '{}', '{}', '{}', repeat('a', 64), 'owner-1'
                    )
                    """.formatted(PROFILE_ID, PROJECT_ID));
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_profile_families (
                        id, project_id, stable_key, display_name, description,
                        created_by, created_at, updated_by, updated_at
                    ) VALUES (
                        '%s', '%s', 'lifecycle-default', 'default', '',
                        'owner-1', clock_timestamp(),
                        'owner-1', clock_timestamp()
                    )
                    """.formatted(PROFILE_FAMILY_ID, PROJECT_ID));
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_profile_version_bindings (
                        profile_id, project_id, profile_family_id,
                        availability_status, profile_schema_version,
                        published_at
                    ) VALUES (
                        '%s', '%s', '%s', 'PUBLISHED',
                        'push-evaluation-profile-v1', clock_timestamp()
                    )
                    """.formatted(
                    PROFILE_ID,
                    PROJECT_ID,
                    PROFILE_FAMILY_ID
            ));
        }

        connectionFactory = ConnectionFactories.get(
                "r2dbc:postgresql://" + postgres.getUsername() + ":" + postgres.getPassword()
                        + "@" + postgres.getHost() + ":" + postgres.getMappedPort(5432)
                        + "/" + postgres.getDatabaseName()
        );
        defaultPublication = evaluatorPublication(
                defaultV1SourceProfile(),
                Instant.now()
        );
        new PostgresPushEvaluatorProfilePublicationRepository(
                DatabaseClient.create(connectionFactory),
                new ObjectMapper().findAndRegisterModules()
        ).append(defaultPublication, "owner-1").block();
        audit = mock(PushQualityAuditPort.class);
        when(audit.uploadCompleted(any())).thenReturn(reactor.core.publisher.Mono.empty());
        when(audit.preflightCompleted(any())).thenReturn(reactor.core.publisher.Mono.empty());
        when(audit.evaluationStarted(any())).thenReturn(reactor.core.publisher.Mono.empty());
        R2dbcTransactionManager transactionManager =
                new R2dbcTransactionManager(connectionFactory);
        auditReceipts = new PushQualityAuditReceiptBoundary(
                new PostgresAuditRuntimeSourceReceiptWriter(
                        DatabaseClient.create(connectionFactory),
                        new AuditRuntimeSourceReceiptOwnershipValidator()
                ),
                transactionManager
        );
        repository = new PostgresPushEvaluationRunRepository(
                DatabaseClient.create(connectionFactory),
                transactionManager,
                new ObjectMapper().findAndRegisterModules(),
                audit,
                auditReceipts
        );
        commandRepository = new PostgresPushEvaluationCommandRepository(
                DatabaseClient.create(connectionFactory),
                transactionManager
        );
        workRepository = new PostgresPushEvaluationWorkRepository(
                DatabaseClient.create(connectionFactory),
                new R2dbcTransactionManager(connectionFactory),
                new ObjectMapper().findAndRegisterModules()
        );
        controlRepository = new PostgresPushEvaluationControlRepository(
                DatabaseClient.create(connectionFactory),
                new R2dbcTransactionManager(connectionFactory)
        );
        ingestionRepository = new PostgresPushCsvIngestionRepository(
                DatabaseClient.create(connectionFactory),
                new R2dbcTransactionManager(connectionFactory),
                new ObjectMapper().findAndRegisterModules()
        );
        evaluationRepository = new PostgresPushEvaluationRepository(
                DatabaseClient.create(connectionFactory),
                new R2dbcTransactionManager(connectionFactory),
                new ObjectMapper().findAndRegisterModules()
        );
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            createAuditReceiptTriggerAndTestOutbox(statement);
        }
    }

    @AfterAll
    static void stopPostgres() {
        postgres.stop();
    }

    @Test
    void listsOnlyPublishedProjectProfilesForTheUploadForm() {
        StepVerifier.create(repository.listPublishedProfiles(PROJECT_ID))
                .assertNext(profile -> {
                    assertThat(profile.id()).isEqualTo(PROFILE_ID);
                    assertThat(profile.profileFamilyId())
                            .isEqualTo(PROFILE_FAMILY_ID);
                    assertThat(profile.name()).isEqualTo("default");
                    assertThat(profile.version()).isOne();
                    assertThat(profile.defaultProfile()).isFalse();
                    assertThat(profile.aiMode()).isEqualTo("ADVISORY");
                })
                .verifyComplete();
    }

    @Test
    void explicitStartAtomicallyFreezesSnapshotAppendsEventAndQueuesExactlyOneJob()
            throws SQLException {
        UUID runId = UUID.randomUUID();
        Instant uploadedAt = databaseClock().minusSeconds(60);
        Run draft = draft(runId, uploadedAt)
                .withSourceFilename("pushes.csv");
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        PushMetricCardinalityGuard guard =
                new PushMetricCardinalityGuard();
        meters.config().meterFilter(guard);
        PostgresPushEvaluationRunRepository instrumentedRepository =
                new PostgresPushEvaluationRunRepository(
                        DatabaseClient.create(connectionFactory),
                        new R2dbcTransactionManager(connectionFactory),
                        new ObjectMapper().findAndRegisterModules(),
                        audit,
                        auditReceipts,
                        new PushQualityOperationalMetrics(
                                meters,
                                guard,
                                java.time.Clock.systemUTC()
                        )
                );

        Run inserted = instrumentedRepository.insertDraft(
                draft,
                48L
        ).block();
        assertThat(inserted).isNotNull();
        assertThat(inserted.status()).isEqualTo(RunStatus.UPLOADED);
        assertThat(inserted.sourceFilename()).isEqualTo("pushes.csv");
        assertThat(inserted.startedAt()).isNull();
        assertThat(count("push_evaluation_jobs", runId)).isZero();
        assertThat(count("push_evaluation_state_events", runId)).isEqualTo(1);

        StartCommit command = startCommit(runId, uploadedAt.plusSeconds(30), "c", "d", "e");
        Instant beforeStart = databaseClock();
        Run started = instrumentedRepository.start(command).block();
        Instant afterStart = databaseClock();

        assertThat(started).isNotNull();
        assertThat(started.status()).isEqualTo(RunStatus.VALIDATING);
        assertThat(started.sourceFilename()).isEqualTo("pushes.csv");
        assertThat(started.startedAt())
                .isAfterOrEqualTo(beforeStart)
                .isBeforeOrEqualTo(afterStart);
        assertThat(started.configFingerprint()).isEqualTo(command.configFingerprint());
        assertThat(started.version()).isEqualTo(1);
        assertThat(count("push_evaluation_jobs", runId)).isEqualTo(1);
        assertThat(count("push_evaluation_state_events", runId)).isEqualTo(2);
        assertThat(count("push_semantic_execution_approvals", runId)).isEqualTo(1);
        assertThat(text("""
                SELECT input_snapshot_json ->> 'schemaVersion'
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId))).isEqualTo("push-input-snapshot-v4");
        clearInvocations(audit);
        Run replay = instrumentedRepository.start(command).block();
        assertThat(replay).isNotNull();
        assertThat(replay.id()).isEqualTo(started.id());
        assertThat(count("push_evaluation_jobs", runId)).isEqualTo(1);
        assertThat(count("push_evaluation_state_events", runId)).isEqualTo(2);
        assertThat(count("push_semantic_execution_approvals", runId)).isEqualTo(1);
        verify(audit, times(0)).evaluationStarted(any());
        assertThat(meters.get("push_evaluation_runs_total")
                .tag("status", "STARTED")
                .counter()
                .count()).isEqualTo(1);

        StartCommit conflicting = startCommit(
                runId,
                uploadedAt.plusSeconds(31),
                "c",
                "f",
                "e"
        );
        StepVerifier.create(instrumentedRepository.start(conflicting))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ResponseStatusException.class);
                    assertThat(((ResponseStatusException) error).getStatusCode().value())
                            .isEqualTo(409);
                })
                .verify();
    }

    @Test
    void standaloneNumericStartUsesTheExactEvaluatorPublication()
            throws SQLException {
        UUID runId = UUID.randomUUID();
        UUID profileId = UUID.randomUUID();
        UUID familyId = UUID.randomUUID();
        Instant uploadedAt = databaseClock().minusSeconds(60);
        seedProfileWithoutPublishedBinding(profileId);
        var sourceProfile = standaloneV1SourceProfile(profileId, familyId);
        var binding = new com.svedentsov.qa.pushquality.domain
                .PushEvaluatorProfileContracts.EvaluatorBinding(
                "TOV_FRIENDLY_TONE",
                "TONE_OF_VOICE",
                com.svedentsov.qa.pushquality.domain
                        .PushSemanticRubricContracts.SemanticTaskType
                        .CONFIGURABLE_EVALUATOR_EXECUTE,
                UUID.fromString(
                        "50000000-0000-0000-0000-000000000004"
                ),
                1,
                "a".repeat(64),
                Map.of(),
                "evaluator-version:50000000-0000-0000-0000-000000000004:1",
                "b".repeat(64),
                numericRuntime()
        );
        var bindings = List.of(binding);
        var publication = new com.svedentsov.qa.pushquality.application
                .PushEvaluatorProfilePublicationCompiler().compileBindings(
                PROJECT_ID,
                profileId,
                1,
                bindings,
                com.svedentsov.qa.pushquality.domain
                        .PushEvaluatorProfileContracts.RuntimeConfiguration
                        .from(sourceProfile)
                        .withEvaluatorPromptLineage(
                                com.svedentsov.qa.pushquality.domain
                                        .PushEvaluatorProfileContracts
                                        .EvaluatorPromptLineage.materialized(
                                                bindings,
                                                "c".repeat(64)
                                        )
                        ),
                uploadedAt.plusSeconds(10)
        );
        new PostgresPushEvaluatorProfilePublicationRepository(
                DatabaseClient.create(connectionFactory),
                new ObjectMapper().findAndRegisterModules()
        ).append(publication, "owner-1").block();
        // The run is authorized by the immutable evaluator publication
        // captured in the command; no mutable/latest evaluator lookup occurs.
        repository.insertDraft(draft(runId, uploadedAt), 48L).block();

        Run started = repository.start(standaloneV1StartCommit(
                runId,
                profileId,
                familyId,
                uploadedAt.plusSeconds(30),
                publication,
                sourceProfile
        )).block();

        assertThat(started).isNotNull();
        assertThat(started.status()).isEqualTo(RunStatus.VALIDATING);
        assertThat(count("push_evaluation_jobs", runId)).isEqualTo(1);
        var ingestion = ingestionRepository.loadContext(PROJECT_ID, runId)
                .block();
        assertThat(ingestion).isNotNull();
        assertThat(ingestion.profileSchemaVersion()).isEqualTo(
                "push-evaluation-profile-v1"
        );
    }

    @Test
    void fullRescoreReplayKeepsCanonicalFamilyCapAndRootAvailability()
            throws SQLException {
        fenceOutstandingWorkerJobs();
        UUID rootRunId = UUID.randomUUID();
        Instant uploadedAt = databaseClock().minusSeconds(60);
        repository.insertDraft(draft(rootRunId, uploadedAt), 48L).block();
        repository.start(startCommitWithRunScopedIdempotency(
                rootRunId,
                uploadedAt.plusSeconds(10),
                "1",
                "2"
        )).block();
        ClaimedJob rootClaim = workRepository.claimNext(
                "worker-rescore-root",
                databaseClock(),
                Duration.ofMinutes(2)
        ).block();
        assertThat(rootClaim).isNotNull();
        assertThat(workRepository.fail(
                rootClaim,
                "ROOT_TEST_TERMINAL",
                databaseClock()
        ).block()).isTrue();

        Instant familySourceCap = sqlInstant("""
                SELECT source_expires_at
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(rootRunId));
        UUID childRunId = UUID.randomUUID();
        String childIdempotencyHash =
                childRunId.toString().replace("-", "").repeat(2);
        RescoreCommit childCommit = new RescoreCommit(
                childRunId,
                rootRunId,
                PROJECT_ID,
                "owner-1",
                "pushquality://projects/" + PROJECT_ID
                        + "/runs/" + childRunId + "/source",
                "b".repeat(64),
                UUID.randomUUID(),
                childIdempotencyHash,
                databaseClock()
        );

        Run child = repository.rescore(childCommit).block();

        assertThat(child).isNotNull();
        assertThat(child.parentRunId()).isEqualTo(rootRunId);
        assertThat(child.rootRunId()).isEqualTo(rootRunId);
        assertThat(child.runType()).isEqualTo(RunType.FULL_RESCORE);
        assertThat(sqlInstant("""
                SELECT retention_deadline
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(childRunId))).isEqualTo(familySourceCap);
        assertThat(nullableSqlInstant("""
                SELECT source_expires_at
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(childRunId))).isNull();

        Run replay = repository.findRescoreByIdempotency(
                PROJECT_ID,
                "owner-1",
                rootRunId,
                childIdempotencyHash
        ).block();
        assertThat(replay).isNotNull();
        assertThat(replay.id()).isEqualTo(childRunId);
        StepVerifier.create(repository.findRescoreByIdempotency(
                        PROJECT_ID,
                        "owner-1",
                        UUID.randomUUID(),
                        childIdempotencyHash
                ))
                .expectErrorSatisfies(error -> {
                    assertThat(error)
                            .isInstanceOf(ResponseStatusException.class);
                    ResponseStatusException response =
                            (ResponseStatusException) error;
                    assertThat(response.getStatusCode().value())
                            .isEqualTo(409);
                    assertThat(response.getReason())
                            .isEqualTo("IDEMPOTENCY_KEY_REUSED");
                })
                .verify();

        var cancelled = commandRepository.cancel(new CancelRun(
                PROJECT_ID,
                childRunId,
                "owner-1",
                "RESCORE_TEST_CANCELLED",
                databaseClock()
        )).block();
        assertThat(cancelled).isNotNull();
        assertThat(cancelled.runStatus()).isEqualTo(RunStatus.CANCELLED);
        assertThat(sqlInstant("""
                SELECT source_expires_at
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(childRunId))).isEqualTo(familySourceCap);
        assertThat(sqlInstant("""
                SELECT retention_deadline
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(childRunId))).isEqualTo(familySourceCap);

        execute("""
                UPDATE push_evaluation_runs
                   SET source_state = 'EXPIRED'
                 WHERE id = '%s'
                """.formatted(rootRunId));
        UUID grandchildRunId = UUID.randomUUID();
        RescoreCommit grandchildCommit = new RescoreCommit(
                grandchildRunId,
                childRunId,
                PROJECT_ID,
                "owner-1",
                "pushquality://projects/" + PROJECT_ID
                        + "/runs/" + grandchildRunId + "/source",
                "b".repeat(64),
                UUID.randomUUID(),
                grandchildRunId.toString()
                        .replace("-", "")
                        .repeat(2),
                databaseClock()
        );
        StepVerifier.create(repository.rescore(grandchildCommit))
                .expectErrorSatisfies(error -> {
                    assertThat(error)
                            .isInstanceOf(ResponseStatusException.class);
                    ResponseStatusException response =
                            (ResponseStatusException) error;
                    assertThat(response.getStatusCode().value())
                            .isEqualTo(410);
                    assertThat(response.getReason())
                            .isEqualTo("SOURCE_UNAVAILABLE");
                })
                .verify();
        assertThat(repository.findById(grandchildRunId).block()).isNull();
    }

    @Test
    void databaseLifecycleClockSurvivesSkewedCallerAndKeepsJobClaimableAndCancellable()
            throws SQLException {
        fenceOutstandingWorkerJobs();
        UUID runId = UUID.randomUUID();
        Instant callerClock = databaseClock().plus(Duration.ofDays(30));

        Instant beforeUpload = databaseClock();
        Run inserted = repository.insertDraft(draft(runId, callerClock), 48L).block();
        Instant afterUpload = databaseClock();

        assertThat(inserted).isNotNull();
        assertThat(inserted.createdAt())
                .isAfterOrEqualTo(beforeUpload)
                .isBeforeOrEqualTo(afterUpload);
        assertThat(inserted.uploadedAt()).isEqualTo(inserted.createdAt());
        assertThat(inserted.updatedAt()).isEqualTo(inserted.createdAt());
        assertThat(sqlInstant("""
                SELECT retention_deadline
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                 """.formatted(runId)))
                .isEqualTo(inserted.uploadedAt().plus(Duration.ofHours(24)));
        assertThat(sqlInstant("""
                SELECT draft_expires_at
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId)))
                .isEqualTo(inserted.uploadedAt().plus(Duration.ofHours(24)));

        Instant beforeStart = databaseClock();
        Run started = repository.start(startCommit(
                runId,
                callerClock.plusSeconds(1),
                "a",
                "b",
                "f"
        )).block();
        Instant afterStart = databaseClock();

        assertThat(started).isNotNull();
        assertThat(started.startedAt())
                .isAfterOrEqualTo(beforeStart)
                .isBeforeOrEqualTo(afterStart);
        assertThat(started.updatedAt()).isEqualTo(started.startedAt());
        assertThat(sqlInstant("""
                SELECT next_attempt_at
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId))).isEqualTo(started.startedAt());
        assertThat(sqlInstant("""
                SELECT occurred_at
                  FROM push_evaluation_state_events
                 WHERE run_id = '%s'
                   AND sequence_number = 2
                """.formatted(runId))).isEqualTo(started.startedAt());
        assertThat(text("""
                SELECT draft_expires_at::text
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId))).isNull();
        assertThat(text("""
                SELECT source_expires_at::text
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId))).isNull();
        assertThat(text("""
                SELECT retention_deadline::text
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId))).isNull();

        ClaimedJob claimed = workRepository.claimNext(
                "worker-skewed-lifecycle-clock",
                callerClock.plusSeconds(2),
                Duration.ofMinutes(2)
        ).block();
        assertThat(claimed).isNotNull();
        assertThat(claimed.runId()).isEqualTo(runId);

        Instant beforeCancel = databaseClock();
        var cancelled = commandRepository.cancel(new CancelRun(
                PROJECT_ID,
                runId,
                "owner-1",
                "USER_CANCELLED",
                callerClock.plusSeconds(3)
        )).block();
        Instant afterCancel = databaseClock();

        assertThat(cancelled).isNotNull();
        assertThat(cancelled.runStatus()).isEqualTo(RunStatus.CANCELLED);
        assertThat(cancelled.occurredAt())
                .isAfterOrEqualTo(beforeCancel)
                .isBeforeOrEqualTo(afterCancel);
        Run persisted = repository.findById(runId).block();
        assertThat(persisted).isNotNull();
        assertThat(persisted.status()).isEqualTo(RunStatus.CANCELLED);
        assertThat(persisted.completedAt()).isAfterOrEqualTo(persisted.startedAt());
        assertThat(sqlInstant("""
                SELECT source_expires_at
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId)))
                .isEqualTo(persisted.completedAt().plus(Duration.ofDays(7)));
        assertThat(sqlInstant("""
                SELECT metadata_expires_at
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId)))
                .isEqualTo(persisted.completedAt().plus(Duration.ofDays(365)));
    }

    @Test
    void explicitStartCannotCrossRetentionDeadlineWhileWaitingForRunLock()
            throws Exception {
        UUID runId = UUID.randomUUID();
        Instant uploadedAt = databaseClock();
        repository.insertDraft(draft(runId, uploadedAt), 48L).block();

        Instant retentionDeadline;
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     UPDATE push_evaluation_runs
                        SET draft_expires_at =
                                clock_timestamp() + interval '3 seconds',
                            retention_deadline =
                                clock_timestamp() + interval '3 seconds'
                      WHERE id = '%s'
                      RETURNING draft_expires_at
                     """.formatted(runId))) {
            assertThat(result.next()).isTrue();
            retentionDeadline = result.getTimestamp(1).toInstant();
        }

        StartCommit command = startCommit(
                runId,
                databaseClock(),
                "7",
                "8",
                "9"
        );
        CompletableFuture<Throwable> startAttempt;
        try (Connection blocker = postgres.createConnection("");
             Statement statement = blocker.createStatement()) {
            blocker.setAutoCommit(false);
            try (ResultSet result = statement.executeQuery("""
                    SELECT id
                      FROM push_evaluation_runs
                     WHERE id = '%s'
                     FOR UPDATE
                    """.formatted(runId))) {
                assertThat(result.next()).isTrue();
            }

            startAttempt = CompletableFuture.supplyAsync(() -> {
                try {
                    repository.start(command).block();
                    return null;
                } catch (Throwable error) {
                    return error;
                }
            });
            awaitStartLockWait();
            awaitDatabaseTime(retentionDeadline);
            blocker.commit();
        }

        Throwable failure = startAttempt.get(10, TimeUnit.SECONDS);
        assertThat(failure).isInstanceOf(ResponseStatusException.class);
        ResponseStatusException response = (ResponseStatusException) failure;
        assertThat(response.getStatusCode().value()).isEqualTo(410);
        assertThat(response.getReason()).isEqualTo("DRAFT_EXPIRED");
        assertThat(repository.findById(runId).block().status()).isEqualTo(RunStatus.UPLOADED);
        assertThat(count("push_evaluation_jobs", runId)).isZero();
        assertThat(count("push_semantic_execution_approvals", runId)).isZero();
        assertThat(count("push_evaluation_state_events", runId)).isEqualTo(1);
    }

    @Test
    void explicitStartWaitsForConcurrentRetirementAndRejectsTheProfile()
            throws Exception {
        UUID profileId = UUID.randomUUID();
        UUID familyId = UUID.randomUUID();
        seedPublishedProfile(profileId, familyId, 1);
        UUID runId = UUID.randomUUID();
        Instant uploadedAt = databaseClock();
        repository.insertDraft(draft(runId, uploadedAt), 48L).block();
        StartCommit command = startCommit(
                runId,
                uploadedAt.plusSeconds(1),
                "a",
                "b",
                "c",
                profileId
        );

        CompletableFuture<Throwable> startAttempt;
        try (Connection blocker = postgres.createConnection("");
             Statement statement = blocker.createStatement()) {
            blocker.setAutoCommit(false);
            assertThat(statement.executeUpdate("""
                    UPDATE push_evaluation_profile_version_bindings
                       SET availability_status = 'RETIRED',
                           retired_by = 'owner-1',
                           retired_at = clock_timestamp(),
                           retirement_reason_code = 'CONCURRENT_TEST'
                     WHERE project_id = '%s'
                       AND profile_id = '%s'
                       AND availability_status = 'PUBLISHED'
                    """.formatted(PROJECT_ID, profileId))).isOne();

            startAttempt = CompletableFuture.supplyAsync(() -> {
                try {
                    repository.start(command).block();
                    return null;
                } catch (Throwable error) {
                    return error;
                }
            });
            awaitProfileBindingLockWait();
            blocker.commit();
        }

        Throwable failure = startAttempt.get(10, TimeUnit.SECONDS);
        assertThat(failure).isInstanceOf(ResponseStatusException.class);
        ResponseStatusException response = (ResponseStatusException) failure;
        assertThat(response.getStatusCode().value()).isEqualTo(422);
        assertThat(response.getReason())
                .isEqualTo("EVALUATION_PROFILE_NOT_PUBLISHED");
        assertThat(repository.findById(runId).block().status())
                .isEqualTo(RunStatus.UPLOADED);
        assertThat(count("push_evaluation_jobs", runId)).isZero();
        assertThat(count("push_semantic_execution_approvals", runId)).isZero();
        assertThat(count("push_evaluation_state_events", runId)).isEqualTo(1);
    }

    @Test
    void persistedExpiredDraftRejectsStartWithGoneSemantics()
            throws SQLException {
        UUID runId = UUID.randomUUID();
        Instant uploadedAt = databaseClock();
        repository.insertDraft(draft(runId, uploadedAt), 48L).block();
        execute("""
                UPDATE push_evaluation_runs
                   SET draft_expires_at = uploaded_at,
                       retention_deadline = uploaded_at
                 WHERE id = '%s'
                """.formatted(runId));

        commandRepository.expireDraft(new ExpireDraft(
                PROJECT_ID,
                runId,
                "push-quality-retention",
                uploadedAt.plusSeconds(1)
        )).block();

        assertThatThrownBy(() -> repository.start(startCommit(
                runId,
                uploadedAt.plusSeconds(2),
                "7",
                "8",
                "9"
        )).block())
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> {
                    ResponseStatusException response =
                            (ResponseStatusException) error;
                    assertThat(response.getStatusCode().value()).isEqualTo(410);
                    assertThat(response.getReason()).isEqualTo("DRAFT_EXPIRED");
                });

        Run persisted = repository.findById(runId).block();
        assertThat(persisted).isNotNull();
        assertThat(persisted.status()).isEqualTo(RunStatus.CANCELLED);
        assertThat(persisted.startedAt()).isNull();
        assertThat(persisted.failureCode()).isEqualTo("DRAFT_EXPIRED");
        assertThat(count("push_evaluation_jobs", runId)).isZero();
        assertThat(count("push_semantic_execution_approvals", runId)).isZero();
        assertThat(count("push_evaluation_state_events", runId)).isEqualTo(2);
    }

    @Test
    void canonicalAuditFailureRollsBackDraftAndExplicitStartMutations()
            throws SQLException {
        UUID failedDraftId = UUID.randomUUID();
        Instant uploadedAt = databaseClock().minusSeconds(60);
        when(audit.uploadCompleted(any())).thenReturn(reactor.core.publisher.Mono.error(
                new IllegalStateException("audit outbox unavailable")
        ));
        try {
            StepVerifier.create(repository.insertDraft(
                            draft(failedDraftId, uploadedAt),
                            48L
                    ))
                    .expectErrorMessage("audit outbox unavailable")
                    .verify();
        } finally {
            when(audit.uploadCompleted(any()))
                    .thenReturn(reactor.core.publisher.Mono.empty());
        }
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(failedDraftId))).isZero();
        assertThat(count("push_evaluation_state_events", failedDraftId)).isZero();

        UUID failedStartId = UUID.randomUUID();
        repository.insertDraft(draft(failedStartId, uploadedAt), 48L).block();
        when(audit.evaluationStarted(any())).thenReturn(reactor.core.publisher.Mono.error(
                new IllegalStateException("audit outbox unavailable")
        ));
        try {
            StepVerifier.create(repository.start(startCommit(
                            failedStartId,
                            uploadedAt.plusSeconds(10),
                            "0",
                            "0",
                            "0"
                    )))
                    .expectErrorMessage("audit outbox unavailable")
                    .verify();
        } finally {
            when(audit.evaluationStarted(any()))
                    .thenReturn(reactor.core.publisher.Mono.empty());
        }

        Run unchanged = repository.findById(failedStartId).block();
        assertThat(unchanged).isNotNull();
        assertThat(unchanged.status()).isEqualTo(RunStatus.UPLOADED);
        assertThat(unchanged.startedAt()).isNull();
        assertThat(count("push_evaluation_jobs", failedStartId)).isZero();
        assertThat(count("push_evaluation_state_events", failedStartId)).isEqualTo(1);
        assertThat(count("push_semantic_execution_approvals", failedStartId)).isZero();
    }

    @Test
    void realReceiptOutboxAndDraftRollbackTogetherAndSameSourceIdCanRetry()
            throws SQLException {
        DatabaseClient database = DatabaseClient.create(connectionFactory);
        R2dbcTransactionManager transactionManager =
                new R2dbcTransactionManager(connectionFactory);
        SecurityContextAccessor security = new SecurityContextAccessor("");
        AuditTrustedContextResolver contexts =
                new AuditTrustedContextResolver(security);
        PostgresAuditRuntimeSourceReceiptWriter receipts =
                new PostgresAuditRuntimeSourceReceiptWriter(
                        database,
                        new AuditRuntimeSourceReceiptOwnershipValidator()
                );
        AuditOutboxWriter failingOutbox = (draft, context) ->
                Mono.error(new IllegalStateException("audit outbox unavailable"));
        CanonicalPushQualityAuditAdapter failingAudit =
                new CanonicalPushQualityAuditAdapter(
                        failingOutbox,
                        contexts,
                        transactionManager
                );
        PushQualityAuditReceiptBoundary failingReceipts =
                new PushQualityAuditReceiptBoundary(
                        receipts,
                        transactionManager
                );
        PostgresPushEvaluationRunRepository failingRepository =
                new PostgresPushEvaluationRunRepository(
                        database,
                        transactionManager,
                        new ObjectMapper().findAndRegisterModules(),
                        failingAudit,
                        failingReceipts
                );

        UUID runId = UUID.randomUUID();
        Instant uploadedAt = Instant.parse("2026-07-28T03:45:00Z");
        Run draft = draft(runId, uploadedAt);
        RequestIdentity human = RequestIdentity.authenticated(
                "owner",
                "owner-1",
                List.of("ROLE_USER"),
                List.of(),
                List.of(PROJECT_ID.toString()),
                List.of()
        );
        StepVerifier.create(security.runAs(
                        human,
                        failingRepository.insertDraft(draft, 48L)
                ))
                .expectErrorMessage("audit outbox unavailable")
                .verify();

        assertThat(scalar("""
                SELECT count(*) FROM push_evaluation_runs WHERE id = '%s'
                """.formatted(runId))).isZero();
        assertThat(scalar("""
                SELECT count(*) FROM audit_runtime_source_receipts
                 WHERE source_record_id LIKE '%s:%%'
                """.formatted(runId))).isZero();
        assertThat(scalar("""
                SELECT count(*) FROM audit_source_expectations
                 WHERE source_record_id LIKE '%s:%%'
                """.formatted(runId))).isZero();
        assertThat(scalar("""
                SELECT count(*) FROM pushquality_test_audit_outbox
                 WHERE source_record_id LIKE '%s:%%'
                """.formatted(runId))).isZero();

        AuditOutboxWriter durableOutbox = (event, context) -> database.sql("""
                        INSERT INTO pushquality_test_audit_outbox (
                            event_type, source_record_id
                        ) VALUES (:eventType, :sourceRecordId)
                        """)
                .bind("eventType", event.eventType())
                .bind("sourceRecordId", event.source().recordId())
                .fetch()
                .rowsUpdated()
                .then();
        CanonicalPushQualityAuditAdapter durableAudit =
                new CanonicalPushQualityAuditAdapter(
                        durableOutbox,
                        contexts,
                        transactionManager
                );
        PostgresPushEvaluationRunRepository retryRepository =
                new PostgresPushEvaluationRunRepository(
                        database,
                        transactionManager,
                        new ObjectMapper().findAndRegisterModules(),
                        durableAudit,
                        new PushQualityAuditReceiptBoundary(
                                receipts,
                                transactionManager
                        )
                );

        Run inserted = security.runAs(
                human,
                retryRepository.insertDraft(draft, 48L)
        ).block();
        assertThat(inserted).isNotNull();
        assertThat(scalar("""
                SELECT count(*) FROM push_evaluation_runs WHERE id = '%s'
                """.formatted(runId))).isEqualTo(1);
        assertThat(scalar("""
                SELECT count(*) FROM audit_runtime_source_receipts
                 WHERE source_record_id LIKE '%s:%%'
                """.formatted(runId))).isEqualTo(2);
        assertThat(scalar("""
                SELECT count(*) FROM audit_source_expectations
                 WHERE source_record_id LIKE '%s:%%'
                """.formatted(runId))).isEqualTo(2);
        assertThat(scalar("""
                SELECT count(*) FROM pushquality_test_audit_outbox
                 WHERE source_record_id LIKE '%s:%%'
                """.formatted(runId))).isEqualTo(2);
    }

    @Test
    void noopAndOmittedCanonicalProducerLeaveBoundaryReceiptsMissingActual()
            throws SQLException {
        UUID runId = UUID.randomUUID();
        UUID omittedRunId = UUID.randomUUID();
        Instant uploadedAt = Instant.parse("2026-07-28T03:50:00Z");

        Run inserted = repository.insertDraft(
                draft(runId, uploadedAt),
                48L
        ).block();

        assertThat(inserted).isNotNull();
        assertThat(scalar("""
                SELECT count(*) FROM audit_runtime_source_receipts
                 WHERE source_record_id LIKE '%s:%%'
                """.formatted(runId))).isEqualTo(2);
        assertThat(scalar("""
                SELECT count(*) FROM audit_source_expectations
                 WHERE source_record_id LIKE '%s:%%'
                """.formatted(runId))).isEqualTo(2);
        assertThat(scalar("""
                SELECT count(*) FROM audit_events
                 WHERE source_record_id LIKE '%s:%%'
                """.formatted(runId))).isZero();

        TransactionalOperator.create(
                new R2dbcTransactionManager(connectionFactory)
        ).transactional(auditReceipts.registerInCurrentTransaction(
                PushQualityAuditReceiptBoundary.Event.PREFLIGHT_FAILED,
                omittedRunId,
                uploadedAt.plusSeconds(1)
        )).block();
        assertThat(scalar("""
                SELECT count(*) FROM audit_source_expectations
                 WHERE source_record_id =
                       '%s:PREFLIGHT_FAILED'
                """.formatted(omittedRunId))).isOne();
        assertThat(scalar("""
                SELECT count(*) FROM audit_events
                 WHERE source_record_id =
                       '%s:PREFLIGHT_FAILED'
                """.formatted(omittedRunId))).isZero();

        Instant observedAt = Instant.now().plus(Duration.ofMinutes(2));
        AuditRuntimeCompletenessSnapshot snapshot =
                new AuditRuntimeCompletenessRepository(
                        DatabaseClient.create(connectionFactory)
                ).snapshot(
                        Instant.now().minus(Duration.ofMinutes(2)),
                        observedAt.minus(Duration.ofMinutes(1)),
                        observedAt
                ).block();

        assertThat(snapshot).isNotNull();
        assertThat(snapshot.producers().get("pushquality-boundary")
                .actualEvents()).isZero();
        assertThat(snapshot.producers().get("pushquality-boundary")
                .missingEvents()).isGreaterThanOrEqualTo(3);
    }

    @Test
    void repositoryRejectsStartWhenPreflightIsNotReadyWithoutSideEffects() throws SQLException {
        UUID runId = UUID.randomUUID();
        Instant uploadedAt = databaseClock().minusSeconds(60);
        Preflight needsMapping = new Preflight(
                PreflightStatus.INVALID_SCHEMA,
                "UTF-8",
                ",",
                java.util.List.of("recipient", "heading", "text"),
                1,
                20,
                InputSchemaSnapshot.v2(),
                java.util.List.of(new PreflightError(
                        "CSV_REQUIRED_HEADERS_MISSING",
                        "headers",
                        "Required v2 headers are missing"
                ))
        );
        repository.insertDraft(new Run(
                runId,
                PROJECT_ID,
                "owner-1",
                "pushquality://projects/" + PROJECT_ID + "/runs/" + runId + "/source",
                "b".repeat(64),
                needsMapping,
                null,
                null,
                RunStatus.UPLOADED,
                0,
                1,
                0,
                null,
                null,
                0,
                uploadedAt,
                uploadedAt,
                null,
                uploadedAt,
                null,
                null,
                RunType.INITIAL,
                0,
                null,
                null
        ), 48L).block();

        StepVerifier.create(repository.start(startCommit(
                        runId,
                        uploadedAt.plusSeconds(10),
                        "1",
                        "2",
                        "3"
                )))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ResponseStatusException.class);
                    assertThat(((ResponseStatusException) error).getStatusCode().value())
                            .isEqualTo(422);
                })
                .verify();
        assertThat(count("push_evaluation_jobs", runId)).isZero();
        assertThat(count("push_evaluation_state_events", runId)).isEqualTo(1);
        assertThat(count("push_semantic_execution_approvals", runId)).isZero();
        assertThat(repository.findById(runId).block().status()).isEqualTo(RunStatus.UPLOADED);
    }

    @Test
    void durableWorkerClaimsWithFencingAndPersistsEverySuccessfulStage() throws SQLException {
        fenceOutstandingWorkerJobs();
        UUID runId = UUID.randomUUID();
        Instant uploadedAt = databaseClock().minusSeconds(60);
        repository.insertDraft(draft(runId, uploadedAt), 48L).block();
        repository.start(startCommitWithRunScopedIdempotency(
                runId,
                uploadedAt.plusSeconds(10),
                "1",
                "2"
        )).block();

        ClaimedJob validating = workRepository.claimNext(
                "worker-a",
                uploadedAt.plusSeconds(11),
                Duration.ofMinutes(2)
        ).block();
        assertThat(validating).isNotNull();
        assertThat(validating.runStatus()).isEqualTo(RunStatus.VALIDATING);
        assertThat(validating.attemptCount()).isEqualTo(1);
        StageOutcome validated = StageOutcome.progressed(1, 1, 0, 0, "CSV_VALIDATED");
        assertThat(workRepository.advance(
                validating,
                validated,
                RunStatus.EVALUATING,
                databaseClock()
        ).block()).isTrue();
        assertThat(workRepository.retry(
                validating,
                "STALE_LEASE_MUST_NOT_WRITE",
                Duration.ofSeconds(1)
        ).block()).isFalse();

        ClaimedJob evaluating = workRepository.claimNext(
                "worker-b",
                uploadedAt.plusSeconds(13),
                Duration.ofMinutes(2)
        ).block();
        assertThat(evaluating).isNotNull();
        assertThat(evaluating.runStatus()).isEqualTo(RunStatus.EVALUATING);
        StageOutcome evaluated = StageOutcome.progressed(1, 1, 1, 0, "RULES_EVALUATED");
        assertThat(workRepository.advance(
                evaluating,
                evaluated,
                RunStatus.AGGREGATING,
                databaseClock()
        ).block()).isTrue();

        ClaimedJob aggregating = workRepository.claimNext(
                "worker-c",
                uploadedAt.plusSeconds(15),
                Duration.ofMinutes(2)
        ).block();
        assertThat(aggregating).isNotNull();
        StageOutcome aggregated = new StageOutcome(
                1,
                1,
                1,
                0,
                97.5,
                "PASS",
                "VERDICT_AGGREGATED",
                Map.of("decisionVersion", 1)
        );
        assertThat(workRepository.advance(
                aggregating,
                aggregated,
                RunStatus.COMPLETED,
                databaseClock()
        ).block()).isTrue();

        Run completed = repository.findById(runId).block();
        assertThat(completed).isNotNull();
        assertThat(completed.status()).isEqualTo(RunStatus.COMPLETED);
        assertThat(completed.progress()).isEqualTo(1.0);
        assertThat(completed.totalScore()).isEqualTo(97.5);
        assertThat(completed.verdict()).isEqualTo("PASS");
        assertThat(completed.decisionVersion()).isEqualTo(1);
        assertThat(sqlInstant("""
                SELECT source_expires_at
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId)))
                .isEqualTo(completed.completedAt().plus(Duration.ofDays(7)));
        assertThat(sqlInstant("""
                SELECT metadata_expires_at
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId)))
                .isEqualTo(completed.completedAt().plus(Duration.ofDays(365)));
        assertThat(sqlInstant("""
                SELECT retention_deadline
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId)))
                .isEqualTo(completed.completedAt().plus(Duration.ofDays(7)));
        assertThat(count("push_evaluation_state_events", runId)).isEqualTo(5);
        assertThat(text("""
                SELECT status
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId))).isEqualTo("COMPLETED");
    }

    @Test
    void unavailableNumericAuditCompletesWithoutAgentOpsPublication()
            throws SQLException {
        fenceOutstandingWorkerJobs();
        UUID runId = UUID.randomUUID();
        Instant uploadedAt = databaseClock().minusSeconds(60);
        repository.insertDraft(draft(runId, uploadedAt), 48L).block();
        repository.start(startCommitWithRunScopedIdempotency(
                runId,
                uploadedAt.plusSeconds(10),
                "a",
                "b"
        )).block();

        ClaimedJob validating = workRepository.claimNext(
                "worker-numeric-unavailable-validate",
                uploadedAt.plusSeconds(11),
                Duration.ofMinutes(2)
        ).block();
        assertThat(workRepository.advance(
                validating,
                StageOutcome.progressed(1, 1, 0, 0, "CSV_VALIDATED"),
                RunStatus.EVALUATING,
                databaseClock()
        ).block()).isTrue();

        ClaimedJob evaluating = workRepository.claimNext(
                "worker-numeric-unavailable-evaluate",
                uploadedAt.plusSeconds(13),
                Duration.ofMinutes(2)
        ).block();
        assertThat(workRepository.advance(
                evaluating,
                StageOutcome.progressed(1, 1, 1, 1, "RULES_EVALUATED"),
                RunStatus.AGGREGATING,
                databaseClock()
        ).block()).isTrue();

        ClaimedJob aggregating = workRepository.claimNext(
                "worker-numeric-unavailable-aggregate",
                uploadedAt.plusSeconds(15),
                Duration.ofMinutes(2)
        ).block();
        String formulaDigest = "f".repeat(64);
        AuditScoreSnapshot snapshot = new AuditScoreSnapshot(
                "push-audit-score-formula-result-v1",
                "push-weighted-group-score-v1",
                formulaDigest,
                ScoreState.UNAVAILABLE,
                null,
                BigDecimal.ZERO,
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.ZERO,
                BigDecimal.ONE,
                BigDecimal.ZERO,
                null,
                null,
                1,
                0,
                1,
                1,
                List.of()
        );
        StageOutcome unavailable = new StageOutcome(
                1,
                1,
                1,
                1,
                null,
                null,
                "VERDICT_UNAVAILABLE",
                Map.of(),
                snapshot
        );
        assertThat(workRepository.advance(
                aggregating,
                unavailable,
                RunStatus.COMPLETED,
                databaseClock()
        ).block()).isTrue();

        Run completed = repository.findById(runId).block();
        assertThat(completed).isNotNull();
        assertThat(completed.status()).isEqualTo(RunStatus.COMPLETED);
        assertThat(completed.totalScore()).isNull();
        assertThat(completed.verdict()).isNull();
        assertThat(text("""
                SELECT score_formula_engine_version || ':'
                       || score_formula_digest
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId)))
                .isEqualTo("push-weighted-group-score-v1:" + formulaDigest);
        assertThat(count("push_agentops_publication_outbox", runId)).isZero();
    }

    @Test
    void cooperativePauseResumesTheSameRunFromItsDurableCheckpoint()
            throws SQLException {
        fenceOutstandingWorkerJobs();
        UUID runId = UUID.randomUUID();
        Instant uploadedAt = databaseClock().minusSeconds(60);
        repository.insertDraft(draft(runId, uploadedAt), 48L).block();
        repository.start(startCommit(
                runId,
                uploadedAt.plusSeconds(10),
                "a",
                "b",
                runId.toString().replace("-", "")
                    + runId.toString().replace("-", "")
        )).block();

        ClaimedJob validating = workRepository.claimNext(
                "worker-pause-validation",
                uploadedAt.plusSeconds(11),
                Duration.ofMinutes(2)
        ).block();
        assertThat(validating).isNotNull();
        assertThat(workRepository.advance(
                validating,
                StageOutcome.progressed(3, 3, 0, 0, "CSV_VALIDATED"),
                RunStatus.EVALUATING,
                databaseClock()
        ).block()).isTrue();

        ClaimedJob evaluating = workRepository.claimNext(
                "worker-pause-evaluation",
                uploadedAt.plusSeconds(13),
                Duration.ofMinutes(2)
        ).block();
        assertThat(evaluating).isNotNull();
        assertThat(evaluating.runStatus()).isEqualTo(RunStatus.EVALUATING);
        execute("""
                UPDATE push_evaluation_jobs
                   SET checkpoint_row_number = 1
                 WHERE run_id = '%s'
                   AND status = 'CLAIMED'
                """.formatted(runId));

        ControlCommand pause = new ControlCommand(
                PROJECT_ID,
                runId,
                "owner-1",
                databaseClock()
        );
        controlRepository.requestPause(pause).block();
        assertThat(controlRepository.pauseRequested(evaluating).block()).isTrue();
        assertThat(text("""
                SELECT status || ':' || checkpoint_row_number
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId))).isEqualTo("CLAIMED:1");

        assertThat(workRepository.pause(evaluating).block()).isTrue();
        assertThat(text("""
                SELECT status || ':' || checkpoint_row_number
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId))).isEqualTo("PAUSED:1");
        assertThat(workRepository.claimNext(
                "worker-must-not-claim-paused",
                databaseClock(),
                Duration.ofMinutes(2)
        ).block()).isNull();

        ControlCommand resume = new ControlCommand(
                PROJECT_ID,
                runId,
                "owner-1",
                databaseClock()
        );
        controlRepository.resume(resume).block();
        ClaimedJob resumed = workRepository.claimNext(
                "worker-resumed-evaluation",
                databaseClock(),
                Duration.ofMinutes(2)
        ).block();
        assertThat(resumed).isNotNull();
        assertThat(resumed.runId()).isEqualTo(runId);
        assertThat(resumed.runStatus()).isEqualTo(RunStatus.EVALUATING);
        assertThat(resumed.checkpointRowNumber()).isEqualTo(1);
        assertThat(text("""
                SELECT count(*)::text
                  FROM push_evaluation_state_events
                 WHERE run_id = '%s'
                   AND reason_code IN (
                       'USER_PAUSE_REQUESTED',
                       'USER_RESUMED'
                   )
                """.formatted(runId))).isEqualTo("2");

        assertThat(workRepository.fail(
                resumed,
                "TEST_CLEANUP",
                databaseClock()
        ).block()).isTrue();
    }

    @Test
    void durableWorkerHonorsRetryDeadlineAndTerminalFailure() throws Exception {
        fenceOutstandingWorkerJobs();
        UUID runId = UUID.randomUUID();
        Instant uploadedAt = databaseClock().minusSeconds(60);
        repository.insertDraft(draft(runId, uploadedAt), 48L).block();
        repository.start(startCommit(
                runId,
                uploadedAt.plusSeconds(10),
                "4",
                "5",
                runId.toString().replace("-", "")
                    + runId.toString().replace("-", "")
        )).block();

        ClaimedJob first = workRepository.claimNext(
                "worker-retry",
                uploadedAt.plusSeconds(11),
                Duration.ofMinutes(2)
        ).block();
        assertThat(first).isNotNull();
        assertThat(workRepository.retry(
                first,
                "CSV_READ_TRANSIENT",
                Duration.ofSeconds(2)
        ).block()).isTrue();
        Instant retryDeadline = sqlInstant("""
                SELECT next_attempt_at
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId));
        assertThat(workRepository.claimNext(
                "worker-early",
                retryDeadline.minusMillis(1),
                Duration.ofMinutes(2)
        ).block()).isNull();

        awaitDatabaseTime(retryDeadline);
        ClaimedJob retried = workRepository.claimNext(
                "worker-retry",
                retryDeadline,
                Duration.ofMinutes(2)
        ).block();
        assertThat(retried).isNotNull();
        assertThat(retried.attemptCount()).isEqualTo(2);
        Instant beforeFailure = databaseClock();
        assertThat(workRepository.fail(
                retried,
                "CSV_CONTRACT_INVALID",
                databaseClock().minus(Duration.ofDays(30))
        ).block()).isTrue();
        Instant afterFailure = databaseClock();

        Run failed = repository.findById(runId).block();
        assertThat(failed.status()).isEqualTo(RunStatus.FAILED);
        assertThat(failed.failureCode()).isEqualTo("CSV_CONTRACT_INVALID");
        assertThat(failed.completedAt())
                .isAfterOrEqualTo(beforeFailure)
                .isBeforeOrEqualTo(afterFailure);
        assertThat(count("push_evaluation_state_events", runId)).isEqualTo(3);
    }

    @Test
    void expiredLeaseReclaimDoesNotConsumeApplicationRetryBudget()
            throws Exception {
        fenceOutstandingWorkerJobs();
        UUID runId = UUID.randomUUID();
        Instant uploadedAt = databaseClock().minusSeconds(60);
        repository.insertDraft(draft(runId, uploadedAt), 48L).block();
        repository.start(startCommit(
                runId,
                uploadedAt.plusSeconds(10),
                "4",
                "5",
                runId.toString().replace("-", "")
                    + runId.toString().replace("-", "")
        )).block();

        ClaimedJob interrupted = workRepository.claimNext(
                "worker-before-restart",
                uploadedAt.plusSeconds(11),
                Duration.ofMinutes(2)
        ).block();
        assertThat(interrupted).isNotNull();
        assertThat(interrupted.attemptCount()).isEqualTo(1);

        execute("""
                UPDATE push_evaluation_jobs
                   SET lease_expires_at = clock_timestamp()
                       - interval '1 second'
                 WHERE run_id = '%s'
                """.formatted(runId));

        ClaimedJob recovered = workRepository.claimNext(
                "worker-after-restart",
                databaseClock(),
                Duration.ofMinutes(2)
        ).block();
        assertThat(recovered).isNotNull();
        assertThat(recovered.runId()).isEqualTo(runId);
        assertThat(recovered.attemptCount()).isEqualTo(1);
        assertThat(recovered.leaseToken())
                .isNotEqualTo(interrupted.leaseToken());
        assertThat(recovered.checkpointRowNumber())
                .isEqualTo(interrupted.checkpointRowNumber());

        assertThat(workRepository.fail(
                recovered,
                "TEST_CLEANUP",
                databaseClock()
        ).block()).isTrue();
    }

    @Test
    void ingestionRepositoryLoadsFrozenMappingAndPersistsRowsIdempotently()
            throws SQLException {
        UUID runId = UUID.randomUUID();
        Instant uploadedAt = databaseClock().minusSeconds(60);
        repository.insertDraft(draft(runId, uploadedAt), 48L).block();
        repository.start(startCommit(
                runId,
                uploadedAt.plusSeconds(10),
                "7",
                "8",
                "9"
        )).block();

        IngestionContext context = ingestionRepository.loadContext(PROJECT_ID, runId).block();
        assertThat(context).isNotNull();
        assertThat(context.inputSchema())
                .isEqualTo(InputSchemaSnapshot.v2());
        UUID originRowId = UUID.randomUUID();
        IngestedRow row = new IngestedRow(
                UUID.randomUUID(),
                originRowId,
                UUID.randomUUID(),
                1,
                "user-1",
                "a".repeat(64),
                "b".repeat(64),
                "c".repeat(64),
                "pushquality://projects/" + PROJECT_ID + "/runs/" + runId
                        + "/normalized/" + originRowId,
                "owner-1",
                uploadedAt.plusSeconds(11),
                null
        );
        ClaimedJob claim = workRepository.claimNext(
                "worker-ingestion-replay",
                uploadedAt.plusSeconds(11),
                Duration.ofMinutes(2)
        ).block();
        assertThat(claim).isNotNull();

        ingestionRepository.persistRows(
                claim,
                context,
                java.util.List.of(row)
        ).block();
        ingestionRepository.persistRows(
                claim,
                context,
                java.util.List.of(row)
        ).block();

        assertThat(ingestionRepository.countRows(PROJECT_ID, runId).block()).isEqualTo(1);
        assertThat(text("""
                SELECT user_id_hmac
                  FROM push_evaluation_rows
                 WHERE run_id = '%s'
                """.formatted(runId))).isEqualTo("a".repeat(64));
        assertThat(text("""
                SELECT encrypted_artifact_locator
                  FROM push_content_revisions
                 WHERE id = '%s'
                """.formatted(row.contentRevisionId()))).endsWith(originRowId.toString());
        assertThat(nullableSqlInstant("""
                SELECT retention_deadline
                  FROM push_content_revisions
                 WHERE id = '%s'
                """.formatted(row.contentRevisionId()))).isNull();

        assertThat(workRepository.fail(
                claim,
                "CSV_POST_PERSIST_FAILURE",
                databaseClock()
        ).block()).isTrue();
        assertThat(sqlInstant("""
                SELECT retention_deadline
                  FROM push_content_revisions
                 WHERE id = '%s'
                """.formatted(row.contentRevisionId())))
                .isEqualTo(sqlInstant("""
                        SELECT source_expires_at
                          FROM push_evaluation_runs
                         WHERE id = '%s'
                        """.formatted(runId)));
    }

    @Test
    void fullRescoreIngestionKeepsRunOwnedArtifactWhenCanonicalRevisionIsReused()
            throws SQLException {
        fenceOutstandingWorkerJobs();
        UUID rootRunId = UUID.randomUUID();
        Instant uploadedAt = databaseClock().minusSeconds(60);
        repository.insertDraft(draft(rootRunId, uploadedAt), 48L).block();
        repository.start(startCommitWithRunScopedIdempotency(
                rootRunId,
                uploadedAt.plusSeconds(10),
                "1",
                "2"
        )).block();
        ClaimedJob rootClaim = workRepository.claimNext(
                "worker-canonical-root",
                databaseClock(),
                Duration.ofMinutes(2)
        ).block();
        assertThat(rootClaim).isNotNull();
        IngestionContext rootContext = ingestionRepository.loadContext(
                PROJECT_ID,
                rootRunId
        ).block();
        assertThat(rootContext).isNotNull();
        UUID originRowId = PushStableIds.forRunRow(
                rootRunId,
                1,
                "origin"
        );
        UUID contentRevisionId = PushStableIds.forRunRow(
                rootRunId,
                1,
                "content-revision"
        );
        String rootLocator = normalizedLocator(rootRunId, originRowId);
        ingestionRepository.persistRows(
                rootClaim,
                rootContext,
                List.of(ingestedRow(
                        rootRunId,
                        originRowId,
                        contentRevisionId,
                        rootLocator,
                        rootContext.startedAt()
                ))
        ).block();
        assertThat(workRepository.fail(
                rootClaim,
                "ROOT_READY_FOR_RESCORE",
                databaseClock()
        ).block()).isTrue();

        UUID childRunId = UUID.randomUUID();
        Run child = repository.rescore(rescoreCommit(
                childRunId,
                rootRunId
        )).block();
        assertThat(child).isNotNull();
        ClaimedJob childClaim = workRepository.claimNext(
                "worker-redundant-child",
                databaseClock(),
                Duration.ofMinutes(2)
        ).block();
        assertThat(childClaim).isNotNull();
        IngestionContext childContext = ingestionRepository.loadContext(
                PROJECT_ID,
                childRunId
        ).block();
        assertThat(childContext).isNotNull();
        String childLocator = normalizedLocator(childRunId, originRowId);
        TrackingArtifactBatch artifacts = new TrackingArtifactBatch();

        ingestionRepository.persistRows(
                childClaim,
                childContext,
                List.of(ingestedRow(
                        childRunId,
                        originRowId,
                        contentRevisionId,
                        childLocator,
                        childContext.startedAt()
                )),
                artifacts
        ).block();

        assertThat(text("""
                SELECT encrypted_artifact_locator
                  FROM push_content_revisions
                 WHERE id = '%s'
                """.formatted(contentRevisionId))).isEqualTo(rootLocator);
        assertThat(artifacts.deletedPublished).isEmpty();
        assertThat(ingestionRepository.countRows(
                PROJECT_ID,
                childRunId
        ).block()).isEqualTo(1);
    }

    @Test
    void fullRescoreIngestionKeepsAChildArtifactForANewCanonicalRevision()
            throws SQLException {
        fenceOutstandingWorkerJobs();
        UUID rootRunId = UUID.randomUUID();
        Instant uploadedAt = databaseClock().minusSeconds(60);
        repository.insertDraft(draft(rootRunId, uploadedAt), 48L).block();
        repository.start(startCommitWithRunScopedIdempotency(
                rootRunId,
                uploadedAt.plusSeconds(10),
                "3",
                "4"
        )).block();
        ClaimedJob rootClaim = workRepository.claimNext(
                "worker-partial-root",
                databaseClock(),
                Duration.ofMinutes(2)
        ).block();
        assertThat(rootClaim).isNotNull();
        assertThat(workRepository.fail(
                rootClaim,
                "ROOT_CANCELLED_BEFORE_ROW",
                databaseClock()
        ).block()).isTrue();

        UUID childRunId = UUID.randomUUID();
        Run child = repository.rescore(rescoreCommit(
                childRunId,
                rootRunId
        )).block();
        assertThat(child).isNotNull();
        ClaimedJob childClaim = workRepository.claimNext(
                "worker-new-canonical-child",
                databaseClock(),
                Duration.ofMinutes(2)
        ).block();
        assertThat(childClaim).isNotNull();
        IngestionContext childContext = ingestionRepository.loadContext(
                PROJECT_ID,
                childRunId
        ).block();
        assertThat(childContext).isNotNull();
        UUID originRowId = PushStableIds.forRunRow(
                rootRunId,
                1,
                "origin"
        );
        UUID contentRevisionId = PushStableIds.forRunRow(
                rootRunId,
                1,
                "content-revision"
        );
        String childLocator = normalizedLocator(childRunId, originRowId);
        TrackingArtifactBatch artifacts = new TrackingArtifactBatch();

        ingestionRepository.persistRows(
                childClaim,
                childContext,
                List.of(ingestedRow(
                        childRunId,
                        originRowId,
                        contentRevisionId,
                        childLocator,
                        childContext.startedAt()
                )),
                artifacts
        ).block();

        assertThat(text("""
                SELECT encrypted_artifact_locator
                  FROM push_content_revisions
                 WHERE id = '%s'
                """.formatted(contentRevisionId))).isEqualTo(childLocator);
        assertThat(artifacts.deletedPublished).isEmpty();
        assertThat(ingestionRepository.countRows(
                PROJECT_ID,
                childRunId
        ).block()).isEqualTo(1);
    }

    @Test
    void runtimeRoleCanFinalizeCanonicalPrivateRevisionDeadline()
            throws SQLException {
        fenceOutstandingWorkerJobs();
        UUID runId = UUID.randomUUID();
        Instant uploadedAt = databaseClock().minusSeconds(60);
        repository.insertDraft(draft(runId, uploadedAt), 48L).block();
        repository.start(startCommit(
                runId,
                uploadedAt.plusSeconds(10),
                "1",
                "2",
                "3"
        )).block();
        ClaimedJob claim = workRepository.claimNext(
                "worker-runtime-retention",
                uploadedAt.plusSeconds(11),
                Duration.ofMinutes(2)
        ).block();
        assertThat(claim).isNotNull();

        UUID originRowId = UUID.randomUUID();
        IngestedRow row = new IngestedRow(
                UUID.randomUUID(),
                originRowId,
                UUID.randomUUID(),
                1,
                "user-1",
                "c".repeat(64),
                "d".repeat(64),
                "e".repeat(64),
                "pushquality://projects/" + PROJECT_ID + "/runs/" + runId
                        + "/normalized/" + originRowId,
                "owner-1",
                uploadedAt.plusSeconds(11),
                null
        );
        IngestionContext context = ingestionRepository.loadContext(
                PROJECT_ID,
                runId
        ).block();
        assertThat(context).isNotNull();
        ingestionRepository.persistRows(
                claim,
                context,
                java.util.List.of(row)
        ).block();

        executeAsRuntime("""
                WITH observed AS (
                    SELECT clock_timestamp() AS occurred_at
                )
                UPDATE push_evaluation_runs run
                   SET status = 'FAILED',
                       failure_code = 'RUNTIME_ROLE_TEST',
                       completed_at = observed.occurred_at,
                       source_expires_at =
                           observed.occurred_at + interval '7 days',
                       metadata_expires_at =
                           observed.occurred_at + interval '365 days',
                       retention_deadline =
                           observed.occurred_at + interval '7 days',
                       updated_at = observed.occurred_at,
                       version = version + 1
                  FROM observed
                 WHERE run.id = '%s'
                   AND run.project_id = '%s'
                   AND run.status = 'VALIDATING'
                """.formatted(runId, PROJECT_ID));

        assertThat(sqlInstant("""
                SELECT retention_deadline
                  FROM push_content_revisions
                 WHERE id = '%s'
                """.formatted(row.contentRevisionId())))
                .isEqualTo(sqlInstant("""
                        SELECT source_expires_at
                          FROM push_evaluation_runs
                         WHERE id = '%s'
                        """.formatted(runId)));
    }

    @Test
    void contentRetentionUsesEarliestCanonicalRootRegardlessOfTerminalOrder()
            throws SQLException {
        UUID earlierRootId = UUID.randomUUID();
        UUID laterRootId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID originRowId = UUID.randomUUID();
        UUID earlierRowId = UUID.randomUUID();
        UUID laterRowId = UUID.randomUUID();
        UUID earlierEvaluationId = UUID.randomUUID();
        UUID laterEvaluationId = UUID.randomUUID();
        Instant completedAt = databaseClock().minus(Duration.ofMinutes(1));
        Instant createdAt = completedAt.minus(Duration.ofMinutes(3));
        Instant uploadedAt = completedAt.minus(Duration.ofMinutes(2));
        Instant startedAt = completedAt.minus(Duration.ofMinutes(1));
        Instant earlierDeadline = completedAt.plus(Duration.ofDays(6));
        Instant laterDeadline = completedAt.plus(Duration.ofDays(7));

        execute("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, owner_id, source_artifact_uri,
                    source_sha256, source_state, retention_deadline,
                    draft_expires_at, source_expires_at,
                    metadata_expires_at, retention_policy_version,
                    preflight_status, preflight_summary_json,
                    column_mapping_json, profile_id, profile_version,
                    status, progress, total_rows, processed_rows,
                    partial_failure_count, decision_version,
                    created_at, uploaded_at, started_at,
                    updated_at, completed_at, run_type,
                    input_snapshot_hash, config_fingerprint, version
                ) VALUES
                    (
                        '%s', '%s', 'owner-1',
                        'pushquality://projects/%s/runs/%s/source',
                        repeat('1', 64), 'AVAILABLE', '%s',
                        NULL, '%s', '%s', 'push-retention-v1',
                        'READY', '{}',
                        '{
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
                        }',
                        '%s', 1, 'FAILED', 1, 1, 1, 0, 0,
                        '%s', '%s', '%s', '%s', '%s', 'INITIAL',
                        repeat('2', 64), repeat('3', 64), 1
                    ),
                    (
                        '%s', '%s', 'owner-1',
                        'pushquality://projects/%s/runs/%s/source',
                        repeat('4', 64), 'AVAILABLE', '%s',
                        NULL, '%s', '%s', 'push-retention-v1',
                        'READY', '{}',
                        '{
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
                        }',
                        '%s', 1, 'FAILED', 1, 1, 1, 0, 0,
                        '%s', '%s', '%s', '%s', '%s', 'INITIAL',
                        repeat('5', 64), repeat('6', 64), 1
                    )
                """.formatted(
                earlierRootId,
                PROJECT_ID,
                PROJECT_ID,
                earlierRootId,
                earlierDeadline,
                earlierDeadline,
                completedAt.plus(Duration.ofDays(365)),
                PROFILE_ID,
                createdAt,
                uploadedAt,
                startedAt,
                completedAt,
                completedAt,
                laterRootId,
                PROJECT_ID,
                PROJECT_ID,
                laterRootId,
                laterDeadline,
                laterDeadline,
                completedAt.plus(Duration.ofDays(365)),
                PROFILE_ID,
                createdAt,
                uploadedAt,
                startedAt,
                completedAt,
                completedAt
        ));
        execute("""
                INSERT INTO push_content_revisions (
                    id, project_id, origin_row_id, content_hash,
                    encrypted_artifact_locator, content_visibility,
                    created_by, created_at, retention_deadline
                ) VALUES (
                    '%s', '%s', '%s', repeat('7', 64),
                    'pushquality://shared/revisions/%s',
                    'AVAILABLE', 'owner-1', '%s', NULL
                )
                """.formatted(
                revisionId,
                PROJECT_ID,
                originRowId,
                revisionId,
                startedAt
        ));
        execute("""
                INSERT INTO push_evaluation_rows (
                    id, project_id, run_id, row_number, origin_row_id,
                    user_id_hmac, content_hash, source_state,
                    content_visibility, created_at, updated_at
                ) VALUES
                    (
                        '%s', '%s', '%s', 1, '%s',
                        repeat('8', 64), repeat('7', 64), 'AVAILABLE',
                        'AVAILABLE', '%s', '%s'
                    ),
                    (
                        '%s', '%s', '%s', 1, '%s',
                        repeat('9', 64), repeat('7', 64), 'AVAILABLE',
                        'AVAILABLE', '%s', '%s'
                    )
                """.formatted(
                earlierRowId,
                PROJECT_ID,
                earlierRootId,
                originRowId,
                startedAt,
                startedAt,
                laterRowId,
                PROJECT_ID,
                laterRootId,
                originRowId,
                startedAt,
                startedAt
        ));
        execute("""
                INSERT INTO push_row_evaluations (
                    id, project_id, source_run_id, root_run_id,
                    source_row_id, origin_row_id, content_revision_id,
                    revision_number, trigger, status,
                    contributes_to_batch_verdict, system_verdict,
                    quality_score, semantic_state, profile_version,
                    rule_version,
                    semantic_cache_policy, cache_status, attempt_count,
                    version, idempotency_key_hash, created_by,
                    created_at, started_at, completed_at
                ) VALUES
                    (
                        '%s', '%s', '%s', '%s', '%s', '%s', '%s',
                        1, 'BATCH_INITIAL', 'COMPLETED', true, 'PASS',
                        90, 'NOT_REQUESTED', 1, 'push-rules-v1',
                        'BYPASS', 'BYPASSED', 1, 1, repeat('a', 64),
                        'owner-1', '%s', '%s', '%s'
                    ),
                    (
                        '%s', '%s', '%s', '%s', '%s', '%s', '%s',
                        1, 'BATCH_INITIAL', 'COMPLETED', true, 'PASS',
                        90, 'NOT_REQUESTED', 1, 'push-rules-v1',
                        'BYPASS', 'BYPASSED', 1, 1, repeat('b', 64),
                        'owner-1', '%s', '%s', '%s'
                    )
                """.formatted(
                earlierEvaluationId,
                PROJECT_ID,
                earlierRootId,
                earlierRootId,
                earlierRowId,
                originRowId,
                revisionId,
                startedAt,
                startedAt,
                completedAt,
                laterEvaluationId,
                PROJECT_ID,
                laterRootId,
                laterRootId,
                laterRowId,
                originRowId,
                revisionId,
                startedAt,
                startedAt,
                completedAt
        ));

        // Fire the later root first.  The trigger must still resolve all
        // canonical roots and persist the earlier absolute deadline.
        execute("""
                UPDATE push_evaluation_runs
                   SET source_expires_at = source_expires_at
                 WHERE id = '%s'
                """.formatted(laterRootId));
        assertThat(sqlInstant("""
                SELECT retention_deadline
                  FROM push_content_revisions
                 WHERE id = '%s'
                """.formatted(revisionId))).isEqualTo(earlierDeadline);

        assertThatThrownBy(() -> execute("""
                UPDATE push_content_revisions
                   SET retention_deadline = '%s'
                 WHERE id = '%s'
                """.formatted(laterDeadline, revisionId)))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("content revision facts are immutable");
        assertThatThrownBy(() -> execute("""
                UPDATE push_evaluation_runs
                   SET source_expires_at = '%s'
                 WHERE id = '%s'
                """.formatted(laterDeadline, earlierRootId)))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining(
                        "canonical content retention deadline cannot be extended"
                );
    }

    @Test
    void deterministicFactsAreImmutableReplaySafeAndDriveBatchBlock()
            throws SQLException {
        fenceOutstandingWorkerJobs();
        UUID runId = UUID.randomUUID();
        Instant uploadedAt = databaseClock().minusSeconds(60);
        repository.insertDraft(draft(runId, uploadedAt), 48L).block();
        Run started = repository.start(startCommit(
                runId,
                uploadedAt.plusSeconds(10),
                "a",
                "b",
                "c"
        )).block();
        Instant startedAt = started.startedAt();

        IngestionContext ingestion = ingestionRepository.loadContext(
                PROJECT_ID,
                runId
        ).block();
        assertThat(ingestion).isNotNull();
        UUID rowId = PushStableIds.forRunRow(runId, 1, "row");
        UUID originRowId = PushStableIds.forRunRow(runId, 1, "origin");
        UUID contentRevisionId = PushStableIds.forRunRow(
                runId,
                1,
                "content-revision"
        );
        IngestedRow ingested = new IngestedRow(
                rowId,
                originRowId,
                contentRevisionId,
                1,
                "user-1",
                "d".repeat(64),
                "e".repeat(64),
                "f".repeat(64),
                "pushquality://projects/" + PROJECT_ID + "/runs/" + runId
                        + "/rows/" + originRowId,
                "owner-1",
                startedAt,
                null
        );
        ClaimedJob validating = workRepository.claimNext(
                "worker-persist-validate",
                startedAt.plusSeconds(1),
                Duration.ofMinutes(2)
        ).block();
        assertThat(validating).isNotNull();
        ingestionRepository.persistRows(
                validating,
                ingestion,
                List.of(ingested)
        ).block();
        assertThat(nullableSqlInstant("""
                SELECT retention_deadline
                  FROM push_content_revisions
                 WHERE id = '%s'
                """.formatted(contentRevisionId))).isNull();
        assertThatThrownBy(() -> executeAsRuntime("""
                UPDATE push_content_revisions
                   SET retention_deadline = created_at + interval '7 days'
                 WHERE id = '%s'
                """.formatted(contentRevisionId)))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("permission denied for table push_content_revisions");
        assertThat(workRepository.advance(
                validating,
                StageOutcome.progressed(1, 1, 0, 0, "CSV_INGESTED"),
                RunStatus.EVALUATING,
                databaseClock()
        ).block()).isTrue();
        assertThat(text("""
                SELECT status
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId))).isEqualTo("EVALUATING");
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_evaluation_runs r
                  JOIN push_evaluation_profiles p
                    ON p.id = r.profile_id
                   AND p.project_id = r.project_id
                   AND p.version = r.profile_version
                 WHERE r.id = '%s'
                """.formatted(runId))).isEqualTo(1);

        var evaluationContext = evaluationRepository.loadEvaluationContext(
                PROJECT_ID,
                runId
        ).block();
        assertThat(evaluationContext).isNotNull();
        UUID rowEvaluationId = PushStableIds.forRunRow(
                runId,
                1,
                "row-evaluation"
        );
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
                Map.of("matchCount", 1)
        );
        SoftScore score = new SoftScore(
                BigDecimal.valueOf(100),
                Map.of("clarity", BigDecimal.valueOf(100)),
                "push-soft-score-v2"
        );
        RowDecision decision = new RowDecision(
                rowId,
                score,
                Verdict.BLOCK,
                Severity.CRITICAL,
                false,
                1,
                "push-release-thresholds-v1",
                "push-hard-gates-v1"
        );
        PersistedRowEvaluation evaluation = new PersistedRowEvaluation(
                rowId,
                originRowId,
                contentRevisionId,
                rowEvaluationId,
                1,
                ingested.userIdHmac(),
                ingested.contentHash(),
                "1".repeat(64),
                List.of(hardGate),
                decision,
                new RowDuplicateSignal(rowId, null, 1, null, 1),
                startedAt
        );

        ClaimedJob evaluating = workRepository.claimNext(
                "worker-persist-evaluate",
                startedAt.plusSeconds(3),
                Duration.ofMinutes(2)
        ).block();
        assertThat(evaluating).isNotNull();
        evaluationRepository.persistEvaluations(
                evaluating,
                evaluationContext,
                List.of(evaluation)
        ).block();
        assertThat(text("""
                SELECT rule_code || '|' || severity || '|' ||
                       verification_status || '|' || source || '|' ||
                       rule_version
                  FROM push_evaluation_findings
                 WHERE row_evaluation_id = '%s'
                """.formatted(rowEvaluationId))).isEqualTo(
                "RECIPIENT_ID_EXPOSED|CRITICAL|NOT_REQUIRED|"
                        + "DETERMINISTIC|recipient-id-leakage-rule-v1"
        );
        evaluationRepository.persistEvaluations(
                evaluating,
                evaluationContext,
                List.of(evaluation)
        ).block();

        String exactReplayState = evaluationState(runId, rowId, rowEvaluationId);
        RuleFinding alteredFinding = new RuleFinding(
                hardGate.ruleCode(),
                hardGate.ruleVersion(),
                hardGate.severity(),
                hardGate.hardGate(),
                hardGate.requiresHumanReview(),
                List.of(new RuleEvidence(
                        ContentField.TITLE,
                        0,
                        4,
                        "0".repeat(64)
                )),
                Map.of("matchCount", 2)
        );
        PersistedRowEvaluation alteredFindingPayload = new PersistedRowEvaluation(
                evaluation.rowId(),
                evaluation.originRowId(),
                evaluation.contentRevisionId(),
                evaluation.rowEvaluationId(),
                evaluation.rowNumber(),
                evaluation.userIdHmac(),
                evaluation.contentHash(),
                evaluation.evaluationFingerprint(),
                List.of(alteredFinding),
                evaluation.decision(),
                evaluation.duplicateSignal(),
                evaluation.evaluatedAt()
        );
        assertThatThrownBy(() -> evaluationRepository.persistEvaluations(
                evaluating,
                evaluationContext,
                List.of(alteredFindingPayload)
        ).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Row evaluation idempotency mismatch");
        assertThat(evaluationState(runId, rowId, rowEvaluationId))
                .isEqualTo(exactReplayState);

        RowDecision alteredDisplayDecision = new RowDecision(
                rowId,
                new SoftScore(
                        BigDecimal.valueOf(100),
                        Map.of("clarity", BigDecimal.valueOf(99)),
                        "push-soft-score-v2"
                ),
                Verdict.BLOCK,
                Severity.CRITICAL,
                false,
                1,
                "push-release-thresholds-v1",
                "push-hard-gates-v1"
        );
        PersistedRowEvaluation alteredDisplayPayload = new PersistedRowEvaluation(
                evaluation.rowId(),
                evaluation.originRowId(),
                evaluation.contentRevisionId(),
                evaluation.rowEvaluationId(),
                evaluation.rowNumber(),
                evaluation.userIdHmac(),
                evaluation.contentHash(),
                evaluation.evaluationFingerprint(),
                evaluation.findings(),
                alteredDisplayDecision,
                new RowDuplicateSignal(
                        rowId,
                        "2".repeat(64),
                        2,
                        null,
                        1
                ),
                evaluation.evaluatedAt()
        );
        assertThatThrownBy(() -> evaluationRepository.persistEvaluations(
                evaluating,
                evaluationContext,
                List.of(alteredDisplayPayload)
        ).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Row evaluation idempotency mismatch");
        assertThat(evaluationState(runId, rowId, rowEvaluationId))
                .isEqualTo(exactReplayState);

        execute("""
                UPDATE push_row_evaluation_attempts
                   SET status = 'FAILED',
                       failure_code = 'TEST_ATTEMPT_DRIFT'
                 WHERE row_evaluation_id = '%s'
                """.formatted(rowEvaluationId));
        String alteredAttemptState = evaluationState(runId, rowId, rowEvaluationId);
        assertThatThrownBy(() -> evaluationRepository.persistEvaluations(
                evaluating,
                evaluationContext,
                List.of(evaluation)
        ).block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("attempt idempotency mismatch");
        assertThat(evaluationState(runId, rowId, rowEvaluationId))
                .isEqualTo(alteredAttemptState);
        execute("""
                UPDATE push_row_evaluation_attempts
                   SET status = 'COMPLETED',
                       failure_code = NULL
                 WHERE row_evaluation_id = '%s'
                """.formatted(rowEvaluationId));
        evaluationRepository.persistEvaluations(
                evaluating,
                evaluationContext,
                List.of(evaluation)
        ).block();
        assertThat(evaluationState(runId, rowId, rowEvaluationId))
                .isEqualTo(exactReplayState);

        assertThat(evaluationRepository.countCompletedEvaluations(
                PROJECT_ID,
                runId
        ).block()).isEqualTo(1);
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_row_evaluation_attempts
                 WHERE row_evaluation_id = '%s'
                """.formatted(rowEvaluationId))).isEqualTo(1);
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_evaluation_findings
                 WHERE row_evaluation_id = '%s'
                """.formatted(rowEvaluationId))).isEqualTo(1);
        assertThat(text("""
                SELECT system_verdict
                  FROM push_evaluation_rows
                 WHERE id = '%s'
                """.formatted(rowId))).isEqualTo("BLOCK");

        assertThat(workRepository.advance(
                evaluating,
                StageOutcome.progressed(1, 1, 1, 0, "RULES_EVALUATED"),
                RunStatus.AGGREGATING,
                databaseClock()
        ).block()).isTrue();

        ClaimedJob aggregating = workRepository.claimNext(
                "worker-persist-aggregate",
                startedAt.plusSeconds(5),
                Duration.ofMinutes(2)
        ).block();
        assertThat(aggregating).isNotNull();
        PushSemanticClusteringService semanticClustering =
                mock(PushSemanticClusteringService.class);
        when(semanticClustering.ensureCompleted(aggregating))
                .thenReturn(Mono.just(new ClusteringOutcome(
                        new ClusteringReceipt(
                                aggregating.projectId(),
                                aggregating.runId(),
                                "a".repeat(64),
                                ClusteringStatus.NOT_CONFIGURED,
                                null,
                                "b".repeat(64),
                                1,
                                0,
                                0,
                                0,
                                0,
                                null,
                                "SEMANTIC_CLUSTERING_NOT_CONFIGURED",
                                Map.of(
                                        "SEMANTIC_CLUSTERING_NOT_CONFIGURED",
                                        1L
                                )
                        ),
                        List.of(
                                "SEMANTIC_CLUSTERING_NOT_CONFIGURED"
                        )
                )));
        StageOutcome outcome = new PushBatchAggregationService(
                evaluationRepository,
                aggregator(),
                semanticClustering
        ).process(aggregating).block();
        assertThat(outcome).isNotNull();
        assertThat(outcome.verdict()).isEqualTo("BLOCK");
        assertThat(outcome.totalScore()).isEqualTo(100.0);
        assertThat(workRepository.advance(
                aggregating,
                outcome,
                RunStatus.COMPLETED,
                databaseClock()
        ).block()).isTrue();

        Run completed = repository.findById(runId).block();
        assertThat(completed).isNotNull();
        assertThat(completed.verdict()).isEqualTo("BLOCK");
        assertThat(completed.decisionVersion()).isEqualTo(1);
        assertThat(sqlInstant("""
                SELECT revision.retention_deadline
                  FROM push_content_revisions revision
                 WHERE revision.id = '%s'
                """.formatted(contentRevisionId)))
                .isEqualTo(sqlInstant("""
                        SELECT source_expires_at
                          FROM push_evaluation_runs
                         WHERE id = '%s'
                        """.formatted(runId)));
        assertThatThrownBy(() -> execute("""
                UPDATE push_content_revisions
                   SET retention_deadline =
                       retention_deadline + interval '1 second'
                 WHERE id = '%s'
                """.formatted(contentRevisionId)))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("content revision facts are immutable");
        assertThatThrownBy(() -> execute("""
                UPDATE push_evaluation_findings
                   SET details_json = '{"tampered":true}'::jsonb
                 WHERE row_evaluation_id = '%s'
                """.formatted(rowEvaluationId)))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("append-only");
    }

    private static Run draft(UUID runId, Instant uploadedAt) {
        return new Run(
                runId,
                PROJECT_ID,
                "owner-1",
                "pushquality://projects/" + PROJECT_ID + "/runs/" + runId + "/source",
                "b".repeat(64),
                new Preflight(
                        PreflightStatus.READY,
                        "UTF-8",
                        ",",
                        java.util.List.of(
                                "id",
                                "insight_title",
                                "insight_description",
                                "push_title",
                                "push_text"
                        ),
                        1,
                        20,
                        InputSchemaSnapshot.v2(),
                        java.util.List.of()
                ),
                null,
                null,
                RunStatus.UPLOADED,
                0,
                1,
                0,
                null,
                null,
                0,
                uploadedAt,
                uploadedAt,
                null,
                uploadedAt,
                null,
                null,
                RunType.INITIAL,
                0,
                null,
                null
        );
    }

    private static RescoreCommit rescoreCommit(
            UUID childRunId,
            UUID parentRunId
    ) throws SQLException {
        return new RescoreCommit(
                childRunId,
                parentRunId,
                PROJECT_ID,
                "owner-1",
                "pushquality://projects/" + PROJECT_ID
                        + "/runs/" + childRunId + "/source",
                "b".repeat(64),
                UUID.randomUUID(),
                childRunId.toString().replace("-", "").repeat(2),
                databaseClock()
        );
    }

    private static IngestedRow ingestedRow(
            UUID runId,
            UUID originRowId,
            UUID contentRevisionId,
            String locator,
            Instant createdAt
    ) {
        return new IngestedRow(
                PushStableIds.forRunRow(runId, 1, "row"),
                originRowId,
                contentRevisionId,
                1,
                "user-1",
                "a".repeat(64),
                "b".repeat(64),
                "c".repeat(64),
                locator,
                "owner-1",
                createdAt,
                null
        );
    }

    private static String normalizedLocator(UUID runId, UUID artifactId) {
        return "pushquality://projects/" + PROJECT_ID
                + "/runs/" + runId
                + "/normalized/" + artifactId;
    }

    private static final class TrackingArtifactBatch
            implements IngestionArtifactBatch {

        private List<UUID> deletedPublished = List.of();

        @Override
        public Mono<Void> promote() {
            return Mono.empty();
        }

        @Override
        public Mono<Void> deletePublished(List<UUID> rowIds) {
            deletedPublished = List.copyOf(rowIds);
            return Mono.empty();
        }

        @Override
        public Mono<Void> rollback(boolean advancingCheckpoint) {
            return Mono.empty();
        }

        @Override
        public Mono<Void> discardStaging() {
            return Mono.empty();
        }
    }

    private static final class PostInsertFailureArtifactBatch
            implements IngestionArtifactBatch {

        @Override
        public Mono<Void> promote() {
            return Mono.empty();
        }

        @Override
        public Mono<Void> deletePublished(List<UUID> rowIds) {
            return Mono.error(new IllegalStateException(
                    "forced post-insert failure"
            ));
        }

        @Override
        public Mono<Void> rollback(boolean advancingCheckpoint) {
            return Mono.empty();
        }

        @Override
        public Mono<Void> discardStaging() {
            return Mono.empty();
        }
    }

    private static StartCommit startCommit(
            UUID runId,
            Instant startedAt,
            String inputHashCharacter,
            String configHashCharacter,
            String idempotencyCharacter
    ) {
        return startCommit(
                runId,
                startedAt,
                inputHashCharacter,
                configHashCharacter,
                idempotencyCharacter,
                PROFILE_ID
        );
    }

    private static StartCommit startCommit(
            UUID runId,
            Instant startedAt,
            String inputHashCharacter,
            String configHashCharacter,
            String idempotencyCharacter,
            UUID profileId
    ) {
        Map<String, Object> input = new java.util.LinkedHashMap<>();
        input.put("schemaVersion", "push-input-snapshot-v4");
        input.put("inputSchema", InputSchemaSnapshot.v2());
        input.put("campaignType", "PROMO");
        input.put("locale", "ru-RU");
        input.put("platform", "ANDROID");
        if (PROFILE_ID.equals(profileId)) {
            input.put("profileRuntime", defaultProfileRuntime(startedAt));
        }
        return new StartCommit(
                runId,
                PROJECT_ID,
                "owner-1",
                0,
                profileId,
                1,
                Map.copyOf(input),
                inputHashCharacter.repeat(64),
                configHashCharacter.repeat(64),
                UUID.randomUUID(),
                idempotencyCharacter.length() == 64
                    ? idempotencyCharacter
                    : idempotencyCharacter.repeat(64),
                startedAt
        );
    }

    private static void seedPublishedProfile(
            UUID profileId,
            UUID familyId,
            int version
    ) throws SQLException {
        seedPublishedProfile(
                profileId,
                familyId,
                version,
                "push-evaluation-profile-v1"
        );
    }

    private static void seedProfileWithoutPublishedBinding(
            UUID profileId
    ) throws SQLException {
        execute("""
                INSERT INTO push_evaluation_profiles (
                    id, project_id, name, version, status,
                    profile_schema_version, platform_profile, brand_policy,
                    rules_json, thresholds_json, model_capability_profile,
                    config_fingerprint, created_by
                ) VALUES (
                    '%s', '%s', 'v1-fk-%s', 1, 'PUBLISHED',
                    'push-evaluation-profile-v1', '{}', '{}', '{}', '{}',
                    '{}', repeat('d', 64), 'owner-1'
                )
                """.formatted(profileId, PROJECT_ID, profileId));
    }

    private static void seedPublishedProfile(
            UUID profileId,
            UUID familyId,
            int version,
            String profileSchemaVersion
    ) throws SQLException {
        execute("""
                INSERT INTO push_evaluation_profile_families (
                    id, project_id, stable_key, display_name, description,
                    created_by, created_at, updated_by, updated_at
                ) VALUES (
                    '%s', '%s', 'test-%s', 'Test profile', '',
                    'owner-1', clock_timestamp(),
                    'owner-1', clock_timestamp()
                );
                INSERT INTO push_evaluation_profiles (
                    id, project_id, name, version, status,
                    profile_schema_version, platform_profile, brand_policy,
                    rules_json, thresholds_json, model_capability_profile,
                    config_fingerprint, created_by
                ) VALUES (
                    '%s', '%s', 'profile-%s', %d, 'PUBLISHED',
                    '%s', '{}', '{}', '{}', '{}',
                    '{}', repeat('d', 64), 'owner-1'
                );
                INSERT INTO push_evaluation_profile_version_bindings (
                    profile_id, project_id, profile_family_id,
                    availability_status, profile_schema_version,
                    published_at
                ) VALUES (
                    '%s', '%s', '%s', 'PUBLISHED',
                    '%s', clock_timestamp()
                )
                """.formatted(
                familyId,
                PROJECT_ID,
                familyId,
                profileId,
                PROJECT_ID,
                profileId,
                version,
                profileSchemaVersion,
                profileId,
                PROJECT_ID,
                familyId,
                profileSchemaVersion
        ));
    }

    private static StartCommit standaloneV1StartCommit(
            UUID runId,
            UUID profileId,
            UUID familyId,
            Instant startedAt,
            com.svedentsov.qa.pushquality.domain
                    .PushEvaluatorProfileContracts.Publication publication,
            com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
                    .PublishedProfile sourceProfile
    ) {
        var runtime = new com.svedentsov.qa.pushquality.domain
                .PushEvaluationContracts.ProfileRuntimeSnapshot(
                "push-profile-run-lineage-v1",
                profileId,
                familyId,
                1,
                sourceProfile.profileSchemaVersion(),
                sourceProfile.configFingerprint(),
                sourceProfile.requestedAiMode(),
                "ADVISORY",
                startedAt,
                sourceProfile.scorePolicy(),
                publication
        );
        Map<String, Object> input = new java.util.LinkedHashMap<>();
        input.put("schemaVersion", "push-input-snapshot-v4");
        input.put("inputSchema", InputSchemaSnapshot.v2());
        input.put("campaignType", "PROMO");
        input.put("locale", "ru-RU");
        input.put("platform", "ANDROID");
        input.put("profileRuntime", runtime);
        return new StartCommit(
                runId,
                PROJECT_ID,
                "owner-1",
                0,
                profileId,
                1,
                Map.copyOf(input),
                "c".repeat(64),
                "d".repeat(64),
                UUID.randomUUID(),
                runId.toString().replace("-", "").repeat(2),
                startedAt
        );
    }

    private static com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
            .PublishedProfile standaloneV1SourceProfile(
            UUID profileId,
            UUID familyId
    ) {
        return standaloneV1SourceProfile(
                profileId,
                familyId,
                "push-evaluation-profile-v1"
        );
    }

    private static com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
            .PublishedProfile defaultV1SourceProfile() {
        return new com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
                .PublishedProfile(
                PROFILE_ID,
                PROJECT_ID,
                PROFILE_FAMILY_ID,
                1,
                "PUBLISHED",
                "push-evaluation-profile-v1",
                "a".repeat(64),
                "ADVISORY",
                true,
                null
        );
    }

    private static com.svedentsov.qa.pushquality.domain
            .PushEvaluatorProfileContracts.Publication evaluatorPublication(
            com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
                    .PublishedProfile sourceProfile,
            Instant publishedAt
    ) {
        var bindings = List.of(new com.svedentsov.qa.pushquality.domain
                .PushEvaluatorProfileContracts.EvaluatorBinding(
                "TOV_FRIENDLY_TONE",
                "TONE_OF_VOICE",
                com.svedentsov.qa.pushquality.domain
                        .PushSemanticRubricContracts.SemanticTaskType
                        .CONFIGURABLE_EVALUATOR_EXECUTE,
                UUID.fromString(
                        "50000000-0000-0000-0000-000000000004"
                ),
                1,
                "a".repeat(64),
                Map.of(),
                "evaluator-version:50000000-0000-0000-0000-000000000004:1",
                "b".repeat(64),
                numericRuntime()
        ));
        var runtime = com.svedentsov.qa.pushquality.domain
                .PushEvaluatorProfileContracts.RuntimeConfiguration
                .from(sourceProfile)
                .withEvaluatorPromptLineage(
                        com.svedentsov.qa.pushquality.domain
                                .PushEvaluatorProfileContracts
                                .EvaluatorPromptLineage.materialized(
                                        bindings,
                                        "c".repeat(64)
                                )
                );
        return new com.svedentsov.qa.pushquality.application
                .PushEvaluatorProfilePublicationCompiler().compileBindings(
                PROJECT_ID,
                sourceProfile.id(),
                sourceProfile.version(),
                bindings,
                runtime,
                publishedAt
        );
    }

    private static PushEvaluatorPromptContracts.RuntimeConfiguration
            numericRuntime() {
        var scale = new PushEvaluatorPromptContracts.ScoreScale(
                PushEvaluatorPromptContracts.ScoreScale.CURRENT_VERSION,
                PushEvaluatorPromptContracts.ScoreDirection.HIGHER_IS_BETTER,
                PushEvaluatorPromptContracts.ScoreScaleMode.CONTINUOUS,
                List.of(),
                List.of(
                        new PushEvaluatorPromptContracts.ScoreAnchor(
                                BigDecimal.ZERO,
                                "Низко",
                                "Критерий не выполнен"
                        ),
                        new PushEvaluatorPromptContracts.ScoreAnchor(
                                new BigDecimal("0.5"),
                                "Частично",
                                "Критерий выполнен частично"
                        ),
                        new PushEvaluatorPromptContracts.ScoreAnchor(
                                BigDecimal.ONE,
                                "Высоко",
                                "Критерий выполнен"
                        )
                )
        );
        return new PushEvaluatorPromptContracts.RuntimeConfiguration(
                PushEvaluatorPromptContracts.RuntimeConfiguration.NUMERIC_VERSION,
                PushEvaluatorPromptContracts.ExecutionMechanism.LLM,
                PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM.inputs(),
                new PushEvaluatorPromptContracts.OutputConfiguration(
                        PushEvaluatorPromptContracts.OutputConfiguration
                                .NUMERIC_SCHEMA_VERSION,
                        Set.of(),
                        false,
                        scale
                ),
                PushEvaluatorPromptContracts.FailureAction.MARK_FAILED
        );
    }

    private static com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
            .ProfileRuntimeSnapshot defaultProfileRuntime(Instant capturedAt) {
        var sourceProfile = defaultV1SourceProfile();
        return new com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
                .ProfileRuntimeSnapshot(
                "push-profile-run-lineage-v1",
                PROFILE_ID,
                PROFILE_FAMILY_ID,
                1,
                sourceProfile.profileSchemaVersion(),
                sourceProfile.configFingerprint(),
                sourceProfile.requestedAiMode(),
                "ADVISORY",
                capturedAt,
                sourceProfile.scorePolicy(),
                defaultPublication
        );
    }

    private static com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
            .PublishedProfile standaloneV1SourceProfile(
            UUID profileId,
            UUID familyId,
            String profileSchemaVersion
    ) {
        return new com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
                .PublishedProfile(
                profileId,
                PROJECT_ID,
                familyId,
                1,
                "PUBLISHED",
                profileSchemaVersion,
                "d".repeat(64),
                "ADVISORY",
                true,
                null
        );
    }

    private static StartCommit startCommitWithRunScopedIdempotency(
            UUID runId,
            Instant startedAt,
            String inputHashCharacter,
            String configHashCharacter
    ) {
        return new StartCommit(
                runId,
                PROJECT_ID,
                "owner-1",
                0,
                PROFILE_ID,
                1,
                Map.of(
                        "schemaVersion", "push-input-snapshot-v4",
                        "inputSchema", InputSchemaSnapshot.v2(),
                        "profileRuntime", defaultProfileRuntime(startedAt)
                ),
                inputHashCharacter.repeat(64),
                configHashCharacter.repeat(64),
                UUID.randomUUID(),
                runId.toString().replace("-", "").repeat(2),
                startedAt
        );
    }

    private static long count(String table, UUID runId) throws SQLException {
        if (!java.util.Set.of(
                "push_evaluation_jobs",
                "push_evaluation_state_events",
                "push_semantic_execution_approvals",
                "push_agentops_publication_outbox"
        ).contains(table)) {
            throw new IllegalArgumentException("Unexpected table");
        }
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT count(*) FROM " + table + " WHERE run_id = '" + runId + "'"
             )) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static void fenceOutstandingWorkerJobs() throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    UPDATE push_evaluation_jobs
                       SET status = 'CANCELLED',
                           lease_owner = NULL,
                           lease_token = NULL,
                           lease_expires_at = NULL,
                           failure_code = 'TEST_ISOLATION',
                           updated_at = CURRENT_TIMESTAMP
                     WHERE status IN ('QUEUED', 'CLAIMED', 'RETRY_WAIT')
                    """);
            statement.executeUpdate("""
                    UPDATE push_evaluation_runs
                       SET status = 'CANCELLED',
                           failure_code = 'TEST_ISOLATION',
                           completed_at = CURRENT_TIMESTAMP,
                           updated_at = CURRENT_TIMESTAMP,
                           version = version + 1
                     WHERE status IN ('VALIDATING', 'EVALUATING', 'AGGREGATING')
                    """);
        }
    }

    private static String evaluationState(
            UUID runId,
            UUID rowId,
            UUID rowEvaluationId
    ) throws SQLException {
        return text("""
                SELECT jsonb_build_object(
                    'rowEvaluation', (
                        SELECT to_jsonb(evaluation)
                          FROM push_row_evaluations evaluation
                         WHERE evaluation.id = '%s'
                    ),
                    'attempts', COALESCE((
                        SELECT jsonb_agg(
                                   to_jsonb(attempt)
                                   ORDER BY attempt.attempt_number, attempt.id
                               )
                          FROM push_row_evaluation_attempts attempt
                         WHERE attempt.row_evaluation_id = '%s'
                    ), '[]'::jsonb),
                    'findings', COALESCE((
                        SELECT jsonb_agg(
                                   to_jsonb(finding)
                                   ORDER BY finding.id
                               )
                          FROM push_evaluation_findings finding
                         WHERE finding.row_evaluation_id = '%s'
                    ), '[]'::jsonb),
                    'projection', (
                        SELECT to_jsonb(projection)
                          FROM push_evaluation_rows projection
                         WHERE projection.id = '%s'
                    ),
                    'checkpoint', (
                        SELECT job.checkpoint_row_number
                          FROM push_evaluation_jobs job
                         WHERE job.run_id = '%s'
                    )
                )::text
                """.formatted(
                rowEvaluationId,
                rowEvaluationId,
                rowEvaluationId,
                rowId,
                runId
        ));
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static void executeAsRuntime(String sql) throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            try {
                statement.execute("SET LOCAL ROLE qa_runtime");
                statement.execute(sql);
                connection.commit();
            } catch (SQLException exception) {
                connection.rollback();
                throw exception;
            }
        }
    }

    private static String text(String sql) throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private static long scalar(String sql) throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static Instant databaseClock() throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT clock_timestamp()")) {
            assertThat(result.next()).isTrue();
            return result.getTimestamp(1).toInstant();
        }
    }

    private static Instant sqlInstant(String sql) throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getTimestamp(1).toInstant();
        }
    }

    private static Instant nullableSqlInstant(String sql) throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            var timestamp = result.getTimestamp(1);
            return timestamp == null ? null : timestamp.toInstant();
        }
    }

    private static void awaitStartLockWait() throws Exception {
        long timeout = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < timeout) {
            if (scalar("""
                    SELECT count(*)
                      FROM pg_stat_activity
                     WHERE datname = current_database()
                       AND wait_event_type = 'Lock'
                       AND query ILIKE '%push_evaluation_runs%'
                       AND query ILIKE '%FOR UPDATE%'
                    """) > 0) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("Start did not wait on the locked run row");
    }

    private static void awaitProfileBindingLockWait() throws Exception {
        long timeout = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < timeout) {
            if (scalar("""
                    SELECT count(*)
                      FROM pg_stat_activity
                     WHERE datname = current_database()
                       AND wait_event_type = 'Lock'
                       AND query ILIKE
                           '%push_evaluation_profile_version_bindings%'
                       AND query ILIKE '%FOR SHARE OF binding%'
                    """) > 0) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError(
                "Start did not wait on the locked profile binding"
        );
    }

    private static void awaitDatabaseTime(Instant deadline) throws Exception {
        long timeout = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (databaseClock().isBefore(deadline)) {
            if (System.nanoTime() >= timeout) {
                throw new AssertionError("Database clock did not cross retention deadline");
            }
            Thread.sleep(20);
        }
    }

    private static void createAuditBaseline(Statement statement)
            throws SQLException {
        statement.execute("CREATE EXTENSION IF NOT EXISTS pgcrypto");
        statement.execute("""
                CREATE TABLE audit_events (
                    event_id UUID PRIMARY KEY,
                    event_type VARCHAR(160) NOT NULL,
                    source_system VARCHAR(80) NOT NULL,
                    source_record_type VARCHAR(100) NOT NULL,
                    source_record_id VARCHAR(200) NOT NULL,
                    source_sequence BIGINT NOT NULL,
                    canonical_payload TEXT NOT NULL,
                    integrity_hash VARCHAR(64) NOT NULL
                )
                """);
        statement.execute("""
                CREATE TABLE audit_source_expectations (
                    producer_id VARCHAR(100) NOT NULL,
                    expected_event_type VARCHAR(160) NOT NULL,
                    expected_at TIMESTAMPTZ NOT NULL,
                    source_system VARCHAR(80) NOT NULL,
                    source_record_type VARCHAR(100) NOT NULL,
                    source_record_id VARCHAR(200) NOT NULL,
                    source_sequence BIGINT NOT NULL,
                    registered_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
                    PRIMARY KEY (
                        source_system, source_record_type,
                        source_record_id, source_sequence
                    ),
                    CONSTRAINT ck_audit_source_expectation_producer CHECK (
                        producer_id = 'authentication-boundary'
                    ),
                    CONSTRAINT ck_audit_source_expectation_contract CHECK (
                        producer_id = 'authentication-boundary'
                        AND source_system = 'auth'
                        AND source_record_type = 'login_attempt'
                        AND source_sequence = 0
                        AND expected_event_type = 'auth.login.succeeded'
                    )
                )
                """);
        statement.execute("""
                CREATE TABLE audit_runtime_source_receipts (
                    producer_id VARCHAR(100) NOT NULL,
                    expected_event_type VARCHAR(160) NOT NULL,
                    occurred_at TIMESTAMPTZ NOT NULL,
                    source_system VARCHAR(80) NOT NULL,
                    source_record_type VARCHAR(100) NOT NULL,
                    source_record_id VARCHAR(200) NOT NULL,
                    source_sequence BIGINT NOT NULL,
                    registered_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
                    PRIMARY KEY (
                        source_system, source_record_type,
                        source_record_id, source_sequence
                    ),
                    CONSTRAINT ck_audit_runtime_receipt_producer CHECK (
                        producer_id = 'authentication-boundary'
                    ),
                    CONSTRAINT ck_audit_runtime_receipt_sequence CHECK (
                        source_sequence = 0
                    ),
                    CONSTRAINT ck_audit_runtime_receipt_contract CHECK (
                        producer_id = 'authentication-boundary'
                        AND source_system = 'auth'
                        AND source_record_type = 'login_attempt'
                        AND expected_event_type = 'auth.login.succeeded'
                    )
                )
                """);
    }

    private static void createAuditReceiptTriggerAndTestOutbox(
            Statement statement
    ) throws SQLException {
        statement.execute("""
                CREATE OR REPLACE FUNCTION audit_register_source_expectation(
                    expected_producer_id VARCHAR,
                    expected_type VARCHAR,
                    occurred_at TIMESTAMPTZ,
                    expected_source_system VARCHAR,
                    expected_source_record_type VARCHAR,
                    expected_source_record_id VARCHAR,
                    expected_source_sequence BIGINT
                )
                RETURNS VOID
                LANGUAGE plpgsql
                AS $$
                BEGIN
                    INSERT INTO audit_source_expectations (
                        producer_id, expected_event_type, expected_at,
                        source_system, source_record_type,
                        source_record_id, source_sequence
                    ) VALUES (
                        expected_producer_id, expected_type, occurred_at,
                        expected_source_system, expected_source_record_type,
                        expected_source_record_id, expected_source_sequence
                    );
                END;
                $$
                """);
        statement.execute("""
                CREATE OR REPLACE FUNCTION audit_expect_runtime_source_receipt()
                RETURNS TRIGGER
                LANGUAGE plpgsql
                AS $$
                BEGIN
                    PERFORM audit_register_source_expectation(
                        NEW.producer_id,
                        NEW.expected_event_type,
                        NEW.occurred_at,
                        NEW.source_system,
                        NEW.source_record_type,
                        NEW.source_record_id,
                        NEW.source_sequence
                    );
                    RETURN NEW;
                END;
                $$
                """);
        statement.execute("""
                CREATE TRIGGER trg_audit_expect_runtime_source_receipt
                AFTER INSERT ON audit_runtime_source_receipts
                FOR EACH ROW EXECUTE FUNCTION
                    audit_expect_runtime_source_receipt()
                """);
        statement.execute("""
                CREATE TABLE pushquality_test_audit_outbox (
                    id BIGSERIAL PRIMARY KEY,
                    event_type VARCHAR(160) NOT NULL,
                    source_record_id VARCHAR(200) NOT NULL,
                    UNIQUE (event_type, source_record_id)
                )
                """);
    }

    private static PushEvaluationAggregator aggregator() {
        MetricThresholdEvaluator thresholds = new MetricThresholdEvaluator();
        ScoringEngine engine = new ScoringEngine(
                new MetricNormalizationService(),
                new MetricAggregationService(),
                new HardGateEvaluator(thresholds),
                thresholds,
                new VerdictResolver(
                        BigDecimal.valueOf(80),
                        BigDecimal.valueOf(65),
                        BigDecimal.ZERO
                )
        );
        return new PushEvaluationAggregator(new PushSoftScoringAdapter(engine));
    }
}
