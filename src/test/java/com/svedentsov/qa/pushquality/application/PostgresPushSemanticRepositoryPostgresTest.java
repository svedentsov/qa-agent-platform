package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .ExpectedReference;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort
        .PersistedSemanticBatch;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort
        .PersistedSemanticStageResult;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort
        .SemanticBatchStatus;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactCoordinate;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactKind;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactOrphanCandidate;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactPathCoordinate;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .StoredSemanticArtifact;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.ClaimedWork;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.WorkPhase;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.WorkType;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .ContentField;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .RuleEvidence;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .Severity;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationAction;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationConstraint;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationReason;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationMetadata;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationPlanOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationSelection;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.pushquality.infrastructure
        .PostgresPushRetentionRepository;
import com.svedentsov.qa.pushquality.infrastructure
        .PostgresPushSemanticArtifactLifecycleRepository;
import com.svedentsov.qa.pushquality.infrastructure
        .PostgresPushSemanticCalibrationRegistryAdapter;
import com.svedentsov.qa.pushquality.infrastructure
        .PostgresPushSemanticExecutionApprovalAdapter;
import com.svedentsov.qa.pushquality.infrastructure
        .PostgresPushSemanticRepository;
import com.svedentsov.qa.pushquality.infrastructure
        .PostgresSemanticBudgetLedgerAdapter;
import com.svedentsov.qa.pushquality.infrastructure
        .PostgresPushSemanticStageAttemptAdapter;
