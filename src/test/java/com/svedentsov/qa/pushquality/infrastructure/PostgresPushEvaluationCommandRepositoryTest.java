package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.api.PushRunApiContracts.RunCommandResponse;
import com.svedentsov.qa.pushquality.application.PushEvaluationCommandPort;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationCompiler;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort;
import com.svedentsov.qa.pushquality.application.PushQualityAuditReceiptBoundary;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.CancelRun;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.CommandResult;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.CommandType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.Disposition;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.DeleteRun;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.ExpireDraft;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.RetryTechnicalFailure;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PublishedProfile;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartCommit;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("push-quality-postgres")
class PostgresPushEvaluationCommandRepositoryTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "72000000-0000-0000-0000-000000000001"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
            "72000000-0000-0000-0000-000000000002"
    );
    private static final UUID PROFILE_FAMILY_ID = UUID.fromString(
            "72000000-0000-0000-0000-000000000003"
    );
    private static final String READY_PREFLIGHT = """
            {
              "status":"READY",
              "encoding":"UTF-8",
              "delimiter":",",
              "headers":[
                "id","insight_title","insight_description",
                "push_title","push_text"
              ],
              "totalRows":100,
              "previewRowLimit":10,
              "previewRows":[],
              "inputSchema":{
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
              },
              "errors":[]
            }
            """;
    private static final String NEEDS_MAPPING_PREFLIGHT = """
            {
              "status":"NEEDS_MAPPING",
              "encoding":"UTF-8",
              "delimiter":",",
              "headers":[
                "recipient","segment","reason","headline","copy"
              ],
              "totalRows":100,
              "previewRowLimit":10,
              "previewRows":[],
              "inputSchema":{
                "schemaVersion":"push-candidate-row-v2",
                "requiredHeaders":["push_title","push_text"],
                "ignoredHeaders":[
                  "recipient","segment","reason","headline","copy"
                ],
                "columnMapping":{
                  "id":null,
                  "insightTitle":null,
                  "insightDescription":null,
                  "pushTitle":null,
                  "pushText":null
                }
              },
              "errors":[
                {"code":"MAPPING_REQUIRED","field":"pushTitle","message":"Select pushTitle"},
                {"code":"MAPPING_REQUIRED","field":"pushText","message":"Select pushText"}
              ]
            }
            """;

    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_push_commands")
            .withUsername("qa")
            .withPassword("qa");

    private static PostgresPushEvaluationCommandRepository commands;
    private static PostgresPushEvaluationRunRepository runs;
    private static Publication defaultPublication;

    @BeforeAll
    static void prepareDatabase() throws Exception {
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
                    VALUES ('%s', 'Push command test', 'owner-1')
                    """.formatted(PROJECT_ID));
        }
        Flyway flyway = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .baselineVersion("466")
                // Isolated Push schema; unrelated later J7 migrations need the full platform baseline.
                .target("872")
                .load();
        flyway.baseline();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);

        for (String name : java.util.List.of(
            "V912__Persist_profile_group_and_evaluator_activation.sql",
            "V913__Allow_v3_profile_score_formula_publications.sql",
            "V914__Allow_v2_profile_publication_snapshots.sql",
            "V915__Align_semantic_budget_with_current_profile_schema.sql",
            "V916__Resume_failed_push_batch_evaluation.sql",
            "V917__Align_batch_resume_guard_with_current_row_schema.sql")) {
            try (var migration = PostgresPushEvaluationCommandRepositoryTest.class.getResourceAsStream("/db/migration/" + name);
                 Connection connection = postgres.createConnection("");
                 Statement statement = connection.createStatement()) {
                statement.execute(new String(java.util.Objects.requireNonNull(migration).readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8));
            }
        }

        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_profile_families (
                        id, project_id, stable_key, display_name, description,
                        created_by, created_at, updated_by, updated_at
                    ) VALUES (
                        '%s', '%s', 'test-default', 'default', '',
                        'owner-1', now(), 'owner-1', now()
                    )
                    """.formatted(PROFILE_FAMILY_ID, PROJECT_ID));
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_profiles (
                        id, project_id, name, version, status, profile_schema_version,
                        platform_profile, brand_policy, rules_json, thresholds_json,
                        model_capability_profile, config_fingerprint,
                        created_by
                    ) VALUES (
                        '%s', '%s', 'default', 1, 'PUBLISHED',
                        'push-evaluation-profile-v1',
                        '{}', '{}', '{}', '{}', '{}',
                        repeat('a', 64), 'owner-1'
                    )
                    """.formatted(PROFILE_ID, PROJECT_ID));
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_profile_version_bindings (
                        profile_id, project_id, profile_family_id,
                        availability_status, profile_schema_version, published_at
                    ) VALUES (
                        '%s', '%s', '%s', 'PUBLISHED',
                        'push-evaluation-profile-v1', now()
                    )
                    """.formatted(
                    PROFILE_ID,
                    PROJECT_ID,
                    PROFILE_FAMILY_ID
            ));
        }

        ConnectionFactory connectionFactory = ConnectionFactories.get(
                "r2dbc:postgresql://" + postgres.getUsername() + ":" + postgres.getPassword()
                        + "@" + postgres.getHost() + ":" + postgres.getMappedPort(5432)
                        + "/" + postgres.getDatabaseName()
        );
        defaultPublication = standalonePublication(Instant.now());
        new PostgresPushEvaluatorProfilePublicationRepository(
                DatabaseClient.create(connectionFactory),
                new ObjectMapper().findAndRegisterModules()
        ).append(defaultPublication, "owner-1").block();
        R2dbcTransactionManager transactionManager =
                new R2dbcTransactionManager(connectionFactory);
        commands = new PostgresPushEvaluationCommandRepository(
                DatabaseClient.create(connectionFactory),
                transactionManager
        );

        PushQualityAuditPort audit = mock(PushQualityAuditPort.class);
        when(audit.evaluationStarted(any())).thenReturn(Mono.empty());
        runs = new PostgresPushEvaluationRunRepository(
                DatabaseClient.create(connectionFactory),
                transactionManager,
                new ObjectMapper().findAndRegisterModules(),
                audit,
                new PushQualityAuditReceiptBoundary(
                        receipt -> reactor.core.publisher.Mono.empty(),
                        transactionManager
                ),
                com.svedentsov.qa.pushquality.application.PushQualityPortTestDoubles.metrics(),
                new PostgresPushProjectSemanticBudgetRepository(
                        DatabaseClient.create(connectionFactory),
                        new ObjectMapper().findAndRegisterModules(),
                        transactionManager
                )
        );
    }

    @AfterAll
    static void stopPostgres() {
        postgres.stop();
    }

    @Test
    void expiresNeverStartedDraftAtExactDeadlineWithoutJobOrEvaluation()
            throws SQLException {
        UUID runId = UUID.randomUUID();
        Instant deadline = databaseClock();
        Instant uploadedAt = deadline.minusSeconds(24 * 60 * 60);
        insertUploaded(runId, "READY", READY_PREFLIGHT, uploadedAt, deadline, "AVAILABLE");

        Instant beforeExpiry = databaseClock();
        var applied = commands.expireDraft(new ExpireDraft(
                PROJECT_ID,
                runId,
                "retention-worker",
                deadline
        )).block();
        Instant afterExpiry = databaseClock();

        assertThat(applied).isNotNull();
        assertThat(applied.runStatus()).isEqualTo(RunStatus.CANCELLED);
        assertThat(applied.reasonCode()).isEqualTo("DRAFT_EXPIRED");
        assertThat(applied.disposition()).isEqualTo(Disposition.APPLIED);
        assertThat(applied.occurredAt())
                .isAfterOrEqualTo(beforeExpiry)
                .isBeforeOrEqualTo(afterExpiry);
        assertThat(text("""
                SELECT status || ':' || failure_code || ':' || source_state
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId))).isEqualTo(
                "CANCELLED:DRAFT_EXPIRED:EXPIRED"
        );
        assertThat(count("push_evaluation_jobs", runId)).isZero();
        assertThat(scalar("""
                SELECT count(*)
                  FROM push_row_evaluations
                 WHERE source_run_id = '%s'
                """.formatted(runId))).isZero();
        assertThat(count("push_evaluation_run_commands", runId)).isOne();
        assertThat(count("push_evaluation_state_events", runId)).isEqualTo(2);
        assertThat(text("""
                SELECT (
                    run.completed_at = ledger.occurred_at
                    AND ledger.occurred_at = event.occurred_at
                )::text
                  FROM push_evaluation_runs run
                  JOIN push_evaluation_run_commands ledger
                    ON ledger.run_id = run.id
                   AND ledger.command_type = 'DRAFT_EXPIRE'
                  JOIN push_evaluation_state_events event
                    ON event.run_id = run.id
                   AND event.reason_code = 'DRAFT_EXPIRED'
                 WHERE run.id = '%s'
                """.formatted(runId))).isEqualTo("true");

        var replay = commands.expireDraft(new ExpireDraft(
                PROJECT_ID,
                runId,
                "retention-worker",
                deadline.plusSeconds(60)
        )).block();
        assertThat(replay).isNotNull();
        assertThat(replay.disposition()).isEqualTo(Disposition.REPLAYED);
        assertThat(replay.occurredAt()).isEqualTo(applied.occurredAt());
        assertThat(count("push_evaluation_run_commands", runId)).isOne();
        assertThat(count("push_evaluation_state_events", runId)).isEqualTo(2);
    }

    @Test
    void draftExpiryRejectsCallerClockAheadOfDatabase() throws SQLException {
        UUID runId = UUID.randomUUID();
        Instant databaseNow = databaseClock();
        Instant deadline = databaseNow.plusSeconds(30);
        insertUploaded(
                runId,
                "READY",
                READY_PREFLIGHT,
                deadline.minusSeconds(24 * 60 * 60),
                deadline,
                "AVAILABLE"
        );

        StepVerifier.create(commands.expireDraft(new ExpireDraft(
                        PROJECT_ID,
                        runId,
                        "retention-worker",
                        deadline.plusSeconds(60)
                )))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ResponseStatusException.class);
                    assertThat(error.getMessage()).contains("DRAFT_RETENTION_NOT_DUE");
                })
                .verify();

        assertThat(text("""
                SELECT status || ':' || source_state
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId))).isEqualTo("UPLOADED:AVAILABLE");
        assertThat(count("push_evaluation_run_commands", runId)).isZero();
        assertThat(count("push_evaluation_state_events", runId)).isEqualTo(1);
    }

    @Test
    void draftExpiryUsesDatabaseTimeAfterWaitingForRunLock() throws Exception {
        UUID runId = UUID.randomUUID();
        Instant commandTime = databaseClock();
        Instant deadline = commandTime.plusSeconds(3);
        insertUploaded(
                runId,
                "READY",
                READY_PREFLIGHT,
                deadline.minusSeconds(24 * 60 * 60),
                deadline,
                "AVAILABLE"
        );

        CompletableFuture<CommandResult> expiryAttempt;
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

            expiryAttempt = CompletableFuture.supplyAsync(() ->
                    commands.expireDraft(new ExpireDraft(
                            PROJECT_ID,
                            runId,
                            "retention-worker",
                            commandTime
                    )).block()
            );
            awaitRunCommandLockWait();
            awaitDatabaseTime(deadline);
            blocker.commit();
        }

        var applied = expiryAttempt.get(10, TimeUnit.SECONDS);
        Instant afterExpiry = databaseClock();
        assertThat(applied).isNotNull();
        assertThat(applied.disposition()).isEqualTo(Disposition.APPLIED);
        assertThat(applied.occurredAt())
                .isAfterOrEqualTo(deadline)
                .isBeforeOrEqualTo(afterExpiry);
        assertThat(text("""
                SELECT status || ':' || failure_code || ':' || source_state
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId))).isEqualTo(
                "CANCELLED:DRAFT_EXPIRED:EXPIRED"
        );
        assertThat(count("push_evaluation_run_commands", runId)).isOne();
        assertThat(count("push_evaluation_state_events", runId)).isEqualTo(2);
    }

    @Test
    void cancellationAtomicallyFencesClaimRevokesApprovalAndReplays()
            throws SQLException {
        UUID runId = UUID.randomUUID();
        UUID approvalId = UUID.randomUUID();
        Instant startedAt = Instant.parse("2026-07-28T02:00:00Z");
        insertWorking(
                runId,
                approvalId,
                RunStatus.VALIDATING,
                "CLAIMED",
                17,
                startedAt
        );
        ActiveSemanticWork semanticWork = insertActiveSemanticWork(
                runId,
                startedAt.plusSeconds(1)
        );
        Instant cancelledAt = startedAt.plusSeconds(30);
        CancelRun command = new CancelRun(
                PROJECT_ID,
                runId,
                "auth0|user-17",
                "USER_CANCELLED",
                cancelledAt
        );

        Instant beforeCancellation = databaseClock();
        var applied = commands.cancel(command).block();
        Instant afterCancellation = databaseClock();

        assertThat(applied).isNotNull();
        assertThat(applied.runStatus()).isEqualTo(RunStatus.CANCELLED);
        assertThat(applied.jobStatus()).isEqualTo("CANCELLED");
        assertThat(applied.checkpointRowNumber()).isEqualTo(17);
        assertThat(applied.disposition()).isEqualTo(Disposition.APPLIED);
        assertThat(applied.occurredAt())
                .isAfterOrEqualTo(beforeCancellation)
                .isBeforeOrEqualTo(afterCancellation);
        assertThat(text("""
                SELECT status || ':' || failure_code
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId))).isEqualTo("CANCELLED:USER_CANCELLED");
        assertThat(text("""
                SELECT status || ':' || failure_code || ':' ||
                       (lease_owner IS NULL AND lease_token IS NULL
                        AND lease_expires_at IS NULL)
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId)))
                .isEqualTo("CANCELLED:TRANSIENT_PROVIDER_FAILURE:true");
        assertThat(text("""
                SELECT status || ':' || revocation_reason
                  FROM push_semantic_execution_approvals
                 WHERE id = '%s'
                """.formatted(approvalId))).isEqualTo("REVOKED:USER_CANCELLED");
        assertSemanticWorkCancelled(semanticWork);
        assertThat(text("""
                SELECT actor_id || ':' || reason_code
                  FROM push_evaluation_state_events
                 WHERE run_id = '%s'
                 ORDER BY sequence_number DESC
                 LIMIT 1
                """.formatted(runId))).isEqualTo("auth0|user-17:USER_CANCELLED");

        var replay = commands.cancel(new CancelRun(
                PROJECT_ID,
                runId,
                "another-user",
                "USER_CANCELLED",
                cancelledAt.plusSeconds(5)
        )).block();
        assertThat(replay).isNotNull();
        assertThat(replay.disposition()).isEqualTo(Disposition.REPLAYED);
        assertThat(replay.occurredAt()).isEqualTo(applied.occurredAt());
        ActiveSemanticWork replayRecovery = insertActiveSemanticWork(
                runId,
                cancelledAt.plusSeconds(1)
        );
        var repairedReplay = commands.cancel(command).block();
        assertThat(repairedReplay).isNotNull();
        assertThat(repairedReplay.disposition()).isEqualTo(
                Disposition.REPLAYED
        );
        assertSemanticWorkCancelled(replayRecovery);
        assertThat(count("push_evaluation_run_commands", runId)).isOne();
        assertThat(count("push_evaluation_state_events", runId)).isEqualTo(4);
    }

    @Test
    void terminalRunRejectsNewCancellationWithoutSideEffects() throws SQLException {
        UUID runId = UUID.randomUUID();
        Instant startedAt = Instant.parse("2026-07-28T03:00:00Z");
        insertTerminal(runId, startedAt);

        StepVerifier.create(commands.cancel(new CancelRun(
                        PROJECT_ID,
                        runId,
                        "owner-1",
                        "USER_CANCELLED",
                        startedAt.plusSeconds(60)
                )))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ResponseStatusException.class);
                    assertThat(((ResponseStatusException) error).getStatusCode().value())
                            .isEqualTo(409);
                    assertThat(error.getMessage()).contains("RUN_TERMINAL");
                })
                .verify();

        assertThat(text("""
                SELECT status
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId))).isEqualTo("COMPLETED");
        assertThat(count("push_evaluation_run_commands", runId)).isZero();
    }

    @Test
    void deletionCancelsActiveWorkAndHidesItsAuditTombstone()
            throws SQLException {
        UUID runId = UUID.randomUUID();
        UUID approvalId = UUID.randomUUID();
        Instant startedAt = Instant.parse("2026-07-28T03:30:00Z");
        insertWorking(
                runId,
                approvalId,
                RunStatus.EVALUATING,
                "CLAIMED",
                23,
                startedAt
        );

        CommandResult deleted = commands.delete(new DeleteRun(
                PROJECT_ID,
                runId,
                "auth0|deleter",
                startedAt.plusSeconds(30)
        )).block();

        assertThat(deleted).isNotNull();
        assertThat(deleted.commandType()).isEqualTo(CommandType.DELETE);
        assertThat(deleted.runStatus()).isEqualTo(RunStatus.CANCELLED);
        assertThat(deleted.jobStatus()).isEqualTo("CANCELLED");
        assertThat(deleted.checkpointRowNumber()).isEqualTo(23);
        CommandResult replayed = commands.delete(new DeleteRun(
                PROJECT_ID,
                runId,
                "auth0|deleter",
                startedAt.plusSeconds(3_600)
        )).block();
        assertThat(replayed).isNotNull();
        assertThat(replayed.disposition()).isEqualTo(Disposition.REPLAYED);
        assertThat(replayed.runStatus()).isEqualTo(deleted.runStatus());
        assertThat(replayed.jobStatus()).isEqualTo(deleted.jobStatus());
        assertThat(replayed.checkpointRowNumber())
                .isEqualTo(deleted.checkpointRowNumber());
        assertThat(replayed.occurredAt()).isEqualTo(deleted.occurredAt());
        assertThat(commands.findDeleteTarget(runId).block())
                .extracting(
                        PushEvaluationCommandPort.DeleteTarget::projectId,
                        PushEvaluationCommandPort.DeleteTarget::runId
                )
                .containsExactly(PROJECT_ID, runId);
        assertThat(text("""
                SELECT status || ':' || deleted_by || ':' ||
                       (deleted_at IS NOT NULL) || ':' ||
                       (source_expires_at <= clock_timestamp()) || ':' ||
                       (metadata_expires_at <= clock_timestamp())
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId)))
                .isEqualTo("CANCELLED:auth0|deleter:true:true:true");
        assertThat(text("""
                SELECT status || ':' ||
                       (lease_owner IS NULL AND lease_token IS NULL
                        AND lease_expires_at IS NULL)
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId))).isEqualTo("CANCELLED:true");
        assertThat(text("""
                SELECT status || ':' || revocation_reason
                  FROM push_semantic_execution_approvals
                 WHERE id = '%s'
                """.formatted(approvalId))).isEqualTo("REVOKED:USER_DELETED");
        assertThat(runs.findById(runId).block()).isNull();
        assertThat(count("push_evaluation_run_commands", runId)).isOne();
        assertThat(text("""
                SELECT command_type || ':' || reason_code
                  FROM push_evaluation_run_commands
                 WHERE run_id = '%s'
                """.formatted(runId))).isEqualTo("DELETE:USER_DELETED");
    }

    @Test
    void deletionShortensSemanticRetentionForCompletedRun()
            throws SQLException {
        UUID runId = UUID.randomUUID();
        Instant startedAt = Instant.parse("2026-07-28T03:45:00Z");
        insertTerminal(runId, startedAt);
        insertCompletedSemanticArtifacts(runId);

        CommandResult deleted = commands.delete(new DeleteRun(
                PROJECT_ID,
                runId,
                "auth0|deleter",
                startedAt.plusSeconds(60)
        )).block();

        assertThat(deleted).isNotNull();
        assertThat(deleted.commandType()).isEqualTo(CommandType.DELETE);
        assertThat(deleted.runStatus()).isEqualTo(RunStatus.COMPLETED);
        assertThat(text("""
                SELECT (run.deleted_at IS NOT NULL) || ':' ||
                       (run.source_expires_at <= clock_timestamp()) || ':' ||
                       (receipt.retention_deadline = run.source_expires_at) || ':' ||
                       (embedding.retention_deadline = run.source_expires_at)
                  FROM push_evaluation_runs run
                  JOIN push_semantic_clustering_runs receipt
                    ON receipt.run_id = run.id
                  JOIN push_semantic_content_embeddings embedding
                    ON embedding.run_id = run.id
                 WHERE run.id = '%s'
                """.formatted(runId))).isEqualTo("true:true:true:true");
        assertThat(runs.findById(runId).block()).isNull();
        assertThat(count("push_evaluation_run_commands", runId)).isOne();
    }

    @Test
    void sourceAccessExpiresAtDatabaseDeadlineBeforePhysicalCleanup()
            throws SQLException {
        UUID runId = UUID.randomUUID();
        Instant startedAt = Instant.parse("2026-07-28T03:55:00Z");
        insertTerminal(runId, startedAt);
        execute("""
                UPDATE push_evaluation_runs
                   SET source_expires_at = clock_timestamp()
                       + interval '1 hour'
                 WHERE id = '%s'
                """.formatted(runId));

        assertThat(runs.findSourceAccess(runId).block())
                .satisfies(access -> {
                    assertThat(access).isNotNull();
                    assertThat(access.sourceState())
                            .isEqualTo(SourceState.AVAILABLE);
                });

        execute("""
                UPDATE push_evaluation_runs
                   SET source_expires_at = clock_timestamp()
                       - interval '1 millisecond'
                 WHERE id = '%s'
                   AND source_artifact_uri IS NOT NULL
                """.formatted(runId));

        assertThat(runs.findSourceAccess(runId).block())
                .satisfies(access -> {
                    assertThat(access).isNotNull();
                    assertThat(access.sourceState())
                            .isEqualTo(SourceState.EXPIRED);
                });
    }

    @Test
    void retryRequiresDurableRetryWaitAndSameKeyReplaysAfterJobAdvances()
            throws Exception {
        UUID runId = UUID.randomUUID();
        UUID approvalId = UUID.randomUUID();
        Instant startedAt = Instant.parse("2026-07-28T04:00:00Z");
        insertWorking(
                runId,
                approvalId,
                RunStatus.EVALUATING,
                "RETRY_WAIT",
                37,
                startedAt
        );
        String keyHash = "b".repeat(64);
        RetryTechnicalFailure command = new RetryTechnicalFailure(
                PROJECT_ID,
                runId,
                "owner-1",
                "MANUAL_TECHNICAL_RETRY",
                keyHash,
                7L,
                "d".repeat(64),
                startedAt.plusSeconds(30).plusNanos(123_456_789)
        );
        assertThat(command.occurredAt().getNano()).isEqualTo(123_456_789);

        Instant beforeRetry = databaseClock();
        var applied = commands.retryTechnicalFailure(command).block();
        Instant afterRetry = databaseClock();

        assertThat(applied).isNotNull();
        assertThat(applied.runStatus()).isEqualTo(RunStatus.EVALUATING);
        assertThat(applied.jobStatus()).isEqualTo("QUEUED");
        assertThat(applied.checkpointRowNumber()).isEqualTo(37);
        assertThat(applied.disposition()).isEqualTo(Disposition.APPLIED);
        assertThat(applied.occurredAt())
                .isAfterOrEqualTo(beforeRetry)
                .isBeforeOrEqualTo(afterRetry);
        assertThat(text("""
                SELECT status || ':' || checkpoint_row_number || ':' ||
                       (lease_owner IS NULL AND lease_token IS NULL
                        AND lease_expires_at IS NULL)
                  FROM push_evaluation_jobs
                 WHERE run_id = '%s'
                """.formatted(runId))).isEqualTo("QUEUED:37:true");
        assertThat(text("""
                SELECT previous_status || ':' || new_status || ':' || reason_code
                  FROM push_evaluation_state_events
                 WHERE run_id = '%s'
                 ORDER BY sequence_number DESC
                 LIMIT 1
                """.formatted(runId)))
                .isEqualTo("EVALUATING:EVALUATING:MANUAL_TECHNICAL_RETRY");
        assertThat(text("""
                SELECT operation_generation || ':' || request_fingerprint
                  FROM push_evaluation_run_commands
                 WHERE run_id = '%s'
                   AND command_type = 'TECHNICAL_RETRY'
                """.formatted(runId)))
                .isEqualTo("7:" + "d".repeat(64));

        execute("""
                UPDATE push_evaluation_jobs
                   SET status = 'CLAIMED',
                       lease_owner = 'worker-2',
                       lease_token = gen_random_uuid(),
                       lease_expires_at = updated_at + interval '1 minute'
                 WHERE run_id = '%s'
                """.formatted(runId));

        var replay = commands.retryTechnicalFailure(command).block();
        assertThat(replay).isNotNull();
        assertThat(replay.disposition()).isEqualTo(Disposition.REPLAYED);
        assertThat(replay.jobStatus()).isEqualTo("QUEUED");
        assertThat(replay.checkpointRowNumber()).isEqualTo(37);
        assertThat(replay.occurredAt()).isEqualTo(applied.occurredAt());
        ObjectMapper responseMapper = new ObjectMapper().findAndRegisterModules();
        assertThat(responseMapper.writeValueAsBytes(RunCommandResponse.from(replay)))
                .isEqualTo(responseMapper.writeValueAsBytes(
                        RunCommandResponse.from(applied)
                ));
        assertThat(count("push_evaluation_run_commands", runId)).isOne();
        assertThat(count("push_evaluation_state_events", runId)).isEqualTo(4);

        StepVerifier.create(commands.retryTechnicalFailure(
                        new RetryTechnicalFailure(
                                PROJECT_ID,
                                runId,
                                "owner-1",
                                "MANUAL_TECHNICAL_RETRY",
                                "c".repeat(64),
                                startedAt.plusSeconds(40)
                        )
                ))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ResponseStatusException.class);
                    assertThat(error.getMessage())
                            .contains("TECHNICAL_RETRY_NOT_AVAILABLE");
                })
                .verify();
    }

    @Test
    void resumesFailedEvaluationWithoutResettingCheckpointAndReplaysCommand() throws SQLException {
        UUID runId = UUID.randomUUID();
        insertWorking(runId, UUID.randomUUID(), RunStatus.EVALUATING, "RETRY_WAIT", 7,
            databaseClock().minusSeconds(60));
        var row = insertActiveSemanticWork(runId, databaseClock().minusSeconds(30));
        execute("UPDATE push_evaluation_rows SET row_number=8 WHERE run_id='" + runId + "'");
        execute("UPDATE push_row_evaluations SET status='FAILED', semantic_state='FAILED', "
            + "completed_at=clock_timestamp(), failure_code='DETERMINISTIC_EVALUATION_FAILED', version=version+1 "
            + "WHERE id='" + row.rowEvaluationId() + "'");
        execute("UPDATE push_evaluation_runs SET status='FAILED', completed_at=clock_timestamp(), "
            + "failure_code='DETERMINISTIC_EVALUATION_FAILED' WHERE id='" + runId + "'");
        execute("UPDATE push_evaluation_jobs SET status='FAILED', attempt_count=3 WHERE run_id='" + runId + "'");
        execute("UPDATE push_evaluation_runs SET source_expires_at=completed_at + interval '7 days', "
            + "metadata_expires_at=completed_at + interval '30 days' WHERE id='" + runId + "'");
        var command = new RetryTechnicalFailure(PROJECT_ID, runId, "owner-1",
            "USER_TECHNICAL_RETRY", "7".repeat(64), databaseClock());
        var result = commands.retryTechnicalFailure(command).block();
        assertThat(result.runStatus()).isEqualTo(RunStatus.EVALUATING);
        assertThat(result.checkpointRowNumber()).isEqualTo(7);
        assertThat(text("SELECT (source_expires_at IS NULL) || ':' || (metadata_expires_at IS NULL) "
            + "FROM push_evaluation_runs WHERE id='" + runId + "'"))
            .isEqualTo("true:true");
        assertThat(text("SELECT status || ':' || semantic_state || ':' || (completed_at IS NULL) "
            + "FROM push_row_evaluations WHERE id='" + row.rowEvaluationId() + "'"))
            .isEqualTo("EVALUATING:RUNNING:true");
        assertThat(text("SELECT status || ':' || processed_rows || ':' || (completed_at IS NULL) "
            + "FROM push_evaluation_runs WHERE id='" + runId + "'"))
            .isEqualTo("EVALUATING:7:true");
        assertThat(text("SELECT status || ':' || attempt_count FROM push_evaluation_jobs WHERE run_id='" + runId + "'"))
            .isEqualTo("QUEUED:0");
        assertThat(commands.retryTechnicalFailure(command).block().disposition()).isEqualTo(Disposition.REPLAYED);
        StepVerifier.create(commands.retryTechnicalFailure(new RetryTechnicalFailure(
            PROJECT_ID, runId, "owner-1", "USER_TECHNICAL_RETRY", "8".repeat(64), databaseClock())))
            .expectErrorMatches(error -> error.getMessage().contains("TECHNICAL_RETRY_NOT_AVAILABLE")).verify();
    }

    @Test
    void continuationRejectsExpiredSourceAndNonTechnicalFailures() throws SQLException {
        for (boolean expired : new boolean[]{true, false}) {
            UUID runId = UUID.randomUUID();
            insertWorking(runId, UUID.randomUUID(), RunStatus.EVALUATING, "RETRY_WAIT", 7,
                databaseClock().minusSeconds(60));
            execute("UPDATE push_evaluation_runs SET status='FAILED', completed_at=clock_timestamp(), "
                + "failure_code='" + (expired ? "DETERMINISTIC_EVALUATION_FAILED" : "INVALID_INPUT") + "'"
                + (expired ? ", retention_deadline=clock_timestamp()" : "") + " WHERE id='" + runId + "'");
            execute("UPDATE push_evaluation_jobs SET status='FAILED' WHERE run_id='" + runId + "'");
            StepVerifier.create(commands.retryTechnicalFailure(new RetryTechnicalFailure(PROJECT_ID, runId,
                "owner-1", "USER_TECHNICAL_RETRY", "9".repeat(64), databaseClock())))
                .expectError(ResponseStatusException.class).verify();
            assertThat(text("SELECT status FROM push_evaluation_jobs WHERE run_id='" + runId + "'"))
                .isEqualTo("FAILED");
            assertThat(count("push_evaluation_run_commands", runId)).isZero();
        }
    }

    @Test
    void startRejectsExactRetentionBoundaryAndResolvesValidManualMapping()
            throws SQLException {
        Instant deadline = databaseClock().minusMillis(100);
        Instant uploadedAt = deadline.minusSeconds(24 * 60 * 60);
        UUID expiredRunId = UUID.randomUUID();
        insertUploaded(
                expiredRunId,
                "READY",
                READY_PREFLIGHT,
                uploadedAt,
                deadline,
                "AVAILABLE"
        );

        StepVerifier.create(runs.start(startCommit(
                        expiredRunId,
                        deadline,
                        ColumnMapping.canonical(),
                        "d"
                )))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ResponseStatusException.class);
                    ResponseStatusException response = (ResponseStatusException) error;
                    assertThat(response.getStatusCode().value()).isEqualTo(410);
                    assertThat(response.getReason()).isEqualTo("DRAFT_EXPIRED");
                })
                .verify();
        assertThat(count("push_evaluation_jobs", expiredRunId)).isZero();
        assertThat(count("push_semantic_execution_approvals", expiredRunId)).isZero();

        UUID mappingRunId = UUID.randomUUID();
        Instant mappingUploadedAt = databaseClock();
        insertUploaded(
                mappingRunId,
                "NEEDS_MAPPING",
                NEEDS_MAPPING_PREFLIGHT,
                mappingUploadedAt,
                mappingUploadedAt.plusSeconds(24 * 60 * 60),
                "AVAILABLE"
        );
        Run started = runs.start(startCommit(
                mappingRunId,
                mappingUploadedAt.plusSeconds(60),
                new ColumnMapping(
                        "recipient",
                        "segment",
                        "reason",
                        "headline",
                        "copy"
                ),
                "e"
        )).block();

        assertThat(started).isNotNull();
        assertThat(started.status()).isEqualTo(RunStatus.VALIDATING);
        assertThat(started.preflight().status()).isEqualTo(PreflightStatus.READY);
        assertThat(started.preflight().errors()).isEmpty();
        assertThat(started.preflight().inputSchema().columnMapping())
                .isEqualTo(new ColumnMapping(
                        "recipient",
                        "segment",
                        "reason",
                        "headline",
                        "copy"
                ));
        assertThat(text("""
                SELECT preflight_status || ':' ||
                       (preflight_summary_json ->> 'status')
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(mappingRunId))).isEqualTo("READY:READY");
    }

    private static void insertUploaded(
            UUID runId,
            String preflightStatus,
            String preflightJson,
            Instant uploadedAt,
            Instant retentionDeadline,
            String sourceState
    ) throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_runs (
                        id, project_id, owner_id, source_artifact_uri, source_sha256,
                        source_state, retention_deadline, draft_expires_at,
                        preflight_status, preflight_summary_json,
                        status, progress, total_rows, processed_rows,
                        created_at, uploaded_at, updated_at, run_type
                    ) VALUES (
                        '%s', '%s', 'owner-1', 'pushquality://source/%s', repeat('f', 64),
                        '%s', '%s', '%s',
                        '%s', '%s'::jsonb,
                        'UPLOADED', 0, 100, 0,
                        '%s', '%s', '%s', 'INITIAL'
                    )
                    """.formatted(
                    runId,
                    PROJECT_ID,
                    runId,
                    sourceState,
                    retentionDeadline,
                    retentionDeadline,
                    preflightStatus,
                    sqlLiteral(preflightJson),
                    uploadedAt,
                    uploadedAt,
                    uploadedAt
            ));
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_state_events (
                        id, project_id, run_id, sequence_number,
                        previous_status, new_status, reason_code,
                        actor_id, occurred_at, metadata_json
                    ) VALUES (
                        gen_random_uuid(), '%s', '%s', 1,
                        NULL, 'UPLOADED', 'UPLOAD_PREFLIGHT_COMPLETED',
                        'owner-1', '%s', '{}'
                    )
                    """.formatted(PROJECT_ID, runId, uploadedAt));
        }
    }

    private static void insertWorking(
            UUID runId,
            UUID approvalId,
            RunStatus runStatus,
            String jobStatus,
            int checkpoint,
            Instant startedAt
    ) throws SQLException {
        try (Connection connection = postgres.createConnection("")) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("""
                        INSERT INTO push_evaluation_runs (
                            id, project_id, owner_id,
                            source_artifact_uri, source_sha256, source_state,
                            retention_deadline, preflight_status, preflight_summary_json,
                            column_mapping_json, input_snapshot_json,
                            profile_id, profile_version, status, progress,
                            total_rows, processed_rows,
                            created_at, uploaded_at, started_at, updated_at,
                            run_type, input_snapshot_hash, config_fingerprint,
                            semantic_approval_id
                        ) VALUES (
                            '%s', '%s', 'owner-1',
                            'pushquality://source/%s', repeat('f', 64), 'AVAILABLE',
                            '%s', 'READY', '%s'::jsonb,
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
                            '{"schemaVersion":"push-input-snapshot-v1"}',
                            '%s', 1, '%s', 0.2,
                            100, %d,
                            '%s', '%s', '%s', '%s',
                            'INITIAL', repeat('d', 64), repeat('e', 64),
                            '%s'
                        )
                        """.formatted(
                        runId,
                        PROJECT_ID,
                        runId,
                        startedAt.plusSeconds(7 * 24 * 60 * 60),
                        sqlLiteral(READY_PREFLIGHT),
                        PROFILE_ID,
                        runStatus,
                        checkpoint,
                        startedAt.minusSeconds(10),
                        startedAt.minusSeconds(5),
                        startedAt,
                        startedAt,
                        approvalId
                ));
                statement.executeUpdate("""
                        INSERT INTO push_semantic_execution_approvals (
                            id, project_id, run_id,
                            evaluation_subject_type, evaluation_subject_id,
                            agent_name, config_fingerprint, permission_code,
                            authorized_read_scopes, authorized_write_scopes,
                            status, created_by, created_at, expires_at
                        ) VALUES (
                            '%s', '%s', '%s',
                            'BATCH_RUN', '%s',
                            'push-message-semantic-evaluator', repeat('e', 64),
                            'PUSHQUALITY_SEMANTIC_EVALUATE',
                            '["PUSHQUALITY_SEMANTIC_BATCH_READ"]',
                            '["PUSHQUALITY_SEMANTIC_STAGE_RESULTS_WRITE"]',
                            'ACTIVE', 'owner-1', '%s', '%s'
                        )
                        """.formatted(
                        approvalId,
                        PROJECT_ID,
                        runId,
                        runId,
                        startedAt,
                        startedAt.plusSeconds(7 * 24 * 60 * 60)
                ));
                String leaseColumns = "CLAIMED".equals(jobStatus)
                        ? "'worker-1', gen_random_uuid(), '%s'".formatted(
                        startedAt.plusSeconds(60)
                )
                        : "NULL, NULL, NULL";
                statement.executeUpdate("""
                        INSERT INTO push_evaluation_jobs (
                            run_id, project_id, status, checkpoint_row_number,
                            lease_owner, lease_token, lease_expires_at,
                            attempt_count, next_attempt_at, failure_code,
                            created_at, updated_at
                        ) VALUES (
                            '%s', '%s', '%s', %d,
                            %s,
                            1, '%s', 'TRANSIENT_PROVIDER_FAILURE',
                            '%s', '%s'
                        )
                        """.formatted(
                        runId,
                        PROJECT_ID,
                        jobStatus,
                        checkpoint,
                        leaseColumns,
                        startedAt,
                        startedAt,
                        startedAt
                ));
                statement.executeUpdate("""
                        INSERT INTO push_evaluation_state_events (
                            id, project_id, run_id, sequence_number,
                            previous_status, new_status, reason_code,
                            actor_id, occurred_at, metadata_json
                        ) VALUES
                            (gen_random_uuid(), '%s', '%s', 1,
                             NULL, 'UPLOADED', 'UPLOAD_PREFLIGHT_COMPLETED',
                             'owner-1', '%s', '{}'),
                            (gen_random_uuid(), '%s', '%s', 2,
                             'UPLOADED', 'VALIDATING', 'EXPLICIT_START',
                             'owner-1', '%s', '{}'),
                            (gen_random_uuid(), '%s', '%s', 3,
                             'VALIDATING', '%s', 'STAGE_PROGRESS',
                             'worker-1', '%s', '{}')
                        """.formatted(
                        PROJECT_ID,
                        runId,
                        startedAt.minusSeconds(5),
                        PROJECT_ID,
                        runId,
                        startedAt,
                        PROJECT_ID,
                        runId,
                        runStatus,
                        startedAt
                ));
                connection.commit();
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            }
        }
    }

    private static ActiveSemanticWork insertActiveSemanticWork(
            UUID runId,
            Instant startedAt
    ) throws SQLException {
        UUID originRowId = UUID.randomUUID();
        UUID sourceRowId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID rowEvaluationId = UUID.randomUUID();
        UUID batchId = UUID.randomUUID();
        UUID artifactId = UUID.randomUUID();
        UUID semanticExecutionId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        long rowNumber = scalar("""
                SELECT COALESCE(max(row_number), 0) + 1
                  FROM push_evaluation_rows
                 WHERE run_id = '%s'
                """.formatted(runId));
        execute("""
                INSERT INTO push_content_revisions (
                    id, project_id, origin_row_id, content_hash,
                    artifact_locator, content_visibility,
                    created_by, created_at, retention_deadline
                ) VALUES (
                    '%s', '%s', '%s', '%s',
                    'pushquality://cancel-test/revisions/%s', 'AVAILABLE',
                    'owner-1', '%s', '%s'
                );

                INSERT INTO push_evaluation_rows (
                    id, project_id, run_id, row_number, origin_row_id,
                    user_id_hmac, content_hash, source_state,
                    content_visibility, created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', %d, '%s',
                    '%s', '%s', 'AVAILABLE', 'AVAILABLE', '%s', '%s'
                );

                INSERT INTO push_row_evaluations (
                    id, project_id, source_run_id, root_run_id,
                    source_row_id, origin_row_id, content_revision_id,
                    revision_number, trigger, status,
                    contributes_to_batch_verdict, semantic_state,
                    profile_version, rule_version, semantic_cache_policy,
                    cache_status, attempt_count, version,
                    idempotency_key_hash, created_by, created_at, started_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s', '%s',
                    1, 'BATCH_INITIAL', 'EVALUATING', true, 'RUNNING',
                    1, 'push-rules-v1', 'BYPASS', 'BYPASSED', 1, 1,
                    '%s', 'owner-1', '%s', '%s'
                );

                INSERT INTO push_semantic_batches (
                    id, project_id, run_id, evaluation_subject_type,
                    evaluation_subject_id, artifact_id, semantic_task_type,
                    config_fingerprint, task_input_fingerprint,
                    batch_fingerprint, versions_json,
                    expected_references_json, artifact_locator,
                    artifact_plaintext_sha256, artifact_plaintext_bytes,
                    status, retention_deadline, created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', 'BATCH_RUN', '%s', '%s',
                    'CONFIGURABLE_EVALUATOR_EXECUTE', '%s', '%s', '%s',
                    '{}'::jsonb, '[{"itemRef":"evaluator:test"}]'::jsonb,
                    'pushquality://projects/%s/runs/%s/semantic/batches/%s',
                    '%s', 1, 'READY', '%s', '%s', '%s'
                );

                INSERT INTO push_semantic_stage_attempts (
                    id, row_evaluation_id, semantic_batch_id,
                    semantic_task_type, attempt_number, status,
                    model_fingerprint, prompt_version, rubric_version,
                    output_schema_version, semantic_execution_id,
                    input_fingerprint, input_tokens, output_tokens,
                    latency_millis, started_at, project_id, run_id
                ) VALUES (
                    '%s', '%s', '%s', 'CONFIGURABLE_EVALUATOR_EXECUTE',
                    1, 'RUNNING', '%s', 'prompt-v1', 'rubric-v1',
                    'schema-v1', '%s', '%s', 0, 0, 0, '%s', '%s', '%s'
                )
                """.formatted(
                revisionId,
                PROJECT_ID,
                originRowId,
                uuidHash(revisionId),
                revisionId,
                startedAt,
                startedAt.plusSeconds(7 * 24 * 60 * 60),
                sourceRowId,
                PROJECT_ID,
                runId,
                rowNumber,
                originRowId,
                uuidHash(sourceRowId),
                uuidHash(revisionId),
                startedAt,
                startedAt,
                rowEvaluationId,
                PROJECT_ID,
                runId,
                runId,
                sourceRowId,
                originRowId,
                revisionId,
                uuidHash(rowEvaluationId),
                startedAt,
                startedAt,
                batchId,
                PROJECT_ID,
                runId,
                runId,
                artifactId,
                uuidHash(batchId),
                uuidHash(artifactId),
                uuidHash(semanticExecutionId),
                PROJECT_ID,
                runId,
                artifactId,
                uuidHash(originRowId),
                startedAt.plusSeconds(7 * 24 * 60 * 60),
                startedAt,
                startedAt,
                attemptId,
                rowEvaluationId,
                batchId,
                uuidHash(UUID.randomUUID()),
                semanticExecutionId,
                uuidHash(attemptId),
                startedAt,
                PROJECT_ID,
                runId
        ));
        return new ActiveSemanticWork(attemptId, rowEvaluationId);
    }

    private static void assertSemanticWorkCancelled(
            ActiveSemanticWork work
    ) throws SQLException {
        assertThat(text("""
                SELECT status || ':' || failure_reason_code || ':' ||
                       (completed_at IS NOT NULL)
                  FROM push_semantic_stage_attempts
                 WHERE id = '%s'
                """.formatted(work.attemptId())))
                .isEqualTo("FAILED:CANCELLED:true");
        assertThat(text("""
                SELECT status || ':' || semantic_state || ':' ||
                       failure_code || ':' || (completed_at IS NOT NULL)
                  FROM push_row_evaluations
                 WHERE id = '%s'
                """.formatted(work.rowEvaluationId())))
                .isEqualTo("CANCELLED:FAILED:USER_CANCELLED:true");
    }

    private static String uuidHash(UUID value) {
        return value.toString().replace("-", "").repeat(2);
    }

    private static void insertTerminal(UUID runId, Instant startedAt) throws SQLException {
        insertWorking(
                runId,
                UUID.randomUUID(),
                RunStatus.AGGREGATING,
                "RETRY_WAIT",
                100,
                startedAt
        );
        execute("""
                UPDATE push_evaluation_jobs
                   SET status = 'COMPLETED',
                       failure_code = NULL,
                       updated_at = '%s'
                 WHERE run_id = '%s';
                UPDATE push_evaluation_runs
                   SET status = 'COMPLETED',
                       progress = 1,
                       processed_rows = total_rows,
                       completed_at = '%s',
                       updated_at = '%s'
                 WHERE id = '%s'
                """.formatted(
                startedAt.plusSeconds(30),
                runId,
                startedAt.plusSeconds(30),
                startedAt.plusSeconds(30),
                runId
        ));
    }

    private static void insertCompletedSemanticArtifacts(UUID runId)
            throws SQLException {
        execute("""
                INSERT INTO push_semantic_clustering_runs (
                    run_id, project_id, config_fingerprint, status,
                    profile_version, algorithm_version,
                    candidate_index_version, embedding_version,
                    embedding_model_digest, normalization_version,
                    threshold_version,
                    cosine_threshold, max_candidates_per_content,
                    input_fingerprint, total_rows, eligible_rows,
                    embedded_rows, clustered_rows, unique_content_count,
                    semantic_cluster_count, near_duplicate_row_count,
                    effective_variant_count, reason_counts_json,
                    completed_at, retention_deadline
                )
                SELECT id, project_id, repeat('7', 64), 'COMPLETED',
                       'semantic-cluster-profile-v1', 'union-find-v1',
                       'pgvector-hnsw-cosine-v1',
                       'mxbai-embed-large:1.0.0', repeat('8', 64),
                       'push-title-body-nfc-l2-v1',
                       'push-near-duplicate-ru-v1',
                       0.90000000, 32, repeat('6', 64), 1, 1, 1, 1,
                       1, 1, 0, 1.0, '{}'::jsonb, completed_at,
                       source_expires_at
                  FROM push_evaluation_runs
                 WHERE id = '%s';

                INSERT INTO push_semantic_content_embeddings (
                    project_id, run_id, config_fingerprint, content_hash,
                    embedding_version, embedding_model_digest,
                    normalization_version, dimensions, retention_deadline,
                    embedding
                )
                SELECT project_id, id, repeat('7', 64), repeat('c', 64),
                       'mxbai-embed-large:1.0.0', repeat('8', 64),
                       'push-title-body-nfc-l2-v1', 1024,
                       source_expires_at,
                       ARRAY(
                           SELECT 0::real
                             FROM generate_series(1, 1024)
                       )
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(runId, runId));
    }

    private static Publication standalonePublication(Instant publishedAt) {
        EvaluatorBinding binding = new EvaluatorBinding(
                "TOV_FRIENDLY_TONE",
                "TONE_OF_VOICE",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                UUID.fromString("72000000-0000-0000-0000-000000000004"),
                1,
                "a".repeat(64),
                "evaluator-version:72000000-0000-0000-0000-000000000004:1",
                "b".repeat(64),
                new PushEvaluatorPromptContracts.RuntimeConfiguration(
                    PushEvaluatorPromptContracts.RuntimeConfiguration.NUMERIC_VERSION,
                    PushEvaluatorPromptContracts.ExecutionMechanism.LLM,
                    PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM.inputs(),
                    PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_DETERMINISTIC.output(),
                    PushEvaluatorPromptContracts.FailureAction.MARK_FAILED,
                    null)
        );
        var bindings = java.util.List.of(binding);
        PublishedProfile sourceProfile = new PublishedProfile(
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
        RuntimeConfiguration runtime = RuntimeConfiguration.from(sourceProfile)
                .withEvaluatorPromptLineage(
                        EvaluatorPromptLineage.materialized(bindings, "c".repeat(64))
                );
        return new PushEvaluatorProfilePublicationCompiler().compileBindings(
                PROJECT_ID,
                PROFILE_ID,
                1,
                bindings,
                runtime,
                publishedAt
        );
    }

    private static StartCommit startCommit(
            UUID runId,
            Instant startedAt,
            ColumnMapping mapping,
            String idempotencyCharacter
    ) {
        ProfileRuntimeSnapshot runtime = new ProfileRuntimeSnapshot(
                "push-profile-run-lineage-v1",
                PROFILE_ID,
                PROFILE_FAMILY_ID,
                1,
                "push-evaluation-profile-v1",
                "a".repeat(64),
                "ADVISORY",
                "ADVISORY",
                startedAt,
                null,
                defaultPublication,
                Map.of()
        );
        return new StartCommit(
                runId,
                PROJECT_ID,
                "owner-1",
                0,
                PROFILE_ID,
                1,
                Map.of(
                        "schemaVersion", "push-input-snapshot-v4",
                        "inputSchema", new InputSchemaSnapshot(
                                "push-candidate-row-v2",
                                java.util.List.of("push_title", "push_text"),
                                java.util.List.of(),
                                mapping
                        ),
                        "profileRuntime", runtime
                ),
                "1".repeat(64),
                "2".repeat(64),
                UUID.randomUUID(),
                idempotencyCharacter.repeat(64),
                startedAt
        );
    }

    private static long count(String table, UUID runId) throws SQLException {
        return scalar("""
                SELECT count(*)
                  FROM %s
                 WHERE run_id = '%s'
                """.formatted(table, runId));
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

    private static void awaitRunCommandLockWait() throws Exception {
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
        throw new AssertionError("Run command did not wait on the locked row");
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

    private static String text(String sql) throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static String sqlLiteral(String value) {
        return value.replace("'", "''");
    }

    private record ActiveSemanticWork(
            UUID attemptId,
            UUID rowEvaluationId
    ) {
    }
}