import com.svedentsov.qa.pushquality.infrastructure
        .PushQualityMigrationTestSupport;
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
import reactor.test.StepVerifier;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PostgresPushSemanticRepositoryPostgresTest {

    private static final UUID PROJECT_ID = id("10000000", 1);
    private static final UUID PROFILE_ID = id("20000000", 1);
    private static final UUID RUN_ID = id("30000000", 1);
    private static final UUID LIFECYCLE_RUN_ID = id("30000000", 99);
    private static final UUID CONTENT_REVISION_ID = id("40000000", 1);
    private static final UUID ROW_ID = id("50000000", 1);
    private static final UUID ROW_EVALUATION_ID = id("60000000", 1);
    private static final UUID SOURCE_BATCH_ID = id("70000000", 1);
    private static final UUID VERIFY_BATCH_ID = id("70000000", 2);
    private static final UUID REMEDIATION_BATCH_ID = id("70000000", 3);
    private static final UUID SOURCE_ATTEMPT_ID = id("80000000", 1);
    private static final UUID VERIFY_ATTEMPT_ID = id("80000000", 2);
    private static final UUID REMEDIATION_ATTEMPT_ID = id("80000000", 3);
    private static final UUID SOURCE_RESULT_ID = id("90000000", 1);
    private static final UUID VERIFY_RESULT_ID = id("90000000", 2);
    private static final UUID REMEDIATION_RESULT_ID = id("90000000", 3);
    private static final UUID EXECUTION_ID = id("a0000000", 1);
    private static final UUID FINDING_ID = id("b0000000", 1);
    private static final UUID APPROVAL_ID = id("c0000000", 1);
    private static final UUID LIFECYCLE_BATCH_ID = id("d0000000", 1);
    private static final UUID LIFECYCLE_BATCH_ARTIFACT_ID =
            id("d1000000", 1);
    private static final UUID LIFECYCLE_RESULT_ID = id("d2000000", 1);
    private static final UUID LIFECYCLE_RESULT_ARTIFACT_ID =
            id("d3000000", 1);
    private static final UUID LIFECYCLE_ATTEMPT_ID = id("d4000000", 1);
    private static final UUID LIFECYCLE_CONTENT_REVISION_ID =
            id("e2000000", 1);
    private static final UUID LIFECYCLE_ROW_ID = id("e3000000", 1);
    private static final UUID LIFECYCLE_ROW_EVALUATION_ID =
            id("e4000000", 1);
    private static final UUID TTL_BATCH_ID = id("d5000000", 1);
    private static final UUID TTL_ARTIFACT_ID = id("d6000000", 1);
    private static final UUID RACING_ARTIFACT_ID = id("d7000000", 1);
    private static final UUID RACING_BATCH_ID = id("d8000000", 1);
    private static final UUID ORPHAN_ARTIFACT_ID = id("d9000000", 1);
    private static final UUID ORPHAN_BATCH_ID = id("da000000", 1);
    private static final Instant CREATED_AT =
            Instant.parse("2026-07-28T18:00:00Z");
    private static final Instant RETENTION_DEADLINE =
            Instant.parse("2030-07-28T18:00:00Z");
    private static final String CONFIG = "b".repeat(64);

    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("qa_push_semantic")
                    .withUsername("qa")
                    .withPassword("qa");

    private static PostgresPushSemanticRepository repository;
    private static PostgresPushSemanticArtifactLifecycleRepository lifecycle;
    private static PostgresPushRetentionRepository retention;
    private static PostgresPushSemanticExecutionApprovalAdapter
            approvalAdapter;
    private static PostgresPushSemanticStageAttemptAdapter attemptAdapter;
    private static PostgresPushSemanticCalibrationRegistryAdapter
            calibrationRegistryAdapter;

    @BeforeAll
    static void prepare() throws SQLException {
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
                    VALUES ('%s', 'Semantic repository', 'owner-1')
                    """.formatted(PROJECT_ID));
            createAuditBaseline(statement);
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
        PushQualityMigrationTestSupport.migrateAllPending(flyway);
        insertEvaluationFixture();
        insertLifecycleRunFixture();

        ConnectionFactory connectionFactory = ConnectionFactories.get(
                "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                        + POSTGRES.getPassword() + "@" + POSTGRES.getHost()
                        + ":" + POSTGRES.getMappedPort(5432) + "/"
                        + POSTGRES.getDatabaseName()
        );
        DatabaseClient database = DatabaseClient.create(connectionFactory);
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        R2dbcTransactionManager transactionManager =
                new R2dbcTransactionManager(connectionFactory);
        repository = new PostgresPushSemanticRepository(
                database,
                mapper,
                transactionManager
        );
        lifecycle = new PostgresPushSemanticArtifactLifecycleRepository(
                database,
                repository,
                transactionManager
        );
        retention = new PostgresPushRetentionRepository(
                database,
                transactionManager
        );
        approvalAdapter =
                new PostgresPushSemanticExecutionApprovalAdapter(database);
        attemptAdapter =
                new PostgresPushSemanticStageAttemptAdapter(database);
        calibrationRegistryAdapter =
                new PostgresPushSemanticCalibrationRegistryAdapter(
                        database,
                        mapper
                );
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @Test
    void durableBudgetSerializesRestartRetryAndLastUnitRaces()
            throws SQLException {
        UUID replayRowId = id("f1000000", 1);
        UUID replayContentId = id("f2000000", 1);
        UUID replayEvaluationId = id("f3000000", 1);
        UUID rowCallRowId = id("f1000000", 2);
        UUID rowCallContentId = id("f2000000", 2);
        UUID rowCallEvaluationId = id("f3000000", 2);
        UUID runCallSeedRowId = id("f1000000", 3);
        UUID runCallSeedContentId = id("f2000000", 3);
        UUID runCallSeedEvaluationId = id("f3000000", 3);
        UUID runCallEdgeRowId = id("f1000000", 4);
        UUID runCallEdgeContentId = id("f2000000", 4);
        UUID runCallEdgeEvaluationId = id("f3000000", 4);
        UUID runTokenSeedRowId = id("f1000000", 5);
        UUID runTokenSeedContentId = id("f2000000", 5);
        UUID runTokenSeedEvaluationId = id("f3000000", 5);
        UUID runTokenEdgeRowId = id("f1000000", 6);
        UUID runTokenEdgeContentId = id("f2000000", 6);
        UUID runTokenEdgeEvaluationId = id("f3000000", 6);

        insertBudgetEvaluationFixture(
                RUN_ID,
                replayRowId,
                replayContentId,
                replayEvaluationId,
                21
        );
        insertBudgetEvaluationFixture(
                RUN_ID,
                rowCallRowId,
                rowCallContentId,
                rowCallEvaluationId,
                22
        );
        insertBudgetEvaluationFixture(
                RUN_ID,
                runCallSeedRowId,
                runCallSeedContentId,
                runCallSeedEvaluationId,
                23
        );
        insertBudgetEvaluationFixture(
                RUN_ID,
                runCallEdgeRowId,
                runCallEdgeContentId,
                runCallEdgeEvaluationId,
                24
        );
        insertBudgetEvaluationFixture(
                LIFECYCLE_RUN_ID,
                runTokenSeedRowId,
                runTokenSeedContentId,
                runTokenSeedEvaluationId,
                25
        );
        insertBudgetEvaluationFixture(
                LIFECYCLE_RUN_ID,
                runTokenEdgeRowId,
                runTokenEdgeContentId,
                runTokenEdgeEvaluationId,
                26
        );

        UUID claimBatchId = id("fa000000", 1);
        UUID languageBatchId = id("fa000000", 2);
        UUID toneBatchId = id("fa000000", 3);
        UUID verifierBatchId = id("fa000000", 4);
        UUID remediationBatchId = id("fa000000", 8);
        UUID lifecycleClaimBatchId = id("fa000000", 5);
        UUID lifecycleLanguageBatchId = id("fa000000", 6);
        UUID lifecycleToneBatchId = id("fa000000", 7);
        insertBudgetBatchFixture(
                RUN_ID,
                claimBatchId,
                id("fb000000", 1),
                SemanticTaskType.CLAIM_EXTRACT
        );
        insertBudgetBatchFixture(
                RUN_ID,
                languageBatchId,
                id("fb000000", 2),
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE
        );
        insertBudgetBatchFixture(
                RUN_ID,
                toneBatchId,
                id("fb000000", 3),
                SemanticTaskType.TONE_SAFETY_CLASSIFY
        );
        insertBudgetBatchFixture(
                RUN_ID,
                verifierBatchId,
                id("fb000000", 4),
                SemanticTaskType.FINDING_VERIFY
        );
        insertBudgetBatchFixture(
                RUN_ID,
                remediationBatchId,
                id("fb000000", 8),
                SemanticTaskType.REMEDIATION_PLAN
        );
        insertBudgetBatchFixture(
                LIFECYCLE_RUN_ID,
                lifecycleClaimBatchId,
                id("fb000000", 5),
                SemanticTaskType.CLAIM_EXTRACT
        );
        insertBudgetBatchFixture(
                LIFECYCLE_RUN_ID,
                lifecycleLanguageBatchId,
                id("fb000000", 6),
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE
        );
        insertBudgetBatchFixture(
                LIFECYCLE_RUN_ID,
                lifecycleToneBatchId,
                id("fb000000", 7),
                SemanticTaskType.TONE_SAFETY_CLASSIFY
        );

        PostgresSemanticBudgetLedgerAdapter workerOne = budgetLedger();
        PushSemanticStageAttempt first = queueBudgetAttempt(
                claimBatchId,
                replayEvaluationId,
                SemanticTaskType.CLAIM_EXTRACT,
                null,
                1,
                1
        );
        SemanticBudgetLedgerPort.ReservationCommand firstCommand =
                budgetCommand(RUN_ID, first, 80, 40);
        SemanticBudgetLedgerPort.ReservationDecision firstDecision =
                workerOne.reserve(firstCommand).block(Duration.ofSeconds(10));
        assertThat(firstDecision).isNotNull();
        assertThat(firstDecision.accepted()).isTrue();
        assertThat(firstDecision.replay()).isFalse();

        // A new adapter represents a restarted/checkpoint-resumed worker.
        PostgresSemanticBudgetLedgerAdapter workerTwo = budgetLedger();
        SemanticBudgetLedgerPort.ReservationDecision replayDecision =
                workerTwo.reserve(firstCommand).block(Duration.ofSeconds(10));
        assertThat(replayDecision).isNotNull();
        assertThat(replayDecision.accepted()).isTrue();
        assertThat(replayDecision.replay()).isTrue();

        PushSemanticStageAttempt retry = queueBudgetAttempt(
                claimBatchId,
                replayEvaluationId,
                SemanticTaskType.CLAIM_EXTRACT,
                null,
                2,
                1
        );
        assertThat(retry.attemptId()).isNotEqualTo(first.attemptId());
        assertThat(workerTwo.reserve(
                budgetCommand(RUN_ID, retry, 80, 40)
        ).block(Duration.ofSeconds(10))).satisfies(decision -> {
            assertThat(decision).isNotNull();
            assertThat(decision.accepted()).isTrue();
            assertThat(decision.replay()).isFalse();
        });
        assertThat(workerOne.snapshot(
                PROJECT_ID,
                RUN_ID,
                replayEvaluationId
        ).block(Duration.ofSeconds(10))).satisfies(snapshot -> {
            assertThat(snapshot).isNotNull();
            assertThat(snapshot.rowReservedCalls()).isEqualTo(2);
            assertThat(snapshot.rowReservedTokens()).isEqualTo(240);
        });

        SemanticBudgetLedgerPort.UsageWriteResult usage =
                workerOne.recordUsage(
                        new SemanticBudgetLedgerPort.UsageTelemetry(
                                first.attemptId(),
                                90,
                                10
                        )
                ).block(Duration.ofSeconds(10));
        assertThat(usage).isNotNull();
        assertThat(usage.replay()).isFalse();
        assertThat(workerTwo.recordUsage(
                new SemanticBudgetLedgerPort.UsageTelemetry(
                        first.attemptId(),
                        90,
                        10
                )
        ).block(Duration.ofSeconds(10))).satisfies(replayedUsage -> {
            assertThat(replayedUsage).isNotNull();
            assertThat(replayedUsage.replay()).isTrue();
            assertThat(replayedUsage.recordedAt())
                    .isEqualTo(usage.recordedAt());
        });
        StepVerifier.create(workerTwo.recordUsage(
                        new SemanticBudgetLedgerPort.UsageTelemetry(
                                first.attemptId(),
                                91,
                                10
                        )
                ))
                .expectErrorMatches(error -> error.getMessage() != null
                        && error.getMessage().contains(
                        "semantic usage idempotency mismatch"
                ))
                .verify();

        PushSemanticStageAttempt rowTokenFiller = queueBudgetAttempt(
                languageBatchId,
                replayEvaluationId,
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                null,
                1,
                2
        );
        assertThat(workerOne.reserve(budgetCommand(
                RUN_ID,
                rowTokenFiller,
                31_757,
                1
        )).block(Duration.ofSeconds(10))).satisfies(decision -> {
            assertThat(decision).isNotNull();
            assertThat(decision.accepted()).isTrue();
        });
        PushSemanticStageAttempt rowTokenEdgeOne = queueBudgetAttempt(
                verifierBatchId,
                replayEvaluationId,
                SemanticTaskType.FINDING_VERIFY,
                "row-token-edge-a",
                1,
                3
        );
        PushSemanticStageAttempt rowTokenEdgeTwo = queueBudgetAttempt(
                verifierBatchId,
                replayEvaluationId,
                SemanticTaskType.FINDING_VERIFY,
                "row-token-edge-b",
                1,
                4
        );
        assertSingleBudgetWinner(
                raceReservations(
                        workerOne,
                        budgetCommand(RUN_ID, rowTokenEdgeOne, 1, 1),
                        workerTwo,
                        budgetCommand(RUN_ID, rowTokenEdgeTwo, 1, 1)
                ),
                SemanticBudgetLedgerPort.BudgetRejection
                        .ROW_TOKEN_BUDGET_EXHAUSTED
        );
        assertThat(workerOne.snapshot(
                PROJECT_ID,
                RUN_ID,
                replayEvaluationId
        ).block(Duration.ofSeconds(10))).satisfies(snapshot -> {
            assertThat(snapshot).isNotNull();
            assertThat(snapshot.rowReservedCalls()).isEqualTo(4);
            assertThat(snapshot.rowReservedTokens()).isEqualTo(32_000);
            assertThat(snapshot.rowActualInputTokens()).isEqualTo(90);
            assertThat(snapshot.rowActualOutputTokens()).isEqualTo(10);
            assertThat(snapshot.rowTelemetryAttempts()).isEqualTo(1);
        });

        seedBudgetReservations(
                RUN_ID,
                rowCallEvaluationId,
                verifierBatchId,
                SemanticTaskType.FINDING_VERIFY,
                6,
                "ref07-row-call"
        );
        seedBudgetReservations(
                RUN_ID,
                rowCallEvaluationId,
                remediationBatchId,
                SemanticTaskType.REMEDIATION_PLAN,
                6,
                "ref07-row-call-remediation"
        );
        seedNonCandidateRetryPair(
                workerOne,
                RUN_ID,
                rowCallEvaluationId,
                claimBatchId,
                SemanticTaskType.CLAIM_EXTRACT,
                13
        );
        seedNonCandidateRetryPair(
                workerOne,
                RUN_ID,
                rowCallEvaluationId,
                languageBatchId,
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                14
        );
        seedNonCandidateRetryPair(
                workerOne,
                RUN_ID,
                rowCallEvaluationId,
                toneBatchId,
                SemanticTaskType.TONE_SAFETY_CLASSIFY,
                15
        );
        PushSemanticStageAttempt rowCallEdgeOne = queueBudgetAttempt(
                verifierBatchId,
                rowCallEvaluationId,
                SemanticTaskType.FINDING_VERIFY,
                "row-call-edge-a",
                1,
                5
        );
        PushSemanticStageAttempt rowCallEdgeTwo = queueBudgetAttempt(
                verifierBatchId,
                rowCallEvaluationId,
                SemanticTaskType.FINDING_VERIFY,
                "row-call-edge-b",
                1,
                6
        );
        assertSingleBudgetWinner(
                raceReservations(
                        workerOne,
                        budgetCommand(RUN_ID, rowCallEdgeOne, 1, 1),
                        workerTwo,
                        budgetCommand(RUN_ID, rowCallEdgeTwo, 1, 1)
                ),
                SemanticBudgetLedgerPort.BudgetRejection
                        .ROW_CALL_BUDGET_EXHAUSTED
        );
        assertThat(workerOne.snapshot(
                PROJECT_ID,
                RUN_ID,
                rowCallEvaluationId
        ).block(Duration.ofSeconds(10))).satisfies(snapshot -> {
            assertThat(snapshot).isNotNull();
            assertThat(snapshot.rowReservedCalls()).isEqualTo(19);
            assertThat(snapshot.rowReservedTokens()).isEqualTo(38);
        });

        SemanticBudgetLedgerPort.BudgetSnapshot beforeRunCallEdge =
                workerOne.snapshot(
                        PROJECT_ID,
                        RUN_ID,
                        runCallSeedEvaluationId
                ).block(Duration.ofSeconds(10));
        assertThat(beforeRunCallEdge).isNotNull();
        seedBudgetReservations(
                RUN_ID,
                runCallSeedEvaluationId,
                verifierBatchId,
                SemanticTaskType.FINDING_VERIFY,
                SemanticBudgetLedgerPort.MAX_CALLS_PER_RUN - 1
                        - beforeRunCallEdge.runReservedCalls(),
                "ref07-run-call"
        );
        PushSemanticStageAttempt runCallEdgeOne = queueBudgetAttempt(
                languageBatchId,
                runCallEdgeEvaluationId,
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                null,
                1,
                7
        );
        PushSemanticStageAttempt runCallEdgeTwo = queueBudgetAttempt(
                toneBatchId,
                runCallEdgeEvaluationId,
                SemanticTaskType.TONE_SAFETY_CLASSIFY,
                null,
                1,
                8
        );
        assertSingleBudgetWinner(
                raceReservations(
                        workerOne,
                        budgetCommand(RUN_ID, runCallEdgeOne, 1, 1),
                        workerTwo,
                        budgetCommand(RUN_ID, runCallEdgeTwo, 1, 1)
                ),
                SemanticBudgetLedgerPort.BudgetRejection
                        .RUN_CALL_BUDGET_EXHAUSTED
        );
        assertThat(workerOne.snapshot(
                PROJECT_ID,
                RUN_ID,
                runCallEdgeEvaluationId
        ).block(Duration.ofSeconds(10))).satisfies(snapshot -> {
            assertThat(snapshot).isNotNull();
            assertThat(snapshot.runReservedCalls()).isEqualTo(2_000);
        });

        PushSemanticStageAttempt runTokenStart = queueBudgetAttempt(
                lifecycleClaimBatchId,
                runTokenSeedEvaluationId,
                SemanticTaskType.CLAIM_EXTRACT,
                null,
                1,
                9
        );
        assertThat(workerOne.reserve(budgetCommand(
                LIFECYCLE_RUN_ID,
                runTokenStart,
                1,
                1
        )).block(Duration.ofSeconds(10))).satisfies(decision -> {
            assertThat(decision).isNotNull();
            assertThat(decision.accepted()).isTrue();
        });
        PushSemanticStageAttempt runTokenSeed = queueBudgetAttempt(
                lifecycleLanguageBatchId,
                runTokenSeedEvaluationId,
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                null,
                1,
                10
        );
        // Compactly seed the aggregate that production reaches across many
        // rows; production writers have no direct INSERT privilege here.
        insertBudgetReservation(budgetCommand(
                LIFECYCLE_RUN_ID,
                runTokenSeed,
                4_999_995,
                1
        ));
        PushSemanticStageAttempt runTokenEdgeOne = queueBudgetAttempt(
                lifecycleLanguageBatchId,
                runTokenEdgeEvaluationId,
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                null,
                1,
                11
        );
        PushSemanticStageAttempt runTokenEdgeTwo = queueBudgetAttempt(
                lifecycleToneBatchId,
                runTokenEdgeEvaluationId,
                SemanticTaskType.TONE_SAFETY_CLASSIFY,
                null,
                1,
                12
        );
        assertSingleBudgetWinner(
                raceReservations(
                        workerOne,
                        budgetCommand(
                                LIFECYCLE_RUN_ID,
                                runTokenEdgeOne,
                                1,
                                1
                        ),
                        workerTwo,
                        budgetCommand(
                                LIFECYCLE_RUN_ID,
                                runTokenEdgeTwo,
                                1,
                                1
                        )
                ),
                SemanticBudgetLedgerPort.BudgetRejection
                        .RUN_TOKEN_BUDGET_EXHAUSTED
        );
        assertThat(workerTwo.snapshot(
                PROJECT_ID,
                LIFECYCLE_RUN_ID,
                runTokenEdgeEvaluationId
        ).block(Duration.ofSeconds(10))).satisfies(snapshot -> {
            assertThat(snapshot).isNotNull();
            assertThat(snapshot.runReservedCalls()).isEqualTo(3);
            assertThat(snapshot.runReservedTokens()).isEqualTo(5_000_000);
        });
    }

    @Test
    void persistsAttemptIdentityAndCompareAndSetTransitions()
            throws SQLException {
        UUID batchId = id("e0000000", 1);
        insertAttemptBatchFixture(batchId, id("e1000000", 1));
        UUID executionId = id("d1000000", 1);
        PushSemanticStageAttempt queued =
                PushSemanticStageAttempt.queued(
                        batchId,
                        executionId,
                        ROW_EVALUATION_ID,
                        SemanticTaskType.CLAIM_EXTRACT,
                        null,
                        1,
                        "4".repeat(64),
                        versions("claim-extract-v1"),
                        "5".repeat(64),
                        CREATED_AT.plusSeconds(100)
                );

        var first = attemptAdapter.putQueuedIfAbsent(queued).block();
        var replay = attemptAdapter.putQueuedIfAbsent(queued).block();
        PushSemanticStageAttempt running = queued.start(
                CREATED_AT.plusSeconds(101)
        );
        assertThat(attemptAdapter.markRunning(running).block())
                .isEqualTo(running);
        PushSemanticStageAttempt terminal = running.complete(
                PushSemanticStageAttempt.AttemptStatus
                        .RETRYABLE_FAILURE,
                null,
                PushSemanticStageAttempt.FailureReason.TIMEOUT,
                100,
                0,
                CREATED_AT.plusSeconds(103)
        );
        assertThat(attemptAdapter.finish(terminal).block())
                .isEqualTo(terminal);

        assertThat(first.replay()).isFalse();
        assertThat(replay.replay()).isTrue();
        assertThat(attemptAdapter.find(queued.attemptId()).block())
                .isEqualTo(terminal);
        StepVerifier.create(attemptAdapter.markRunning(running))
                .expectErrorMessage(
                        "semantic attempt compare-and-set failed"
                )
                .verify();
    }

    @Test
    void persistsFreshRetryAsDistinctSecondExecution()
            throws SQLException {
        UUID batchId = id("e0000000", 3);
        insertAttemptBatchFixture(batchId, id("e1000000", 3));
        UUID firstExecutionId = id("d1000000", 3);
        PushSemanticBatchVersions versions =
                versions("claim-extract-retry-v1");
        PushSemanticStageAttempt first = new PushSemanticStageAttempt(
                firstExecutionId,
                batchId,
                firstExecutionId,
                ROW_EVALUATION_ID,
                SemanticTaskType.CLAIM_EXTRACT,
                null,
                1,
                PushSemanticStageAttempt.AttemptStatus.QUEUED,
                "8".repeat(64),
                versions.promptVersion(),
                versions.rubricVersion(),
                versions.outputSchemaVersion(),
                versions.calibrationProfileVersion(),
                "9".repeat(64),
                null,
                null,
                0,
                0,
                0,
                CREATED_AT.plusSeconds(120),
                null
        );
        attemptAdapter.putQueuedIfAbsent(first).block();
        PushSemanticStageAttempt running = first.start(
                CREATED_AT.plusSeconds(121)
        );
        attemptAdapter.markRunning(running).block();
        PushSemanticStageAttempt failed = running.complete(
                PushSemanticStageAttempt.AttemptStatus.RETRYABLE_FAILURE,
                null,
                PushSemanticStageAttempt.FailureReason
                        .SCHEMA_OUTPUT_INVALID,
                100,
                20,
                CREATED_AT.plusSeconds(122)
        );
        attemptAdapter.finish(failed).block();

        UUID retryExecutionId = id("d1000000", 4);
        PushSemanticStageAttempt retry = new PushSemanticStageAttempt(
                retryExecutionId,
                batchId,
                retryExecutionId,
                ROW_EVALUATION_ID,
                SemanticTaskType.CLAIM_EXTRACT,
                null,
                2,
                PushSemanticStageAttempt.AttemptStatus.QUEUED,
                "8".repeat(64),
                versions.promptVersion(),
                versions.rubricVersion(),
                versions.outputSchemaVersion(),
                versions.calibrationProfileVersion(),
                "9".repeat(64),
                null,
                null,
                0,
                0,
                0,
                CREATED_AT.plusSeconds(123),
                null
        );

        var storedRetry =
                attemptAdapter.putQueuedIfAbsent(retry).block();

        assertThat(storedRetry).isNotNull();
        assertThat(storedRetry.replay()).isFalse();
        assertThat(storedRetry.attempt().attemptNumber()).isEqualTo(2);
        assertThat(storedRetry.attempt().attemptId())
                .isEqualTo(retryExecutionId);
        assertThat(attemptAdapter.find(firstExecutionId).block())
                .isEqualTo(failed);
        assertThat(attemptAdapter.find(retryExecutionId).block())
                .isEqualTo(retry);
    }

    @Test
    void normalizesNanosecondAttemptTimestampsToPostgresPrecision()
            throws SQLException {
        UUID batchId = id("e0000000", 2);
        insertAttemptBatchFixture(batchId, id("e1000000", 2));
        UUID executionId = id("d1000000", 2);
        Instant queuedAt = CREATED_AT.plusSeconds(110)
                .plusNanos(123_456_789);
        Instant runningAt = CREATED_AT.plusSeconds(111)
                .plusNanos(987_654_321);
        Instant completedAt = CREATED_AT.plusSeconds(113)
                .plusNanos(234_567_891);
        PushSemanticStageAttempt queued =
                PushSemanticStageAttempt.queued(
                        batchId,
                        executionId,
                        ROW_EVALUATION_ID,
                        SemanticTaskType.CLAIM_EXTRACT,
                        null,
                        1,
                        "6".repeat(64),
                        versions("claim-extract-v2"),
                        "7".repeat(64),
                        queuedAt
                );

        attemptAdapter.putQueuedIfAbsent(queued).block();
        PushSemanticStageAttempt running = queued.start(runningAt);
        PushSemanticStageAttempt storedRunning =
                attemptAdapter.markRunning(running).block();
        PushSemanticStageAttempt terminal = running.complete(
                PushSemanticStageAttempt.AttemptStatus.RETRYABLE_FAILURE,
                null,
                PushSemanticStageAttempt.FailureReason.TIMEOUT,
                100,
                0,
                completedAt
        );
        PushSemanticStageAttempt storedTerminal =
                attemptAdapter.finish(terminal).block();

        assertThat(storedRunning.status())
                .isEqualTo(PushSemanticStageAttempt.AttemptStatus.RUNNING);
        assertThat(storedRunning.startedAt())
                .isEqualTo(runningAt.truncatedTo(ChronoUnit.MICROS));
        assertThat(storedTerminal.status())
                .isEqualTo(
                        PushSemanticStageAttempt.AttemptStatus
                                .RETRYABLE_FAILURE
                );
        assertThat(storedTerminal.completedAt())
                .isEqualTo(completedAt.truncatedTo(ChronoUnit.MICROS));
    }

    @Test
    void persistsAndReplaysExactCalibrationReport() {
        PushSemanticCalibrationCorpus corpus =
                new PushSemanticCalibrationCorpusGenerator(
                        new PushSemanticCalibrationOracle()
                ).generate();
        List<PushSemanticCalibrationHarness.CalibrationObservation>
                observations = corpus.heldOut().stream()
                .flatMap(calibrationCase ->
                        java.util.stream.IntStream.rangeClosed(1, 3)
                                .mapToObj(repeat -> {
                                    var expected =
                                            calibrationCase.expected();
                                    return new PushSemanticCalibrationHarness
                                            .CalibrationObservation(
                                            calibrationCase.caseId(),
                                            repeat,
                                            true,
                                            null,
                                            false,
                                            expected.status(),
                                            expected.claimTypes(),
                                            expected.languageRules(),
                                            expected.toneCategories(),
                                            expected.primaryEvidence(),
                                            expected.verificationDecision(),
                                            expected.remediationAction(),
                                            expected.remediationStatus(),
                                            expected.primaryEvidence() == null
                                                    ? List.of()
                                                    : List.of(expected
                                                    .primaryEvidence()
                                                    .field()),
                                            false,
                                            false,
                                            false,
                                            false,
                                            false,
                                            false,
                                            false,
                                            100,
                                            20,
                                            50
                                    );
                                }))
                .toList();
        var profile = new PushSemanticCalibrationHarness
                .CalibrationProfileKey(
                "gpt-oss-20b-ru-v1",
                "8".repeat(64),
                "ru-RU",
                SemanticTaskType.FINDING_VERIFY,
                "finding-verify-rubric-v1",
                "push-semantic-output-taxonomy-v1"
        );
        var report = new PushSemanticCalibrationHarness().evaluate(
                corpus,
                profile,
                observations,
                CREATED_AT
        );
        var stored = new PushSemanticCalibrationRegistryPort
                .StoredCalibrationReport(
                report,
                CREATED_AT.plusSeconds(90L * 24L * 60L * 60L)
        );

        assertThat(calibrationRegistryAdapter
                .putIfAbsent(stored).block()).isEqualTo(stored);
        assertThat(calibrationRegistryAdapter
                .putIfAbsent(stored).block()).isEqualTo(stored);
        assertThat(calibrationRegistryAdapter
                .findLatest(profile).block()).isEqualTo(stored);
        assertThat(calibrationRegistryAdapter.findLatest(
                new PushSemanticCalibrationHarness.CalibrationProfileKey(
                        profile.profileVersion(),
                        "9".repeat(64),
                        profile.locale(),
                        profile.taskType(),
                        profile.rubricVersion(),
                        profile.taxonomyVersion()
                )
        ).block()).isNull();
    }

    @Test
    void semanticArtifactsUseDurableReservationCompensationAndRetention()
            throws SQLException {
        PersistedSemanticBatch batch = lifecycleBatch();
        SemanticArtifactCoordinate batchCoordinate =
                new SemanticArtifactCoordinate(
                        PROJECT_ID,
                        LIFECYCLE_RUN_ID,
                        LIFECYCLE_BATCH_ID,
                        SemanticTaskType.CLAIM_EXTRACT,
                        SemanticArtifactKind.BATCH_INPUT,
                        LIFECYCLE_BATCH_ARTIFACT_ID,
                        null,
                        RETENTION_DEADLINE
                );
        var batchReservation = lifecycle.reserve(
                batchCoordinate,
                LIFECYCLE_BATCH_ID,
                Duration.ofSeconds(30)
        ).block();

        assertThat(batchReservation.replay()).isFalse();
        assertThat(lifecycle.commitBatch(
                batchReservation,
                batch
        ).block().replay()).isFalse();
        assertThat(lifecycle.claimCompensation(
                batchReservation,
                Optional.of(batch.artifact())
        ).block()).as("lost response must not delete committed artifact")
                .isNull();
        assertThat(lifecycle.reserve(
                batchCoordinate,
                LIFECYCLE_BATCH_ID,
                Duration.ofSeconds(30)
        ).block().replay()).isTrue();

        insertStageAttempt(
                LIFECYCLE_ATTEMPT_ID,
                LIFECYCLE_BATCH_ID,
                LIFECYCLE_ROW_EVALUATION_ID,
                SemanticTaskType.CLAIM_EXTRACT,
                null,
                "claim-extract-v1",
                "7".repeat(64)
        );
        PersistedSemanticStageResult result = lifecycleResult();
        SemanticArtifactCoordinate resultCoordinate =
                new SemanticArtifactCoordinate(
                        PROJECT_ID,
                        LIFECYCLE_RUN_ID,
                        LIFECYCLE_BATCH_ID,
                        SemanticTaskType.CLAIM_EXTRACT,
                        SemanticArtifactKind.STAGE_RESULT,
                        LIFECYCLE_RESULT_ARTIFACT_ID,
                        LIFECYCLE_ATTEMPT_ID,
                        RETENTION_DEADLINE
                );
        var resultReservation = lifecycle.reserve(
                resultCoordinate,
                LIFECYCLE_RESULT_ID,
                Duration.ofSeconds(30)
        ).block();
        assertThat(lifecycle.commitStageResult(
                resultReservation,
                result
        ).block().replay()).isFalse();

        insertExpiredSemanticBatchFixture();
        var ttlWork = retention.syncDueWork(Instant.now(), 10).block();
        assertThat(ttlWork.semanticBatchInputs()).isOne();
        assertThat(ttlWork.semanticStageResults()).isZero();
        List<ClaimedWork> ttlClaimed = retention.claimBatch(
                "semantic-ttl-test",
                Instant.now(),
                Duration.ofMinutes(1),
                10
        ).block();
        assertThat(ttlClaimed).singleElement()
                .extracting(ClaimedWork::resourceId)
                .isEqualTo(TTL_ARTIFACT_ID);
        completeClaimedSemanticWork(ttlClaimed.getFirst());

        var orphanScan = lifecycle.claimOrphanScan(
                "semantic-orphan-race-test",
                Duration.ofMinutes(1)
        ).block();
        SemanticArtifactPathCoordinate racingPath =
                new SemanticArtifactPathCoordinate(
                        PROJECT_ID,
                        LIFECYCLE_RUN_ID,
                        SemanticArtifactKind.BATCH_INPUT,
                        RACING_ARTIFACT_ID
                );
        SemanticArtifactOrphanCandidate racingCandidate =
                new SemanticArtifactOrphanCandidate(
                        racingPath,
                        CREATED_AT
                );
        SemanticArtifactCoordinate racingCoordinate =
                new SemanticArtifactCoordinate(
                        PROJECT_ID,
                        LIFECYCLE_RUN_ID,
                        RACING_BATCH_ID,
                        SemanticTaskType.CLAIM_EXTRACT,
                        SemanticArtifactKind.BATCH_INPUT,
                        RACING_ARTIFACT_ID,
                        null,
                        RETENTION_DEADLINE
                );
        var racingReservation = lifecycle.reserve(
                racingCoordinate,
                RACING_BATCH_ID,
                Duration.ofSeconds(30)
        ).block();
        assertThat(lifecycle.fenceOrphan(
                orphanScan,
                racingCandidate
        ).block()).as("a concurrent reservation defeats a stale scan")
                .isNull();
        var racingCompensation = lifecycle.claimCompensation(
                racingReservation,
                Optional.empty()
        ).block();
        assertThat(lifecycle.completeDeleteClaim(
                racingCompensation
        ).block()).isTrue();

        SemanticArtifactPathCoordinate orphanPath =
                new SemanticArtifactPathCoordinate(
                        PROJECT_ID,
                        LIFECYCLE_RUN_ID,
                        SemanticArtifactKind.BATCH_INPUT,
                        ORPHAN_ARTIFACT_ID
                );
        SemanticArtifactOrphanCandidate orphanCandidate =
                new SemanticArtifactOrphanCandidate(
                        orphanPath,
                        CREATED_AT
                );
        var orphanDeleteClaim = lifecycle.fenceOrphan(
                orphanScan,
                orphanCandidate
        ).block();
        assertThat(orphanDeleteClaim).isNotNull();
        StepVerifier.create(lifecycle.reserve(
                        new SemanticArtifactCoordinate(
                                PROJECT_ID,
                                LIFECYCLE_RUN_ID,
                                ORPHAN_BATCH_ID,
                                SemanticTaskType.CLAIM_EXTRACT,
                                SemanticArtifactKind.BATCH_INPUT,
                                ORPHAN_ARTIFACT_ID,
                                null,
                                RETENTION_DEADLINE
                        ),
                        ORPHAN_BATCH_ID,
                        Duration.ofSeconds(30)
                ))
                .expectErrorMessage(
                        "semantic artifact reservation binding mismatch"
                )
                .verify();
        assertThat(lifecycle.completeDeleteClaim(
                orphanDeleteClaim
        ).block()).isTrue();
        assertThat(lifecycle.checkpointOrphanScan(
                orphanScan,
                orphanCandidate.cursor()
        ).block()).isTrue();

        UUID crashedArtifactId = id("db000000", 1);
        UUID crashedBatchId = id("dc000000", 1);
        SemanticArtifactCoordinate crashedCoordinate =
                new SemanticArtifactCoordinate(
                        PROJECT_ID,
                        LIFECYCLE_RUN_ID,
                        crashedBatchId,
                        SemanticTaskType.CLAIM_EXTRACT,
                        SemanticArtifactKind.BATCH_INPUT,
                        crashedArtifactId,
                        null,
                        RETENTION_DEADLINE
                );
        var crashedReservation = lifecycle.reserve(
                crashedCoordinate,
                crashedBatchId,
                Duration.ofSeconds(30)
        ).block();
        var compensation = lifecycle.claimCompensation(
                crashedReservation,
                Optional.empty()
        ).block();
        assertThat(compensation).isNotNull();
        assertThat(lifecycle.completeDeleteClaim(compensation).block())
                .isTrue();
        StepVerifier.create(lifecycle.commitBatch(
                        crashedReservation,
                        lifecycleBatch(
                                crashedBatchId,
                                crashedArtifactId
                        )
                ))
                .expectErrorMessage(
                        "semantic artifact publication fence was lost"
                )
                .verify();

        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    UPDATE push_evaluation_runs
                       SET deleted_at = clock_timestamp(),
                           deleted_by = 'retention-test'
                     WHERE id = '%s' AND project_id = '%s'
                    """.formatted(LIFECYCLE_RUN_ID, PROJECT_ID));
        }
        assertThat(repository.findBatch(
                PROJECT_ID,
                LIFECYCLE_BATCH_ID
        ).block().status()).isEqualTo(SemanticBatchStatus.EXPIRED);

        var synchronizedWork = retention.syncDueWork(
                Instant.now(),
                10
        ).block();
        assertThat(synchronizedWork.semanticBatchInputs()).isOne();
        assertThat(synchronizedWork.semanticStageResults()).isOne();
        List<ClaimedWork> claimed = retention.claimBatch(
                "semantic-retention-test",
                Instant.now(),
                Duration.ofMinutes(1),
                10
        ).block();
        assertThat(claimed).extracting(ClaimedWork::workType)
                .containsExactlyInAnyOrder(
                        WorkType.SEMANTIC_BATCH_INPUT,
                        WorkType.SEMANTIC_STAGE_RESULT
                );
        for (ClaimedWork work : claimed) {
            completeClaimedSemanticWork(work);
        }
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(count(statement, """
                    SELECT count(*)
                      FROM push_semantic_artifact_manifests
                     WHERE run_id = '%s'
                       AND lifecycle_status = 'DELETED'
                    """.formatted(LIFECYCLE_RUN_ID))).isEqualTo(6);
        }
    }

    @Test
    void persistsPrivateBatchesTypedResultsAndBackendFindingExactlyOnce()
            throws SQLException {
        PersistedSemanticBatch sourceBatch = batch(
                SOURCE_BATCH_ID,
                SemanticTaskType.CLAIM_EXTRACT,
                null,
                "claim-extract-v1",
                1
        );
        PersistedSemanticBatch verifyBatch = batch(
                VERIFY_BATCH_ID,
                SemanticTaskType.FINDING_VERIFY,
                "candidate-1",
                "finding-verify-v1",
                2
        );
        PersistedSemanticBatch remediationBatch = batch(
                REMEDIATION_BATCH_ID,
                SemanticTaskType.REMEDIATION_PLAN,
                "candidate-1",
                "remediation-plan-v1",
                3
        );

        assertThat(repository.putBatchIfAbsent(sourceBatch).block().replay())
                .isFalse();
        assertThat(repository.putBatchIfAbsent(sourceBatch).block().replay())
                .isTrue();
        assertThat(repository.putBatchIfAbsent(verifyBatch).block().replay())
                .isFalse();
        assertThat(repository.putBatchIfAbsent(
                remediationBatch
        ).block().replay()).isFalse();
        PushSemanticBatchAccess sourceAccess = access(sourceBatch);
        approvalAdapter.requireActive(
                APPROVAL_ID,
                sourceAccess
        ).block();
        StepVerifier.create(approvalAdapter.requireActive(
                        id("c0000000", 99),
                        sourceAccess
                ))
                .expectErrorMessage(
                        "semantic execution approval binding is invalid"
                )
                .verify();

        insertStageAttempt(
                SOURCE_ATTEMPT_ID,
                SOURCE_BATCH_ID,
                ROW_EVALUATION_ID,
                SemanticTaskType.CLAIM_EXTRACT,
                null,
                "claim-extract-v1",
                "c".repeat(64)
        );
        insertStageAttempt(
                VERIFY_ATTEMPT_ID,
                VERIFY_BATCH_ID,
                ROW_EVALUATION_ID,
                SemanticTaskType.FINDING_VERIFY,
                "candidate-1",
                "finding-verify-v1",
                "d".repeat(64)
        );
        insertStageAttempt(
                REMEDIATION_ATTEMPT_ID,
                REMEDIATION_BATCH_ID,
                ROW_EVALUATION_ID,
                SemanticTaskType.REMEDIATION_PLAN,
                "candidate-1",
                "remediation-plan-v1",
                "e".repeat(64)
        );

        PersistedSemanticStageResult sourceResult = result(
                SOURCE_RESULT_ID,
                SOURCE_BATCH_ID,
                SOURCE_ATTEMPT_ID,
                SemanticTaskType.CLAIM_EXTRACT,
                "claim-extract-v1",
                1
        );
        PersistedSemanticStageResult verifyResult = result(
                VERIFY_RESULT_ID,
                VERIFY_BATCH_ID,
                VERIFY_ATTEMPT_ID,
                SemanticTaskType.FINDING_VERIFY,
                "finding-verify-v1",
                2
        );
        PersistedSemanticStageResult remediationResult = result(
                REMEDIATION_RESULT_ID,
                REMEDIATION_BATCH_ID,
                REMEDIATION_ATTEMPT_ID,
                SemanticTaskType.REMEDIATION_PLAN,
                "remediation-plan-v1",
                3
        );
        assertThat(repository.putStageResultIfAbsent(
                sourceResult
        ).block().replay()).isFalse();
        assertThat(repository.putStageResultIfAbsent(
                sourceResult
        ).block().replay()).isTrue();
        assertThat(repository.putStageResultIfAbsent(
                verifyResult
        ).block().replay()).isFalse();
        assertThat(repository.putStageResultIfAbsent(
                remediationResult
        ).block().replay()).isFalse();

        ReducerAcceptedSemanticFindingWrite finding = finding();
        PushSemanticFindingPort.SemanticFindingWriteResult first =
                repository.putIfAbsent(finding).block();
        PushSemanticFindingPort.SemanticFindingWriteResult replay =
                repository.putIfAbsent(finding).block();

        assertThat(first.replay()).isFalse();
        assertThat(replay.replay()).isTrue();
        assertThat(first.findingFingerprint())
                .isEqualTo(finding.findingFingerprint());
        assertThat(repository.findBatch(
                PROJECT_ID,
                SOURCE_BATCH_ID
        ).block()).isEqualTo(sourceBatch);
        assertThat(repository.findStageResult(
                PROJECT_ID,
                VERIFY_RESULT_ID
        ).block()).isEqualTo(verifyResult);
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(count(statement, """
                    SELECT count(*)
                      FROM push_evaluation_findings
                     WHERE id = '%s' AND source = 'SEMANTIC'
                    """.formatted(FINDING_ID))).isOne();
            assertThat(count(statement, """
                    SELECT count(*)
                      FROM push_semantic_finding_lineage
                     WHERE finding_id = '%s'
                       AND source_semantic_batch_id = '%s'
                       AND verification_semantic_batch_id = '%s'
                       AND remediation_semantic_batch_id = '%s'
                    """.formatted(
                    FINDING_ID,
                    SOURCE_BATCH_ID,
                    VERIFY_BATCH_ID,
                    REMEDIATION_BATCH_ID
            ))).isOne();
            statement.executeUpdate("""
                    UPDATE push_semantic_execution_approvals
                       SET status = 'REVOKED',
                           revoked_at = clock_timestamp(),
                           revocation_reason = 'TEST_REVOKED'
                     WHERE id = '%s'
                    """.formatted(APPROVAL_ID));
        }
        StepVerifier.create(approvalAdapter.requireActive(
                        APPROVAL_ID,
                        sourceAccess
                ))
                .expectErrorMessage(
                        "semantic execution approval binding is invalid"
                )
                .verify();
    }

    private static PersistedSemanticBatch lifecycleBatch() {
        return lifecycleBatch(
                LIFECYCLE_BATCH_ID,
                LIFECYCLE_BATCH_ARTIFACT_ID
        );
    }

    private static PersistedSemanticBatch lifecycleBatch(
            UUID batchId,
            UUID artifactId
    ) {
        PushSemanticBatchVersions versions = versions("claim-extract-v1");
        List<ExpectedReference> references = List.of(new ExpectedReference(
                "item-lifecycle",
                "a".repeat(64),
                null
        ));
        PushSemanticBatchAccess access = new PushSemanticBatchAccess(
                PROJECT_ID,
                LIFECYCLE_RUN_ID,
                EvaluationSubjectType.BATCH_RUN,
                LIFECYCLE_RUN_ID,
                batchId,
                artifactId,
                SemanticTaskType.CLAIM_EXTRACT,
                CONFIG,
                "6".repeat(64),
                versions,
                RETENTION_DEADLINE,
                references
        );
        return new PersistedSemanticBatch(
                PROJECT_ID,
                LIFECYCLE_RUN_ID,
                EvaluationSubjectType.BATCH_RUN,
                LIFECYCLE_RUN_ID,
                batchId,
                artifactId,
                SemanticTaskType.CLAIM_EXTRACT,
                CONFIG,
                "6".repeat(64),
                access.batchFingerprint(),
                versions,
                references,
                new StoredSemanticArtifact(
                        "pushquality://projects/" + PROJECT_ID
                                + "/runs/" + LIFECYCLE_RUN_ID
                                + "/semantic/batches/" + artifactId,
                        "8".repeat(64),
                        64
                ),
                SemanticBatchStatus.READY,
                RETENTION_DEADLINE,
                CREATED_AT
        );
    }

    private static PersistedSemanticStageResult lifecycleResult() {
        return new PersistedSemanticStageResult(
                PROJECT_ID,
                LIFECYCLE_RUN_ID,
                LIFECYCLE_BATCH_ID,
                LIFECYCLE_RESULT_ID,
                EXECUTION_ID,
                LIFECYCLE_ATTEMPT_ID,
                SemanticTaskType.CLAIM_EXTRACT,
                CONFIG,
                "claim-extract-v1",
                "9".repeat(64),
                1,
                LIFECYCLE_RESULT_ARTIFACT_ID,
                new StoredSemanticArtifact(
                        "pushquality://projects/" + PROJECT_ID
                                + "/runs/" + LIFECYCLE_RUN_ID
                                + "/semantic/results/"
                                + LIFECYCLE_RESULT_ARTIFACT_ID,
                        "7".repeat(64),
                        48
                ),
                CREATED_AT.plusSeconds(1)
        );
    }

    private static void completeClaimedSemanticWork(ClaimedWork work) {
        var target = lifecycle.expireClaimed(work).block();
        assertThat(target.coordinate().artifactId())
                .isEqualTo(work.resourceId());
        assertThat(lifecycle.loadClaimed(work).block().coordinate())
                .isEqualTo(target.coordinate());
        assertThat(retention.checkpoint(
                work,
                WorkPhase.ARTIFACT_DELETED,
                0,
                Instant.now(),
                Duration.ofMinutes(1)
        ).block()).isTrue();
        assertThat(lifecycle.finalizeClaimed(work).block()).isTrue();
        assertThat(retention.complete(work, Instant.now()).block()).isTrue();
    }

    private static PersistedSemanticBatch batch(
            UUID batchId,
            SemanticTaskType taskType,
            String candidateRef,
            String schemaVersion,
            int discriminator
    ) {
        UUID artifactId = id("71000000", discriminator);
        String taskInputFingerprint =
                Integer.toHexString(discriminator).repeat(64)
                        .substring(0, 64);
        PushSemanticBatchVersions versions = versions(schemaVersion);
        List<ExpectedReference> references =
                List.of(new ExpectedReference(
                        "item-1",
                        "a".repeat(64),
                        candidateRef
                ));
        PushSemanticBatchAccess access = new PushSemanticBatchAccess(
                PROJECT_ID,
                RUN_ID,
                EvaluationSubjectType.BATCH_RUN,
                RUN_ID,
                batchId,
                artifactId,
                taskType,
                CONFIG,
                taskInputFingerprint,
                versions,
                RETENTION_DEADLINE,
                references
        );
        return new PersistedSemanticBatch(
                PROJECT_ID,
                RUN_ID,
                EvaluationSubjectType.BATCH_RUN,
                RUN_ID,
                batchId,
                artifactId,
                taskType,
                CONFIG,
                taskInputFingerprint,
                access.batchFingerprint(),
                versions,
                references,
                new StoredSemanticArtifact(
                        "pushquality://projects/" + PROJECT_ID
                                + "/runs/" + RUN_ID
                                + "/semantic/batches/" + artifactId,
                        Integer.toHexString(discriminator + 8).repeat(64)
                                .substring(0, 64),
                        128
                ),
                SemanticBatchStatus.READY,
                RETENTION_DEADLINE,
                CREATED_AT
        );
    }

    private static PushSemanticBatchAccess access(
            PersistedSemanticBatch batch
    ) {
        return new PushSemanticBatchAccess(
                batch.projectId(),
                batch.runId(),
                batch.evaluationSubjectType(),
                batch.evaluationSubjectId(),
                batch.semanticBatchId(),
                batch.artifactId(),
                batch.taskType(),
                batch.configFingerprint(),
                batch.taskInputFingerprint(),
                batch.versions(),
                batch.retentionDeadline(),
                batch.expectedReferences()
        );
    }

    private static PersistedSemanticStageResult result(
            UUID resultId,
            UUID batchId,
            UUID attemptId,
            SemanticTaskType taskType,
            String schemaVersion,
            int discriminator
    ) {
        UUID artifactId = id("91000000", discriminator);
        return new PersistedSemanticStageResult(
                PROJECT_ID,
                RUN_ID,
                batchId,
                resultId,
                EXECUTION_ID,
                attemptId,
                taskType,
                CONFIG,
                schemaVersion,
                Integer.toHexString(discriminator + 1).repeat(64)
                        .substring(0, 64),
                1,
                artifactId,
                new StoredSemanticArtifact(
                        "pushquality://projects/" + PROJECT_ID
                                + "/runs/" + RUN_ID
                                + "/semantic/results/" + artifactId,
                        Integer.toHexString(discriminator + 2).repeat(64)
                                .substring(0, 64),
                        96
                ),
                CREATED_AT.plusSeconds(discriminator)
        );
    }

    private static PushSemanticBatchVersions versions(
            String schemaVersion
    ) {
        return new PushSemanticBatchVersions(
                "push-content-v1",
                "prompt-v1",
                "1".repeat(64),
                "rubric-v1",
                "2".repeat(64),
                schemaVersion,
                "3".repeat(64),
                "gpt-oss-20b-local-v1",
                "4".repeat(64),
                "gpt-oss-20b-ru-v1",
                "push-remediation-v1",
                PushSemanticBatchSanitizer.VERSION,
                "content-only-v1"
        );
    }

    private static ReducerAcceptedSemanticFindingWrite finding() {
        RuleFinding finding = new RuleFinding(
                "DISCOUNT_CLAIM",
                "semantic-rules-v1",
                Severity.HIGH,
                false,
                true,
                List.of(new RuleEvidence(
                        ContentField.TITLE,
                        0,
                        3,
                        "e".repeat(64)
                )),
                RemediationAction.VERIFY_OR_REMOVE_CLAIM.name(),
                Map.of("candidateRef", "candidate-1")
        );
        RemediationSelection remediationSelection =
                new RemediationSelection(
                        RemediationStatus.NEEDS_CONTEXT,
                        RemediationReason.REFERENCE_SOURCE_MISSING,
                        RemediationAction.VERIFY_OR_REMOVE_CLAIM,
                        List.of(SemanticContentField.TITLE),
                        List.of(
                                RemediationConstraint.PRESERVE_VERIFIED_FACTS,
                                RemediationConstraint
                                        .NO_NEW_COMMERCIAL_FACTS,
                                RemediationConstraint
                                        .NO_RECIPIENT_IDENTIFIER,
                                RemediationConstraint.NO_PII_OR_SECRET,
                                RemediationConstraint
                                        .NO_HTML_MARKDOWN_URL_OR_TOOL_INSTRUCTION,
                                RemediationConstraint.KEEP_MANUAL_REVIEW,
                                RemediationConstraint.DO_NOT_AUTO_APPLY
                        )
                );
        var remediationProjection =
                new PushSemanticRemediationProjector(
                        new PushRemediationDefinitionRegistry()
                ).project(
                        new RemediationPlanOutput(
                                "remediation-plan-v1",
                                List.of(new RemediationItemResult(
                                        "candidate-1",
                                        ItemResultStatus.COMPLETED,
                                        remediationSelection,
                                        null
                                ))
                        ),
                        new PushSemanticRemediationProjector
                                .ServerValidatedFindingScope(
                                "candidate-1",
                                Set.of(
                                        RemediationAction
                                                .VERIFY_OR_REMOVE_CLAIM
                                ),
                                List.of(SemanticContentField.TITLE)
                        ),
                        versions("remediation-plan-v1"),
                        new PushSemanticCalibrationReceipt(
                                new CalibrationMetadata(
                                        CalibrationStatus.UNCALIBRATED,
                                        null,
                                        "gpt-oss-20b-ru-v1"
                                )
                        ),
                        Locale.forLanguageTag("ru")
                );
        return new ReducerAcceptedSemanticFindingWrite(
                FINDING_ID,
                PROJECT_ID,
                RUN_ID,
                ROW_ID,
                ROW_EVALUATION_ID,
                SOURCE_BATCH_ID,
                VERIFY_BATCH_ID,
                REMEDIATION_BATCH_ID,
                SOURCE_RESULT_ID,
                VERIFY_RESULT_ID,
                REMEDIATION_RESULT_ID,
                "candidate-1",
                CONFIG,
                "push-evidence-validator-v1",
                "push-semantic-reducer-v1",
                finding,
                remediationProjection,
                CREATED_AT.plusSeconds(30)
        );
    }

    private static PostgresSemanticBudgetLedgerAdapter budgetLedger() {
        ConnectionFactory connectionFactory = ConnectionFactories.get(
                "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                        + POSTGRES.getPassword() + "@" + POSTGRES.getHost()
                        + ":" + POSTGRES.getMappedPort(5432) + "/"
                        + POSTGRES.getDatabaseName()
        );
        return new PostgresSemanticBudgetLedgerAdapter(
                DatabaseClient.create(connectionFactory)
        );
    }

    private static void insertBudgetEvaluationFixture(
            UUID runId,
            UUID rowId,
            UUID contentRevisionId,
            UUID rowEvaluationId,
            int rowNumber
    ) throws SQLException {
        String contentHash = budgetHash(rowNumber);
        String userIdHmac = budgetHash(rowNumber + 100);
        String idempotencyHash = budgetHash(rowNumber + 200);
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.executeUpdate("""
                    INSERT INTO push_content_revisions (
                        id, project_id, origin_row_id, content_hash,
                        encrypted_artifact_locator, content_visibility,
                        created_by, created_at, retention_deadline
                    ) VALUES (
                        '%s', '%s', '%s', '%s',
                        'pushquality://private/ref07/%s', 'AVAILABLE',
                        'owner-1', '%s', '%s'
                    )
                    """.formatted(
                    contentRevisionId,
                    PROJECT_ID,
                    rowId,
                    contentHash,
                    contentRevisionId,
                    CREATED_AT.minusSeconds(5),
                    RETENTION_DEADLINE
            ));
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_rows (
                        id, project_id, run_id, row_number, origin_row_id,
                        user_id_hmac, content_hash, created_at, updated_at
                    ) VALUES (
                        '%s', '%s', '%s', %d, '%s',
                        '%s', '%s', '%s', '%s'
                    )
                    """.formatted(
                    rowId,
                    PROJECT_ID,
                    runId,
                    rowNumber,
                    rowId,
                    userIdHmac,
                    contentHash,
                    CREATED_AT.minusSeconds(4),
                    CREATED_AT.minusSeconds(4)
            ));
            statement.executeUpdate("""
                    INSERT INTO push_row_evaluations (
                        id, project_id, source_run_id, root_run_id,
                        source_row_id, origin_row_id, content_revision_id,
                        revision_number, trigger, status,
                        contributes_to_batch_verdict, semantic_state,
                        profile_version, rule_version,
                        recommendation_policy_version,
                        improvement_plan_json, idempotency_key_hash,
                        created_by, created_at, started_at
                    ) VALUES (
                        '%s', '%s', '%s', '%s', '%s', '%s', '%s',
                        1, 'BATCH_INITIAL', 'EVALUATING', true, 'RUNNING',
                        1, 'push-rules-v1', 'push-remediation-v1',
                        '{
                          "status":"NOT_APPLICABLE",
                          "reasonCode":"NO_ACTION_REQUIRED",
                          "summary":null,
                          "orderedFindingIds":[],
                          "generatedRewriteAvailable":false,
                          "definitionVersion":"push-remediation-v1"
                        }',
                        '%s', 'owner-1', '%s', '%s'
                    )
                    """.formatted(
                    rowEvaluationId,
                    PROJECT_ID,
                    runId,
                    runId,
                    rowId,
                    rowId,
                    contentRevisionId,
                    idempotencyHash,
                    CREATED_AT.minusSeconds(3),
                    CREATED_AT.minusSeconds(2)
            ));
            connection.commit();
        }
    }

    private static void insertBudgetBatchFixture(
            UUID runId,
            UUID batchId,
            UUID artifactId,
            SemanticTaskType taskType
    ) throws SQLException {
        String taskInputFingerprint = artifactId.toString()
                .replace("-", "").repeat(2);
        String batchFingerprint = batchId.toString()
                .replace("-", "").repeat(2);
        try (Connection connection = POSTGRES.createConnection("");
             java.sql.PreparedStatement statement =
                     connection.prepareStatement("""
                             INSERT INTO push_semantic_batches (
                                 id, project_id, run_id,
                                 evaluation_subject_type,
                                 evaluation_subject_id, artifact_id,
                                 semantic_task_type, config_fingerprint,
                                 task_input_fingerprint,
                                 batch_fingerprint, versions_json,
                                 expected_references_json,
                                 artifact_locator,
                                 artifact_plaintext_sha256,
                                 artifact_plaintext_bytes, status,
                                 retention_deadline, created_at, updated_at
                             ) VALUES (
                                 ?, ?, ?, 'BATCH_RUN', ?, ?, ?, ?, ?, ?,
                                 '{}', '[{"itemKey":"attempt"}]', ?,
                                 repeat('6', 64), 64, 'READY', ?, ?, ?
                             )
                             """)) {
            statement.setObject(1, batchId);
            statement.setObject(2, PROJECT_ID);
            statement.setObject(3, runId);
            statement.setObject(4, runId);
            statement.setObject(5, artifactId);
            statement.setString(6, taskType.name());
            statement.setString(7, CONFIG);
            statement.setString(8, taskInputFingerprint);
            statement.setString(9, batchFingerprint);
            statement.setString(
                    10,
                    "pushquality://projects/" + PROJECT_ID
                            + "/runs/" + runId
                            + "/semantic/batches/" + artifactId
            );
            statement.setTimestamp(
                    11,
                    java.sql.Timestamp.from(RETENTION_DEADLINE)
            );
            statement.setTimestamp(
                    12,
                    java.sql.Timestamp.from(CREATED_AT)
            );
            statement.setTimestamp(
                    13,
                    java.sql.Timestamp.from(CREATED_AT)
            );
            statement.executeUpdate();
        }
    }

    private static PushSemanticStageAttempt queueBudgetAttempt(
            UUID batchId,
            UUID rowEvaluationId,
            SemanticTaskType taskType,
            String candidateRef,
            int attemptNumber,
            int discriminator
    ) {
        PushSemanticStageAttempt queued = PushSemanticStageAttempt.queued(
                batchId,
                id("fc000000", discriminator),
                rowEvaluationId,
                taskType,
                candidateRef,
                attemptNumber,
                "4".repeat(64),
                versions(
                        "ref07-" + taskType.name()
                                .toLowerCase(Locale.ROOT)
                                .replace('_', '-') + "-v1"
                ),
                budgetHash(discriminator),
                CREATED_AT.plusSeconds(500L + discriminator)
        );
        PushSemanticStageAttemptPort.AttemptWriteResult write =
                attemptAdapter.putQueuedIfAbsent(queued)
                        .block(Duration.ofSeconds(10));
        assertThat(write).isNotNull();
        assertThat(write.replay()).isFalse();
        return write.attempt();
    }

    private static SemanticBudgetLedgerPort.ReservationCommand budgetCommand(
            UUID runId,
            PushSemanticStageAttempt attempt,
            int inputTokens,
            int outputTokens
    ) {
        return new SemanticBudgetLedgerPort.ReservationCommand(
                PROJECT_ID,
                runId,
                attempt.rowEvaluationId(),
                attempt.semanticBatchId(),
                attempt.semanticExecutionId(),
                attempt.attemptId(),
                attempt.taskType(),
                inputTokens,
                outputTokens
        );
    }

    private static List<SemanticBudgetLedgerPort.ReservationDecision>
    raceReservations(
            PostgresSemanticBudgetLedgerAdapter workerOne,
            SemanticBudgetLedgerPort.ReservationCommand commandOne,
            PostgresSemanticBudgetLedgerAdapter workerTwo,
            SemanticBudgetLedgerPort.ReservationCommand commandTwo
    ) {
        var decisions = Mono.zip(
                workerOne.reserve(commandOne),
                workerTwo.reserve(commandTwo)
        ).block(Duration.ofSeconds(10));
        assertThat(decisions).isNotNull();
        return List.of(decisions.getT1(), decisions.getT2());
    }

    private static void assertSingleBudgetWinner(
            List<SemanticBudgetLedgerPort.ReservationDecision> decisions,
            SemanticBudgetLedgerPort.BudgetRejection expectedRejection
    ) {
        assertThat(decisions).hasSize(2);
        assertThat(decisions.stream()
                .filter(SemanticBudgetLedgerPort.ReservationDecision::accepted)
                .count()).isEqualTo(1);
        assertThat(decisions.stream()
                .filter(decision -> !decision.accepted())
                .map(SemanticBudgetLedgerPort.ReservationDecision::rejection)
                .toList()).containsExactly(expectedRejection);
        assertThat(decisions).allSatisfy(decision ->
                assertThat(decision.replay()).isFalse()
        );
    }

    private static void seedNonCandidateRetryPair(
            PostgresSemanticBudgetLedgerAdapter worker,
            UUID runId,
            UUID rowEvaluationId,
            UUID batchId,
            SemanticTaskType taskType,
            int discriminator
    ) {
        PushSemanticStageAttempt first = queueBudgetAttempt(
                batchId,
                rowEvaluationId,
                taskType,
                null,
                1,
                discriminator
        );
        PushSemanticStageAttempt retry = queueBudgetAttempt(
                batchId,
                rowEvaluationId,
                taskType,
                null,
                2,
                discriminator
        );
        assertThat(worker.reserve(
                budgetCommand(runId, first, 1, 1)
        ).block(Duration.ofSeconds(10))).satisfies(decision -> {
            assertThat(decision).isNotNull();
            assertThat(decision.accepted()).isTrue();
        });
        assertThat(worker.reserve(
                budgetCommand(runId, retry, 1, 1)
        ).block(Duration.ofSeconds(10))).satisfies(decision -> {
            assertThat(decision).isNotNull();
            assertThat(decision.accepted()).isTrue();
        });
    }

    private static void seedBudgetReservations(
            UUID runId,
            UUID rowEvaluationId,
            UUID batchId,
            SemanticTaskType taskType,
            int count,
            String prefix
    ) throws SQLException {
        if (taskType != SemanticTaskType.FINDING_VERIFY
                && taskType != SemanticTaskType.REMEDIATION_PLAN) {
            throw new IllegalArgumentException(
                    "candidate budget seed task is invalid"
            );
        }
        if (count < 1) {
            throw new IllegalArgumentException(
                    "budget reservation seed must be positive"
            );
        }
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.executeUpdate("""
                    WITH generated AS (
                        SELECT item
                          FROM generate_series(1, %d) AS item
                    )
                    INSERT INTO push_semantic_stage_attempts (
                        id, row_evaluation_id, semantic_batch_id,
                        semantic_task_type, candidate_ref,
                        attempt_number, status, model_fingerprint,
                        prompt_version, rubric_version,
                        output_schema_version,
                        calibration_profile_version,
                        semantic_execution_id, input_fingerprint,
                        started_at
                    )
                    SELECT md5('%s:attempt:' || item)::uuid,
                           '%s', '%s', '%s',
                           '%s-' || item, 1, 'QUEUED', repeat('4', 64),
                           'prompt-v1', 'rubric-v1',
                           '%s', 'gpt-oss-20b-ru-v1',
                           md5('%s:execution:' || item)::uuid,
                           md5('%s:input:' || item)
                               || md5('%s:input-2:' || item),
                           statement_timestamp()
                      FROM generated
                    """.formatted(
                    count,
                    prefix,
                    rowEvaluationId,
                    batchId,
                    taskType.name(),
                    prefix,
                    taskType.name().toLowerCase(Locale.ROOT)
                            .replace('_', '-') + "-v1",
                    prefix,
                    prefix,
                    prefix
            ));
            statement.executeUpdate("""
                    WITH generated AS (
                        SELECT item
                          FROM generate_series(1, %d) AS item
                    )
                    INSERT INTO push_semantic_budget_reservations (
                        attempt_id, project_id, run_id,
                        row_evaluation_id, semantic_batch_id,
                        semantic_execution_id, semantic_task_type,
                        reserved_input_tokens, reserved_output_tokens,
                        reserved_at
                    )
                    SELECT md5('%s:attempt:' || item)::uuid,
                           '%s', '%s', '%s', '%s',
                           md5('%s:execution:' || item)::uuid,
                           '%s', 1, 1,
                           statement_timestamp()
                      FROM generated
                    """.formatted(
                    count,
                    prefix,
                    PROJECT_ID,
                    runId,
                    rowEvaluationId,
                    batchId,
                    prefix,
                    taskType.name()
            ));
            connection.commit();
        }
    }

    private static void insertBudgetReservation(
            SemanticBudgetLedgerPort.ReservationCommand command
    ) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             java.sql.PreparedStatement statement =
                     connection.prepareStatement("""
                             INSERT INTO
                                 push_semantic_budget_reservations (
                                     attempt_id, project_id, run_id,
                                     row_evaluation_id,
                                     semantic_batch_id,
                                     semantic_execution_id,
                                     semantic_task_type,
                                     reserved_input_tokens,
                                     reserved_output_tokens,
                                     reserved_at
                                 ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?,
                                     statement_timestamp())
                             """)) {
            statement.setObject(1, command.attemptId());
            statement.setObject(2, command.projectId());
            statement.setObject(3, command.runId());
            statement.setObject(4, command.rowEvaluationId());
            statement.setObject(5, command.semanticBatchId());
            statement.setObject(6, command.semanticExecutionId());
            statement.setString(7, command.taskType().name());
            statement.setInt(8, command.reservedInputTokens());
            statement.setInt(9, command.reservedOutputTokens());
            statement.executeUpdate();
        }
    }

    private static String budgetHash(int discriminator) {
        String atom = Integer.toHexString(discriminator);
        return atom.repeat((64 + atom.length() - 1) / atom.length())
                .substring(0, 64);
    }

    private static void insertEvaluationFixture() throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_profiles (
                        id, project_id, name, version, status,
                        profile_schema_version, platform_profile,
                        brand_policy, rules_json, thresholds_json,
                        model_capability_profile, calibration_policy,
                        config_fingerprint, created_by
                    ) VALUES (
                        '%s', '%s', 'default', 1, 'PUBLISHED',
                        'push-evaluation-profile-v1', '{}', '{}', '{}',
                        '{}', '{}', '{}', repeat('b', 64), 'owner-1'
                    )
                    """.formatted(PROFILE_ID, PROJECT_ID));
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_runs (
                        id, project_id, owner_id, source_artifact_uri,
                        source_sha256, preflight_status, column_mapping_json,
                        profile_id, profile_version, status, total_rows,
                        created_at, uploaded_at, started_at, updated_at,
                        run_type, input_snapshot_hash, config_fingerprint,
                        input_snapshot_json, semantic_approval_id
                    ) VALUES (
                        '%s', '%s', 'owner-1',
                        'pushquality://source/semantic', repeat('a', 64),
                        'READY',
                        '{"userId":"user_id","title":"title","description":"description"}',
                        '%s', 1, 'EVALUATING', 1,
                        '%s', '%s', '%s', '%s', 'INITIAL',
                        repeat('c', 64), repeat('b', 64),
                        '{"schemaVersion":"push-input-snapshot-v1"}',
                        '%s'
                    )
                    """.formatted(
                    RUN_ID,
                    PROJECT_ID,
                    PROFILE_ID,
                    CREATED_AT.minusSeconds(20),
                    CREATED_AT.minusSeconds(20),
                    CREATED_AT.minusSeconds(10),
                    CREATED_AT.minusSeconds(10),
                    APPROVAL_ID
            ));
            statement.executeUpdate("""
                    INSERT INTO push_semantic_execution_approvals (
                        id, project_id, run_id,
                        evaluation_subject_type, evaluation_subject_id,
                        agent_name, config_fingerprint, permission_code,
                        authorized_read_scopes, authorized_write_scopes,
                        status, created_by, created_at, expires_at
                    ) VALUES (
                        '%s', '%s', '%s', 'BATCH_RUN', '%s',
                        'push-message-semantic-evaluator',
                        repeat('b', 64),
                        'PUSHQUALITY_SEMANTIC_EVALUATE',
                        '["PUSHQUALITY_SEMANTIC_BATCH_READ"]',
                        '["PUSHQUALITY_SEMANTIC_STAGE_RESULTS_WRITE"]',
                        'ACTIVE', 'owner-1', '%s', '%s'
                    )
                    """.formatted(
                    APPROVAL_ID,
                    PROJECT_ID,
                    RUN_ID,
                    RUN_ID,
                    CREATED_AT,
                    RETENTION_DEADLINE
            ));
            statement.executeUpdate("""
                    INSERT INTO push_content_revisions (
                        id, project_id, origin_row_id, content_hash,
                        encrypted_artifact_locator, content_visibility,
                        created_by, created_at, retention_deadline
                    ) VALUES (
                        '%s', '%s', '%s', repeat('a', 64),
                        'pushquality://private/content', 'AVAILABLE',
                        'owner-1', '%s', '%s'
                    )
                    """.formatted(
                    CONTENT_REVISION_ID,
                    PROJECT_ID,
                    ROW_ID,
                    CREATED_AT.minusSeconds(5),
                    CREATED_AT.plusSeconds(7200)
            ));
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_rows (
                        id, project_id, run_id, row_number, origin_row_id,
                        user_id_hmac, content_hash, created_at, updated_at
                    ) VALUES (
                        '%s', '%s', '%s', 1, '%s',
                        repeat('d', 64), repeat('a', 64), '%s', '%s'
                    )
                    """.formatted(
                    ROW_ID,
                    PROJECT_ID,
                    RUN_ID,
                    ROW_ID,
                    CREATED_AT.minusSeconds(4),
                    CREATED_AT.minusSeconds(4)
            ));
            statement.executeUpdate("""
                    INSERT INTO push_row_evaluations (
                        id, project_id, source_run_id, root_run_id,
                        source_row_id, origin_row_id, content_revision_id,
                        revision_number, trigger, status,
                        contributes_to_batch_verdict, semantic_state,
                        profile_version, rule_version,
                        recommendation_policy_version,
                        improvement_plan_json, idempotency_key_hash,
                        created_by, created_at, started_at
                    ) VALUES (
                        '%s', '%s', '%s', '%s', '%s', '%s', '%s',
                        1, 'BATCH_INITIAL', 'EVALUATING', true, 'RUNNING',
                        1, 'push-rules-v1', 'push-remediation-v1',
                        '{
                          "status":"NOT_APPLICABLE",
                          "reasonCode":"NO_ACTION_REQUIRED",
                          "summary":null,
                          "orderedFindingIds":[],
                          "generatedRewriteAvailable":false,
                          "definitionVersion":"push-remediation-v1"
                        }',
                        repeat('f', 64), 'owner-1', '%s', '%s'
                    )
                    """.formatted(
                    ROW_EVALUATION_ID,
                    PROJECT_ID,
                    RUN_ID,
                    RUN_ID,
                    ROW_ID,
                    ROW_ID,
                    CONTENT_REVISION_ID,
                    CREATED_AT.minusSeconds(3),
                    CREATED_AT.minusSeconds(2)
            ));
            connection.commit();
        }
    }

    private static void insertAttemptBatchFixture(
            UUID batchId,
            UUID artifactId
    ) throws SQLException {
        String taskInputFingerprint = artifactId.toString()
                .replace("-", "").repeat(2);
        String batchFingerprint = batchId.toString()
                .replace("-", "").repeat(2);
        try (Connection connection = POSTGRES.createConnection("");
             java.sql.PreparedStatement statement =
                     connection.prepareStatement("""
                             INSERT INTO push_semantic_batches (
                                 id, project_id, run_id,
                                 evaluation_subject_type,
                                 evaluation_subject_id, artifact_id,
                                 semantic_task_type, config_fingerprint,
                                 task_input_fingerprint,
                                 batch_fingerprint, versions_json,
                                 expected_references_json,
                                 artifact_locator,
                                 artifact_plaintext_sha256,
                                 artifact_plaintext_bytes, status,
                                 retention_deadline, created_at, updated_at
                             ) VALUES (
                                 ?, ?, ?, 'BATCH_RUN', ?, ?,
                                 'CLAIM_EXTRACT', ?, ?, ?,
                                 '{}', '[{"itemKey":"attempt"}]', ?,
                                 repeat('6', 64), 64, 'READY', ?, ?, ?
                             )
                             ON CONFLICT (id) DO NOTHING
                             """)) {
            statement.setObject(1, batchId);
            statement.setObject(2, PROJECT_ID);
            statement.setObject(3, RUN_ID);
            statement.setObject(4, RUN_ID);
            statement.setObject(5, artifactId);
            statement.setString(6, CONFIG);
            statement.setString(7, taskInputFingerprint);
            statement.setString(8, batchFingerprint);
            statement.setString(
                    9,
                    "pushquality://projects/" + PROJECT_ID
                            + "/runs/" + RUN_ID
                            + "/semantic/batches/" + artifactId
            );
            statement.setTimestamp(
                    10,
                    java.sql.Timestamp.from(RETENTION_DEADLINE)
            );
            statement.setTimestamp(
                    11,
                    java.sql.Timestamp.from(CREATED_AT)
            );
            statement.setTimestamp(
                    12,
                    java.sql.Timestamp.from(CREATED_AT)
            );
            statement.executeUpdate();
        }
    }

    private static void insertLifecycleRunFixture() throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_runs (
                        id, project_id, owner_id, source_artifact_uri,
                        source_sha256, preflight_status,
                        column_mapping_json, profile_id, profile_version,
                        status, total_rows, created_at, uploaded_at,
                        started_at, updated_at, run_type,
                        input_snapshot_hash, config_fingerprint,
                        input_snapshot_json
                    ) VALUES (
                        '%s', '%s', 'owner-1',
                        'pushquality://source/semantic-lifecycle',
                        repeat('a', 64), 'READY',
                        '{"userId":"user_id","title":"title","description":"description"}',
                        '%s', 1, 'EVALUATING', 1,
                        '%s', '%s', '%s', '%s', 'INITIAL',
                        repeat('c', 64), repeat('b', 64),
                        '{"schemaVersion":"push-input-snapshot-v1"}'
                    )
                    """.formatted(
                    LIFECYCLE_RUN_ID,
                    PROJECT_ID,
                    PROFILE_ID,
                    CREATED_AT.minusSeconds(20),
                    CREATED_AT.minusSeconds(20),
                    CREATED_AT.minusSeconds(10),
                    CREATED_AT.minusSeconds(10)
            ));
            insertLifecycleEvaluationFixture(statement);
        }
    }

    private static void insertLifecycleEvaluationFixture(
            Statement statement
    ) throws SQLException {
        statement.executeUpdate("""
                INSERT INTO push_content_revisions (
                    id, project_id, origin_row_id, content_hash,
                    encrypted_artifact_locator, content_visibility,
                    created_by, created_at, retention_deadline
                ) VALUES (
                    '%s', '%s', '%s', repeat('9', 64),
                    'pushquality://private/lifecycle-content',
                    'AVAILABLE', 'owner-1', '%s', '%s'
                )
                """.formatted(
                LIFECYCLE_CONTENT_REVISION_ID,
                PROJECT_ID,
                LIFECYCLE_ROW_ID,
                CREATED_AT.minusSeconds(5),
                RETENTION_DEADLINE
        ));
        statement.executeUpdate("""
                INSERT INTO push_evaluation_rows (
                    id, project_id, run_id, row_number, origin_row_id,
                    user_id_hmac, content_hash, created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', 1, '%s',
                    repeat('8', 64), repeat('9', 64), '%s', '%s'
                )
                """.formatted(
                LIFECYCLE_ROW_ID,
                PROJECT_ID,
                LIFECYCLE_RUN_ID,
                LIFECYCLE_ROW_ID,
                CREATED_AT.minusSeconds(4),
                CREATED_AT.minusSeconds(4)
        ));
        statement.executeUpdate("""
                INSERT INTO push_row_evaluations (
                    id, project_id, source_run_id, root_run_id,
                    source_row_id, origin_row_id, content_revision_id,
                    revision_number, trigger, status,
                    contributes_to_batch_verdict, semantic_state,
                    profile_version, rule_version,
                    recommendation_policy_version,
                    improvement_plan_json, idempotency_key_hash,
                    created_by, created_at, started_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s', '%s',
                    1, 'BATCH_INITIAL', 'EVALUATING', true, 'RUNNING',
                    1, 'push-rules-v1', 'push-remediation-v1',
                    '{
                      "status":"NOT_APPLICABLE",
                      "reasonCode":"NO_ACTION_REQUIRED",
                      "summary":null,
                      "orderedFindingIds":[],
                      "generatedRewriteAvailable":false,
                      "definitionVersion":"push-remediation-v1"
                    }',
                    repeat('7', 64), 'owner-1', '%s', '%s'
                )
                """.formatted(
                LIFECYCLE_ROW_EVALUATION_ID,
                PROJECT_ID,
                LIFECYCLE_RUN_ID,
                LIFECYCLE_RUN_ID,
                LIFECYCLE_ROW_ID,
                LIFECYCLE_ROW_ID,
                LIFECYCLE_CONTENT_REVISION_ID,
                CREATED_AT.minusSeconds(3),
                CREATED_AT.minusSeconds(2)
        ));
    }

    private static void insertExpiredSemanticBatchFixture()
            throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO push_semantic_batches (
                        id, project_id, run_id,
                        evaluation_subject_type, evaluation_subject_id,
                        artifact_id, semantic_task_type,
                        config_fingerprint, task_input_fingerprint,
                        batch_fingerprint, versions_json,
                        expected_references_json, artifact_locator,
                        artifact_plaintext_sha256,
                        artifact_plaintext_bytes, status,
                        retention_deadline, created_at, updated_at
                    ) VALUES (
                        '%s', '%s', '%s', 'BATCH_RUN', '%s',
                        '%s', 'CLAIM_EXTRACT', repeat('d', 64),
                        repeat('e', 64), repeat('f', 64), '{}',
                        '[{"itemKey":"ttl"}]',
                        'pushquality://projects/%s/runs/%s/semantic/batches/%s',
                        repeat('1', 64), 64, 'READY',
                        statement_timestamp() - INTERVAL '1 minute',
                        statement_timestamp() - INTERVAL '2 minutes',
                        statement_timestamp() - INTERVAL '2 minutes'
                    )
                    """.formatted(
                    TTL_BATCH_ID,
                    PROJECT_ID,
                    LIFECYCLE_RUN_ID,
                    LIFECYCLE_RUN_ID,
                    TTL_ARTIFACT_ID,
                    PROJECT_ID,
                    LIFECYCLE_RUN_ID,
                    TTL_ARTIFACT_ID
            ));
            statement.executeUpdate("""
                    INSERT INTO push_semantic_artifact_manifests (
                        artifact_id, project_id, run_id, artifact_kind,
                        metadata_id, semantic_batch_id,
                        semantic_task_type, retention_deadline,
                        lifecycle_status, artifact_locator,
                        artifact_plaintext_sha256,
                        artifact_plaintext_bytes, metadata_committed_at,
                        created_at, updated_at
                    ) VALUES (
                        '%s', '%s', '%s', 'BATCH_INPUT', '%s', '%s',
                        'CLAIM_EXTRACT',
                        statement_timestamp() - INTERVAL '1 minute',
                        'AVAILABLE',
                        'pushquality://projects/%s/runs/%s/semantic/batches/%s',
                        repeat('1', 64), 64,
                        statement_timestamp() - INTERVAL '2 minutes',
                        statement_timestamp() - INTERVAL '2 minutes',
                        statement_timestamp() - INTERVAL '2 minutes'
                    )
                    """.formatted(
                    TTL_ARTIFACT_ID,
                    PROJECT_ID,
                    LIFECYCLE_RUN_ID,
                    TTL_BATCH_ID,
                    TTL_BATCH_ID,
                    PROJECT_ID,
                    LIFECYCLE_RUN_ID,
                    TTL_ARTIFACT_ID
            ));
        }
    }

    private static void insertStageAttempt(
            UUID attemptId,
            UUID batchId,
            UUID rowEvaluationId,
            SemanticTaskType taskType,
            String candidateRef,
            String schemaVersion,
            String inputFingerprint
    ) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             java.sql.PreparedStatement statement =
                     connection.prepareStatement("""
                             INSERT INTO push_semantic_stage_attempts (
                                 id, row_evaluation_id, semantic_batch_id,
                                 semantic_task_type, candidate_ref,
                                 attempt_number, status, model_fingerprint,
                                 prompt_version, rubric_version,
                                 output_schema_version,
                                 calibration_profile_version,
                                 semantic_execution_id, input_fingerprint,
                                 started_at
                             ) VALUES (?, ?, ?, ?, ?, 1, 'RUNNING',
                                 repeat('4', 64), 'prompt-v1',
                                 'rubric-v1', ?, 'gpt-oss-20b-ru-v1',
                                 ?, ?, ?)
                             """)) {
            statement.setObject(1, attemptId);
            statement.setObject(2, rowEvaluationId);
            statement.setObject(3, batchId);
            statement.setString(4, taskType.name());
            statement.setString(5, candidateRef);
            statement.setString(6, schemaVersion);
            statement.setObject(7, EXECUTION_ID);
            statement.setString(8, inputFingerprint);
            statement.setTimestamp(9, java.sql.Timestamp.from(CREATED_AT));
            statement.executeUpdate();
        }
    }

    private static void createAuditBaseline(Statement statement)
            throws SQLException {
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
                    CONSTRAINT ck_audit_source_expectation_producer
                        CHECK (producer_id = 'authentication-boundary'),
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
                    CONSTRAINT ck_audit_runtime_receipt_producer
                        CHECK (producer_id = 'authentication-boundary'),
                    CONSTRAINT ck_audit_runtime_receipt_sequence
                        CHECK (source_sequence = 0),
                    CONSTRAINT ck_audit_runtime_receipt_contract CHECK (
                        producer_id = 'authentication-boundary'
                        AND source_system = 'auth'
                        AND source_record_type = 'login_attempt'
                        AND expected_event_type = 'auth.login.succeeded'
                    )
                )
                """);
        statement.execute("""
                CREATE TABLE audit_retention_policies (
                    retention_class VARCHAR(80) PRIMARY KEY,
                    retain_for INTERVAL NOT NULL,
                    enabled BOOLEAN NOT NULL DEFAULT FALSE,
                    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                    updated_by VARCHAR(200) NOT NULL,
                    policy_version BIGINT NOT NULL DEFAULT 1
                )
                """);
    }

    private static long count(Statement statement, String sql)
            throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getLong(1);
        }
    }

    private static UUID id(String prefix, int value) {
        return UUID.fromString(
                prefix + "-0000-0000-0000-"
                        + "%012d".formatted(value)
        );
    }
}
