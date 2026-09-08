package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application
    .PushEvaluatorExecutionHistoryPort.ExecutionQuery;
import com.svedentsov.qa.pushquality.application
    .PushEvaluatorExecutionHistoryPort.FleetExecutionQuery;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts
    .OutcomeState;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.CostAttributionStatus;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-postgres")
class PostgresPushEvaluatorExecutionHistoryRepositoryTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000401"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
        "20000000-0000-0000-0000-000000000401"
    );
    private static final UUID FAMILY_ID = UUID.fromString(
        "30000000-0000-0000-0000-000000000401"
    );
    private static final UUID RUN_ID = UUID.fromString(
        "40000000-0000-0000-0000-000000000401"
    );
    private static final UUID VERSION_ID = UUID.fromString(
        "50000000-0000-0000-0000-000000000401"
    );
    private static final String CODE = "TOV_FRIENDLY_TONE";
    private static final UUID CURRENT_PROFILE_ID = UUID.fromString(
        "20000000-0000-0000-0000-000000000402"
    );
    private static final UUID CURRENT_RUN_ID = UUID.fromString(
        "40000000-0000-0000-0000-000000000402"
    );
    private static final UUID CURRENT_VERSION_ID = UUID.fromString(
        "50000000-0000-0000-0000-000000000402"
    );
    private static final UUID RATE_CARD_ID = UUID.fromString(
        "51000000-0000-0000-0000-000000000401"
    );
    private static final UUID RERUN_ROW_EVALUATION_ID = UUID.fromString(
        "70000000-0000-0000-0000-000000000403"
    );
    private static final UUID RERUN_ATTEMPT_ID = UUID.fromString(
        "80000000-0000-0000-0000-000000000403"
    );
    private static final UUID RERUN_BATCH_ID = UUID.fromString(
        "81000000-0000-0000-0000-000000000403"
    );
    private static final String CURRENT_CODE = "CLAIM_EXTRACT";
    private static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("push_evaluator_execution_history")
            .withUsername("qa")
            .withPassword("qa");

    private static PostgresPushEvaluatorExecutionHistoryRepository repository;
    private static ConnectionFactory connectionFactory;
    private static DatabaseClient database;

    @BeforeAll
    static void prepareDatabase() throws Exception {
        POSTGRES.start();
        try (Connection connection = jdbc();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                CREATE TABLE push_evaluation_profiles (
                    id UUID NOT NULL,
                    project_id UUID NOT NULL,
                    name VARCHAR(160) NOT NULL,
                    version INTEGER NOT NULL,
                    PRIMARY KEY (project_id, id, version)
                )
                """);
            statement.execute("""
                CREATE TABLE push_evaluation_runs (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    profile_id UUID NOT NULL,
                    profile_version INTEGER NOT NULL,
                    status VARCHAR(24) NOT NULL,
                    source_state VARCHAR(24) NOT NULL,
                    verdict VARCHAR(16),
                    total_rows INTEGER NOT NULL,
                    processed_rows INTEGER NOT NULL,
                    started_at TIMESTAMPTZ,
                    completed_at TIMESTAMPTZ,
                    deleted_at TIMESTAMPTZ,
                    run_type VARCHAR(24) NOT NULL DEFAULT 'INITIAL'
                )
                """);
            statement.execute("""
                CREATE TABLE push_profile_publication_snapshots (
                    project_id UUID NOT NULL,
                    profile_id UUID NOT NULL,
                    publication_snapshot_json JSONB NOT NULL,
                    PRIMARY KEY (project_id, profile_id)
                )
                """);
            statement.execute("""
                CREATE TABLE push_evaluator_profile_publications (
                    project_id UUID NOT NULL,
                    profile_id UUID NOT NULL,
                    profile_version BIGINT NOT NULL,
                    evaluator_bindings_json JSONB NOT NULL,
                    PRIMARY KEY (project_id, profile_id, profile_version)
                )
                """);
            statement.execute("""
                CREATE TABLE push_evaluation_profile_version_bindings (
                    project_id UUID NOT NULL,
                    profile_id UUID NOT NULL,
                    profile_family_id UUID NOT NULL,
                    PRIMARY KEY (project_id, profile_id)
                )
                """);
            statement.execute("""
                CREATE TABLE push_evaluation_findings (
                    project_id UUID NOT NULL,
                    run_id UUID NOT NULL,
                    rule_code VARCHAR(120) NOT NULL
                )
                """);
            statement.execute("""
                CREATE TABLE push_evaluation_rows (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    run_id UUID NOT NULL,
                    display_metrics_json JSONB NOT NULL
                )
                """);
            statement.execute("""
                CREATE TABLE push_row_evaluations (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    source_run_id UUID NOT NULL,
                    execution_kind VARCHAR(40)
                )
                """);
            statement.execute("""
                CREATE TABLE push_semantic_batches (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    run_id UUID NOT NULL,
                    expected_references_json JSONB NOT NULL
                )
                """);
            statement.execute("""
                CREATE TABLE push_semantic_stage_attempts (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    run_id UUID NOT NULL,
                    row_evaluation_id UUID NOT NULL,
                    semantic_batch_id UUID NOT NULL,
                    semantic_task_type VARCHAR(40) NOT NULL,
                    status VARCHAR(32) NOT NULL,
                    prompt_version VARCHAR(160) NOT NULL,
                    input_tokens INTEGER NOT NULL,
                    output_tokens INTEGER NOT NULL,
                    latency_millis BIGINT NOT NULL,
                    started_at TIMESTAMPTZ NOT NULL,
                    completed_at TIMESTAMPTZ
                )
                """);
            statement.execute("""
                CREATE TABLE push_semantic_llm_exchanges (
                    attempt_id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    run_id UUID NOT NULL,
                    provider_name VARCHAR(120),
                    token_usage_confirmed BOOLEAN NOT NULL DEFAULT FALSE,
                    input_tokens INTEGER,
                    output_tokens INTEGER,
                    model_name VARCHAR(160) NOT NULL,
                    request_text TEXT NOT NULL,
                    response_text TEXT,
                    unavailable_reason VARCHAR(80)
                )
                """);
            statement.execute("""
                CREATE TABLE push_evaluator_quality_rate_card_versions (
                    id UUID PRIMARY KEY,
                    provider VARCHAR(120) NOT NULL,
                    model VARCHAR(200) NOT NULL,
                    currency CHAR(3) NOT NULL,
                    input_token_rate NUMERIC(30, 12) NOT NULL,
                    output_token_rate NUMERIC(30, 12) NOT NULL,
                    effective_from TIMESTAMPTZ NOT NULL,
                    effective_until TIMESTAMPTZ
                )
                """);
            statement.execute("""
                CREATE TABLE push_evaluator_quality_attempt_attributions (
                    project_id UUID NOT NULL,
                    run_id UUID NOT NULL,
                    attempt_id UUID NOT NULL,
                    evaluator_version_id UUID NOT NULL,
                    attribution_status VARCHAR(24) NOT NULL,
                    allocation_method VARCHAR(80),
                    allocation_fraction NUMERIC(20, 16),
                    provider VARCHAR(120) NOT NULL,
                    model VARCHAR(200) NOT NULL,
                    currency CHAR(3) NOT NULL,
                    rate_card_version_id UUID,
                    PRIMARY KEY (project_id, run_id, attempt_id,
                                 evaluator_version_id)
                )
                """);
            statement.execute("""
                CREATE TABLE push_evaluator_quality_attempt_members (
                    project_id UUID NOT NULL,
                    run_id UUID NOT NULL,
                    attempt_id UUID NOT NULL,
                    evaluator_version_id UUID NOT NULL,
                    allocation_method VARCHAR(80) NOT NULL,
                    allocation_fraction NUMERIC(20, 16) NOT NULL,
                    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                    PRIMARY KEY (project_id, run_id, attempt_id,
                                 evaluator_version_id)
                )
                """);
            // Historical rows have no V788 manifest; additive read tables remain empty.
            statement.execute("""
                ALTER TABLE push_evaluation_rows ADD COLUMN source_state TEXT NOT NULL DEFAULT 'AVAILABLE';
                CREATE TABLE push_evaluator_quality_attempt_subjects (
                    project_id UUID, run_id UUID, attempt_id UUID, semantic_batch_id UUID, subjects_json JSONB);
                CREATE TABLE push_evaluator_quality_attempt_results (
                    project_id UUID, run_id UUID, attempt_id UUID, stage_result_id UUID, members_json JSONB);
                """);
            fixture(statement);
        }
        ConnectionFactory connections = ConnectionFactories.get(
            "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                + POSTGRES.getPassword() + "@" + POSTGRES.getHost()
                + ":" + POSTGRES.getMappedPort(5432) + "/"
                + POSTGRES.getDatabaseName()
        );
        connectionFactory = connections;
        database = DatabaseClient.create(connections);
        repository = new PostgresPushEvaluatorExecutionHistoryRepository(
            database,
            new ObjectMapper().findAndRegisterModules()
        );
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void mixedCursorMergesRealSqlSourcesWithoutChangingProfileOrFleetHistory() throws Exception {
        var original = repository.find(PROJECT_ID, CURRENT_CODE, CURRENT_RUN_ID).block();
        Instant time = original.startedAt();
        UUID failed = UUID.fromString("f0000000-0000-0000-0000-000000000401");
        UUID expired = UUID.fromString("e0000000-0000-0000-0000-000000000401");
        UUID retry = UUID.fromString("d0000000-0000-0000-0000-000000000401");
        UUID deleted = UUID.fromString("c0000000-0000-0000-0000-000000000401");
        // This fixture exercises the real mixed read queries. V777 lifecycle/DDL
        // is separately exercised by the operational repository test, not imitated here.
        try (var connection = jdbc(); var sql = connection.createStatement()) {
            sql.execute("ALTER TABLE push_evaluation_runs ALTER COLUMN profile_id DROP NOT NULL, ALTER COLUMN profile_version DROP NOT NULL");
            sql.execute("""
                CREATE TABLE push_evaluator_test_runs(id UUID PRIMARY KEY, project_id UUID, evaluator_code TEXT,
                    evaluator_version_id UUID, execution_material JSONB, dataset_id UUID, dataset_revision_id UUID,
                    dataset_purpose TEXT, status TEXT, parent_run_id UUID, attempt INTEGER, item_count INTEGER,
                    created_at TIMESTAMPTZ, completed_at TIMESTAMPTZ);
                CREATE TABLE push_evaluator_test_run_items(project_id UUID, run_id UUID, status TEXT, started_at TIMESTAMPTZ);
                """);
            for (UUID id : java.util.List.of(failed, expired, retry, deleted)) {
                String status = id.equals(retry) ? "PREPARING" : id.equals(expired) ? "COMPLETED" : "FAILED";
                sql.execute("""
                    INSERT INTO push_evaluator_test_runs VALUES('%s','%s','%s','%s',
                        '{"bindings":[{"evaluatorVersion":1}],"private":"DO_NOT_EXPOSE"}',
                        '%s','%s','REGRESSION','%s',%s,%s,1,'%s',%s);
                    INSERT INTO push_evaluator_test_run_items VALUES('%s','%s','%s',NULL);
                    """.formatted(id, PROJECT_ID, CURRENT_CODE, id.equals(retry) ? VERSION_ID : CURRENT_VERSION_ID,
                    PROFILE_ID, FAMILY_ID, status, id.equals(retry) ? "'" + failed + "'" : "NULL", id.equals(retry) ? 2 : 1,
                    time, id.equals(retry) ? "NULL" : "'" + time.plusSeconds(1) + "'", PROJECT_ID, id,
                    id.equals(retry) ? "QUEUED" : status));
            }
            for (UUID id : java.util.List.of(expired, deleted)) {
                sql.execute("""
                    INSERT INTO push_evaluation_runs(id,project_id,status,source_state,total_rows,processed_rows,started_at,deleted_at)
                    VALUES('%s','%s','COMPLETED','EXPIRED',1,1,'%s',%s)
                    """.formatted(id, PROJECT_ID, time.plusSeconds(1), id.equals(deleted) ? "'" + time.plusSeconds(2) + "'" : "NULL"));
            }
        }
        var projects = org.mockito.Mockito.mock(com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer.class);
        var permissions = org.mockito.Mockito.mock(com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort.class);
        org.mockito.Mockito.when(projects.requireProjectAccess(PROJECT_ID))
            .thenReturn(reactor.core.publisher.Mono.just(org.mockito.Mockito.mock(com.svedentsov.qa.pushquality.application.port.identity.PushActor.class)));
        org.mockito.Mockito.when(permissions.require(com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROFILE_READ))
            .thenReturn(reactor.core.publisher.Mono.empty());
        var service = new com.svedentsov.qa.pushquality.application.PushEvaluatorHistoryService(projects, permissions, repository,
            new PostgresPushEvaluatorDiagnosticHistoryRepository(database), new org.springframework.r2dbc.connection.R2dbcTransactionManager(connectionFactory));
        var first = service.list(new com.svedentsov.qa.pushquality.application.PushEvaluatorHistoryService.Request(
            PROJECT_ID, CURRENT_CODE, null, null, null, null, null, null, null, null, null, 2)).block();
        assertThat(first.items()).extracting(row -> row.runId()).containsExactly(failed, expired);
        assertThat(first.items().getFirst().diagnosticRun().startedAt()).isNull();
        assertThat(first.items().getFirst().status()).isEqualTo("FAILED");
        assertThat(first.items().get(1).diagnosticRun().sourceState()).isEqualTo("EXPIRED");
        assertThat(first.items()).allSatisfy(row -> assertThat(row.profileExecution()).isNull());
        var second = service.list(new com.svedentsov.qa.pushquality.application.PushEvaluatorHistoryService.Request(
            PROJECT_ID, CURRENT_CODE, null, null, null, null, null, null, null, null, first.nextCursor(), 2)).block();
        assertThat(second.items()).extracting(row -> row.runId()).containsExactly(retry, CURRENT_RUN_ID);
        assertThat(second.nextCursor()).isNull();
        assertThat(second.items().getFirst().diagnosticRun().parentRunId()).isEqualTo(failed);
        assertThat(second.items().getFirst().diagnosticRun().attempt()).isEqualTo(2);
        assertThat(second.items().get(1).profileExecution()).isEqualTo(original);
        assertThat(new ObjectMapper().findAndRegisterModules().writeValueAsString(first)).doesNotContain("DO_NOT_EXPOSE", "executionMaterial", "inputValues");
        var exact = service.list(new com.svedentsov.qa.pushquality.application.PushEvaluatorHistoryService.Request(
            PROJECT_ID, CURRENT_CODE, 1, CURRENT_VERSION_ID, null, null, null, null, time, time.plusSeconds(1), null, 25)).block();
        assertThat(exact.items()).extracting(row -> row.runId()).containsExactly(failed, expired, CURRENT_RUN_ID);
        assertThat(repository.list(new ExecutionQuery(PROJECT_ID, CURRENT_CODE, null, null, null, null, null, null, null, null, null, 25))
            .collectList().block()).containsExactly(original);
        assertThat(repository.listFleet(new FleetExecutionQuery(PROJECT_ID, time.minusSeconds(60), time.plusSeconds(60), "ALL", 8, 100))
            .collectList().block()).noneSatisfy(row -> assertThat(java.util.List.of(failed, expired, retry, deleted)).contains(row.runId()));
        var diagnostic = new PostgresPushEvaluatorDiagnosticHistoryRepository(database);
        assertThat(diagnostic.list(new com.svedentsov.qa.pushquality.application.PushEvaluatorDiagnosticHistoryPort.Query(
            UUID.randomUUID(), CURRENT_CODE, null, null, null, null, null, null, null, null, 25)).collectList().block()).isEmpty();
        assertThat(diagnostic.list(new com.svedentsov.qa.pushquality.application.PushEvaluatorDiagnosticHistoryPort.Query(
            PROJECT_ID, "OTHER_CHECK", null, null, null, null, null, null, null, null, 25)).collectList().block()).isEmpty();
        assertThat(diagnostic.list(new com.svedentsov.qa.pushquality.application.PushEvaluatorDiagnosticHistoryPort.Query(
            PROJECT_ID, CURRENT_CODE, null, UUID.randomUUID(), null, null, null, null, null, null, 25)).collectList().block()).isEmpty();
    }

    @Test
    void readsExactPinnedEvaluatorAndSafeAggregatedRunOutcome() {
        var rows = repository.list(new ExecutionQuery(
            PROJECT_ID,
            CODE,
            2,
            "COMPLETED",
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            25
        )).collectList().block();

        assertThat(rows).singleElement().satisfies(row -> {
            assertThat(row.evaluatorVersionId()).isEqualTo(VERSION_ID);
            assertThat(row.evaluatorVersion()).isEqualTo(2);
            assertThat(row.profileFamilyId()).isEqualTo(FAMILY_ID);
            assertThat(row.findingCount()).isEqualTo(1);
            assertThat(row.semanticAttemptCount()).isEqualTo(1);
            assertThat(row.inputTokens()).isEqualTo(11);
            assertThat(row.outputTokens()).isEqualTo(7);
            assertThat(row.outcomeState()).isEqualTo(
                OutcomeState.VIOLATIONS_FOUND
            );
            assertThat(row.sharedSemanticTrace()).isFalse();
            assertThat(row.usageAttribution().status())
                .isEqualTo(CostAttributionStatus.EXACT);
            assertThat(row.usageAttribution().attributedCost())
                .isEqualByComparingTo("0.0000305");
            assertThat(row.usageAttribution().lineage()).singleElement()
                .satisfies(lineage -> {
                    assertThat(lineage.provider()).isEqualTo("OLLAMA");
                    assertThat(lineage.model()).isEqualTo("gpt-oss:20b");
                    assertThat(lineage.currency()).isEqualTo("USD");
                    assertThat(lineage.rateCardVersionId())
                        .isEqualTo(RATE_CARD_ID);
                });
            assertThat(row.sourceState()).isEqualTo("AVAILABLE");
            assertThat(row.runHref()).contains(RUN_ID.toString());
        });
        assertThat(repository.findAttemptLineage(
            PROJECT_ID,
            RUN_ID,
            VERSION_ID
        ).collectList().block()).hasSize(1);
    }

    @Test
    void readsExactVisibleLlmRequestAndFinalResponse() {
        var exchanges = repository.findLlmExchanges(
            PROJECT_ID,
            CODE,
            RUN_ID
        ).collectList().block();

        assertThat(exchanges).singleElement().satisfies(exchange -> {
            assertThat(exchange.model()).isEqualTo("gpt-oss:20b");
            assertThat(exchange.promptVersion()).isEqualTo("prompt-v2");
            assertThat(exchange.llmRequestText())
                .contains("[system]", "[user]", "Проверь текст");
            assertThat(exchange.llmResponseText())
                .isEqualTo("{\"violations\":[]}");
            assertThat(exchange.unavailableReason()).isNull();
        });
    }

    @Test
    void readsCurrentV1PublicationWithoutLegacySnapshot() {
        var rows = repository.list(new ExecutionQuery(
            PROJECT_ID,
            CURRENT_CODE,
            1,
            "COMPLETED",
            null,
            CURRENT_PROFILE_ID,
            CURRENT_RUN_ID,
            null,
            null,
            null,
            null,
            25
        )).collectList().block();

        assertThat(rows).singleElement().satisfies(row -> {
            assertThat(row.evaluatorVersionId()).isEqualTo(CURRENT_VERSION_ID);
            assertThat(row.evaluatorCode()).isEqualTo(CURRENT_CODE);
            assertThat(row.mechanisms()).containsExactly("LLM");
            assertThat(row.semanticAttemptCount()).isEqualTo(1);
            assertThat(row.latestSemanticAttemptId()).isNotNull();
        });

        assertThat(repository.findLlmExchanges(
            PROJECT_ID,
            CURRENT_CODE,
            CURRENT_RUN_ID
        ).collectList().block()).singleElement().satisfies(exchange -> {
            assertThat(exchange.taskType()).isEqualTo(CURRENT_CODE);
            assertThat(exchange.llmRequestText()).contains("Проверь утверждения");
            assertThat(exchange.llmResponseText()).contains("claims");
        });
    }

    @Test
    void doesNotExposeRetiredRecipientLeakageEvaluatorForCurrentRun() {
        var rows = repository.list(new ExecutionQuery(
            PROJECT_ID,
            "RECIPIENT_ID_EXPOSED",
            null,
            "COMPLETED",
            null,
            CURRENT_PROFILE_ID,
            CURRENT_RUN_ID,
            null,
            null,
            null,
            null,
            25
        )).collectList().block();

        assertThat(rows).isEmpty();
    }

    @Test
    void exposesStoredLlmExchangeForFormerDAndRAndSAndCustomCodes() {
        Map<String, String> expectedMechanisms = Map.of(
            "TOV_TITLE_LENGTH", "DETERMINISTIC",
            "TOV_COUNTRY_CONTEXT", "DETERMINISTIC",
            "TOV_FRIENDLY_TONE", "LLM",
            "CUSTOM_BRAND_VOICE", "LLM"
        );
        Map<String, String> expectedFamilies = Map.of(
            "TOV_TITLE_LENGTH", "LENGTH",
            "TOV_COUNTRY_CONTEXT", "COUNTRY",
            "TOV_FRIENDLY_TONE", "STYLE",
            "CUSTOM_BRAND_VOICE", "CUSTOM_FAMILY"
        );

        expectedMechanisms.forEach((code, expectedMechanism) -> {
            var rows = repository.list(new ExecutionQuery(
                PROJECT_ID,
                code,
                1,
                "COMPLETED",
                null,
                CURRENT_PROFILE_ID,
                CURRENT_RUN_ID,
                null,
                null,
                null,
                null,
                25
            )).collectList().block();

            assertThat(rows).singleElement().satisfies(row -> {
                assertThat(row.mechanisms())
                    .containsExactly(expectedMechanism);
                assertThat(row.familyCode()).isEqualTo(
                    expectedFamilies.get(code)
                );
                assertThat(row.semanticAttemptCount()).isEqualTo(1);
                assertThat(row.sharedSemanticTrace()).isFalse();
                assertThat(row.outcomeState()).isEqualTo(
                    "CUSTOM_BRAND_VOICE".equals(code)
                        ? OutcomeState.SCORED
                        : OutcomeState.NO_VIOLATIONS
                );
                if ("CUSTOM_BRAND_VOICE".equals(code)) {
                    assertThat(row.resultSchemaVersion()).isEqualTo(
                        "push-evaluator-result-envelope-v2"
                    );
                    assertThat(row.averageScore()).isEqualByComparingTo(
                        "0.666667"
                    );
                    assertThat(row.scoreCoverage()).isEqualByComparingTo(
                        "1"
                    );
                }
            });

            assertThat(repository.findLlmExchanges(
                PROJECT_ID,
                code,
                CURRENT_RUN_ID
            ).collectList().block()).singleElement().satisfies(exchange -> {
                assertThat(exchange.taskType())
                    .isEqualTo("CONFIGURABLE_EVALUATOR_EXECUTE");
                assertThat(exchange.llmRequestText())
                    .isEqualTo("request for " + code);
                assertThat(exchange.llmResponseText())
                    .isEqualTo("{\"outcome\":\"COMPLIANT\","
                        + "\"code\":\"" + code + "\"}");
            });
        });
    }

    @Test
    void fleetRunScopeSeparatesBatchRunsFromRowCorrections() {
        Instant from = Instant.parse("2026-08-01T00:00:00Z");
        Instant asOf = Instant.parse("2026-09-01T00:00:00Z");

        var batch = repository.listFleet(new FleetExecutionQuery(
            PROJECT_ID, from, asOf, "BATCH", 8, 100
        )).collectList().block();
        var corrections = repository.listFleet(new FleetExecutionQuery(
            PROJECT_ID, from, asOf, "CORRECTIONS", 8, 100
        )).collectList().block();
        var all = repository.listFleet(new FleetExecutionQuery(
            PROJECT_ID, from, asOf, "ALL", 8, 100
        )).collectList().block();

        assertThat(batch).isNotEmpty().allSatisfy(row ->
            assertThat(row.runId()).isEqualTo(RUN_ID)
        );
        assertThat(corrections).isNotEmpty().allSatisfy(row ->
            assertThat(row.runId()).isEqualTo(CURRENT_RUN_ID)
        );
        assertThat(all).extracting(row -> row.runId())
            .contains(RUN_ID, CURRENT_RUN_ID);
    }

    @Test
    void attemptLineageUsesExactReservedMembersAndNeverGuessesRowsFromOpaqueReferences() throws Exception {
        UUID attempt = UUID.fromString("80000000-0000-0000-0000-000000000401");
        UUID sharedVersion = UUID.fromString("50000000-0000-0000-0000-000000000499");
        try (Connection connection = jdbc(); Statement statement = connection.createStatement()) {
            statement.execute("""
                INSERT INTO push_evaluator_quality_attempt_members(
                    project_id, run_id, attempt_id, evaluator_version_id,
                    allocation_method, allocation_fraction
                ) VALUES ('%s', '%s', '%s', '%s', 'EQUAL_BY_BOUND_EVALUATOR_V1', 0.5)
                """.formatted(PROJECT_ID, RUN_ID, attempt, sharedVersion));
            try {
                var lineage = repository.findAttemptLineage(PROJECT_ID, RUN_ID, VERSION_ID)
                    .collectList().block();
                assertThat(lineage).singleElement().satisfies(value -> {
                    assertThat(value.attemptId()).isEqualTo(attempt);
                    assertThat(value.members()).extracting(member -> member.evaluatorVersionId())
                        .containsExactly(VERSION_ID, sharedVersion);
                    assertThat(value.rowResultLineageStatus()).isEqualTo("UNAVAILABLE");
                    assertThat(value.unavailableReason()).isEqualTo("ROW_RESULT_MEMBERS_NOT_PERSISTED");
                });
                assertThat(repository.findAttemptLineage(PROJECT_ID, RUN_ID, sharedVersion)
                    .collectList().block()).isEqualTo(lineage);
                assertThat(repository.findAttemptLineage(UUID.randomUUID(), RUN_ID, VERSION_ID)
                    .collectList().block()).isEmpty();
                assertThat(repository.findAttemptLineage(PROJECT_ID, CURRENT_RUN_ID, VERSION_ID)
                    .collectList().block()).isEmpty();
                assertThat(repository.findAttemptLineage(PROJECT_ID, RUN_ID, UUID.randomUUID())
                    .collectList().block()).isEmpty();
            } finally {
                statement.execute("DELETE FROM push_evaluator_quality_attempt_members "
                    + "WHERE evaluator_version_id = '" + sharedVersion + "'");
            }
        }
    }

    private static void fixture(Statement statement) throws Exception {
        Instant started = Instant.parse("2026-08-05T12:00:00Z");
        statement.execute("""
            INSERT INTO push_evaluator_quality_rate_card_versions(
                id, provider, model, currency, input_token_rate,
                output_token_rate, effective_from, effective_until
            ) VALUES (
                '%s', 'OLLAMA', 'gpt-oss:20b', 'USD', 1.5, 2.0,
                '2026-01-01T00:00:00Z', NULL
            )
            """.formatted(RATE_CARD_ID));
        String payload = """
            {"resolvedEvaluators":[
              {"evaluatorCode":"TOV_FRIENDLY_TONE","familyCode":"STYLE",
               "mechanisms":["SEMANTIC"],"versionBinding":{"evaluatorVersionId":"%s","evaluatorVersion":2}},
              {"evaluatorCode":"TOV_POLITE_TONE","familyCode":"STYLE",
               "mechanisms":["SEMANTIC"],"versionBinding":{"evaluatorVersionId":"60000000-0000-0000-0000-000000000401","evaluatorVersion":1}}
            ]}
            """.formatted(VERSION_ID).replace("'", "''");
        UUID rowEvaluation = UUID.fromString(
            "70000000-0000-0000-0000-000000000401"
        );
        UUID attempt = UUID.fromString(
            "80000000-0000-0000-0000-000000000401"
        );
        UUID batch = UUID.fromString(
            "81000000-0000-0000-0000-000000000401"
        );
        UUID currentRowEvaluation = UUID.fromString(
            "70000000-0000-0000-0000-000000000402"
        );
        UUID currentAttempt = UUID.fromString(
            "80000000-0000-0000-0000-000000000402"
        );
        UUID currentBatch = UUID.fromString(
            "81000000-0000-0000-0000-000000000402"
        );
        statement.execute("""
            INSERT INTO push_evaluation_profiles(id, project_id, name, version)
            VALUES ('%s', '%s', 'Профиль ToV', 3)
            """.formatted(PROFILE_ID, PROJECT_ID));
        statement.execute("""
            INSERT INTO push_evaluation_profile_version_bindings(
                project_id, profile_id, profile_family_id
            ) VALUES ('%s', '%s', '%s')
            """.formatted(PROJECT_ID, PROFILE_ID, FAMILY_ID));
        statement.execute("""
            INSERT INTO push_profile_publication_snapshots(
                project_id, profile_id, publication_snapshot_json
            ) VALUES ('%s', '%s', '%s'::jsonb)
            """.formatted(PROJECT_ID, PROFILE_ID, payload));
        statement.execute("""
            INSERT INTO push_evaluation_runs(
                id, project_id, profile_id, profile_version, status, source_state, verdict,
                total_rows, processed_rows, started_at, completed_at
            ) VALUES ('%s', '%s', '%s', 3, 'COMPLETED', 'AVAILABLE', 'REVIEW',
                10, 10, '%s', '%s')
            """.formatted(
            RUN_ID,
            PROJECT_ID,
            PROFILE_ID,
            started,
            started.plusMillis(450)
        ));
        statement.execute("""
            INSERT INTO push_evaluation_findings(project_id, run_id, rule_code)
            VALUES ('%s', '%s', '%s')
            """.formatted(PROJECT_ID, RUN_ID, CODE));
        statement.execute("""
            INSERT INTO push_row_evaluations(id, project_id, source_run_id)
            VALUES ('%s', '%s', '%s')
            """.formatted(rowEvaluation, PROJECT_ID, RUN_ID));
        statement.execute("""
            INSERT INTO push_semantic_batches(
                id, project_id, run_id, expected_references_json
            ) VALUES (
                '%s', '%s', '%s',
                '[{"itemRef":"opaque:must-not-identify-evaluator"}]'::jsonb
            )
            """.formatted(batch, PROJECT_ID, RUN_ID));
        statement.execute("""
            INSERT INTO push_semantic_stage_attempts(
                id, project_id, run_id, row_evaluation_id,
                semantic_batch_id, semantic_task_type, status,
                prompt_version, input_tokens, output_tokens,
                latency_millis, started_at, completed_at
            ) VALUES ('%s', '%s', '%s', '%s', '%s',
                'CONFIGURABLE_EVALUATOR_EXECUTE', 'COMPLETED',
                'prompt-v2', 11, 7, 321, '%s', '%s')
            """.formatted(
            attempt,
            PROJECT_ID,
            RUN_ID,
            rowEvaluation,
            batch,
            started,
            started.plusMillis(321)
        ));
        statement.execute("""
            INSERT INTO push_semantic_llm_exchanges(
                attempt_id, project_id, run_id, provider_name, model_name,
                token_usage_confirmed, input_tokens, output_tokens,
                request_text, response_text, unavailable_reason
            ) VALUES ('%s', '%s', '%s', 'OLLAMA', 'gpt-oss:20b',
                TRUE, 11, 7,
                E'[system]\\nПроверь push\\n\\n[user]\\nПроверь текст',
                '{"violations":[]}', NULL)
            """.formatted(attempt, PROJECT_ID, RUN_ID));
        insertAttribution(statement, RUN_ID, attempt, VERSION_ID);
        statement.execute("""
            INSERT INTO push_row_evaluations(
                id, project_id, source_run_id, execution_kind
            ) VALUES ('%s', '%s', '%s', 'EVALUATOR_RERUN')
            """.formatted(RERUN_ROW_EVALUATION_ID, PROJECT_ID, RUN_ID));
        statement.execute("""
            INSERT INTO push_semantic_batches(
                id, project_id, run_id, expected_references_json
            ) VALUES (
                '%s', '%s', '%s',
                '[{"itemRef":"opaque:rerun-attempt"}]'::jsonb
            )
            """.formatted(RERUN_BATCH_ID, PROJECT_ID, RUN_ID));
        statement.execute("""
            INSERT INTO push_semantic_stage_attempts(
                id, project_id, run_id, row_evaluation_id,
                semantic_batch_id, semantic_task_type, status,
                prompt_version, input_tokens, output_tokens,
                latency_millis, started_at, completed_at
            ) VALUES ('%s', '%s', '%s', '%s', '%s',
                'CONFIGURABLE_EVALUATOR_EXECUTE', 'COMPLETED',
                'rerun-prompt-v2', 9000, 700, 9000, '%s', '%s')
            """.formatted(
            RERUN_ATTEMPT_ID,
            PROJECT_ID,
            RUN_ID,
            RERUN_ROW_EVALUATION_ID,
            RERUN_BATCH_ID,
            started.plusSeconds(2),
            started.plusSeconds(3)
        ));
        statement.execute("""
            INSERT INTO push_semantic_llm_exchanges(
                attempt_id, project_id, run_id, provider_name, model_name,
                token_usage_confirmed, input_tokens, output_tokens,
                request_text, response_text, unavailable_reason
            ) VALUES ('%s', '%s', '%s', 'OLLAMA', 'gpt-oss:20b',
                TRUE, 9000, 700, 'rerun request', '{"rerun":true}', NULL)
            """.formatted(RERUN_ATTEMPT_ID, PROJECT_ID, RUN_ID));
        insertAttribution(
            statement,
            RUN_ID,
            RERUN_ATTEMPT_ID,
            VERSION_ID
        );
        statement.execute("""
            INSERT INTO push_evaluation_profiles(id, project_id, name, version)
            VALUES ('%s', '%s', 'Текущий профиль', 1)
            """.formatted(CURRENT_PROFILE_ID, PROJECT_ID));
        statement.execute("""
            INSERT INTO push_evaluation_profile_version_bindings(
                project_id, profile_id, profile_family_id
            ) VALUES ('%s', '%s', '%s')
            """.formatted(PROJECT_ID, CURRENT_PROFILE_ID, FAMILY_ID));
        statement.execute("""
            INSERT INTO push_evaluator_profile_publications(
                project_id, profile_id, profile_version,
                evaluator_bindings_json
            ) VALUES (
                '%s', '%s', 1,
                '[{"evaluatorCode":"%s","familyCode":"CONTENT_CLAIMS",
                   "taskType":"CLAIM_EXTRACT","evaluatorVersionId":"%s",
                   "evaluatorVersion":1,"definitionDigest":"%s",
                   "executionConfiguration":{"mechanism":"LLM"}},
                  {"evaluatorCode":"TOV_TITLE_LENGTH","familyCode":"LENGTH",
                   "taskType":"CONFIGURABLE_EVALUATOR_EXECUTE",
                   "evaluatorVersionId":"50000000-0000-0000-0000-000000000411",
                   "evaluatorVersion":1,"definitionDigest":"%s",
                   "executionConfiguration":{"mechanism":"DETERMINISTIC"}},
                  {"evaluatorCode":"TOV_COUNTRY_CONTEXT","familyCode":"COUNTRY",
                   "taskType":"CONFIGURABLE_EVALUATOR_EXECUTE",
                   "evaluatorVersionId":"50000000-0000-0000-0000-000000000412",
                   "evaluatorVersion":1,"definitionDigest":"%s",
                   "executionConfiguration":{"mechanism":"DETERMINISTIC"}},
                  {"evaluatorCode":"TOV_FRIENDLY_TONE","familyCode":"STYLE",
                   "taskType":"CONFIGURABLE_EVALUATOR_EXECUTE",
                   "evaluatorVersionId":"50000000-0000-0000-0000-000000000413",
                   "evaluatorVersion":1,"definitionDigest":"%s",
                   "executionConfiguration":{"mechanism":"LLM"}},
                  {"evaluatorCode":"CUSTOM_BRAND_VOICE","familyCode":"CUSTOM_FAMILY",
                   "taskType":"CONFIGURABLE_EVALUATOR_EXECUTE",
                   "evaluatorVersionId":"50000000-0000-0000-0000-000000000414",
                   "evaluatorVersion":1,"definitionDigest":"%s",
                   "executionConfiguration":{"mechanism":"LLM",
                     "output":{"schemaVersion":"configurable-evaluator-score-v2"}}}]'::jsonb
            )
            """.formatted(
            PROJECT_ID, CURRENT_PROFILE_ID, CURRENT_CODE,
            CURRENT_VERSION_ID, "d".repeat(64), "1".repeat(64),
            "2".repeat(64), "3".repeat(64), "4".repeat(64)
        ));
        statement.execute("""
            INSERT INTO push_evaluation_runs(
                id, project_id, profile_id, profile_version, status,
                source_state, verdict, total_rows, processed_rows,
                started_at, completed_at, deleted_at, run_type
            ) VALUES (
                '%s', '%s', '%s', 1, 'COMPLETED', 'AVAILABLE', 'PASS',
                1, 1, '%s', '%s', NULL, 'ROW_CORRECTION'
            )
            """.formatted(
            CURRENT_RUN_ID, PROJECT_ID, CURRENT_PROFILE_ID,
            started.plusSeconds(20), started.plusSeconds(22)
        ));
        statement.execute("""
            INSERT INTO push_evaluation_rows(
                id, project_id, run_id, display_metrics_json
            ) VALUES (
                '42000000-0000-0000-0000-000000000402',
                '%s', '%s',
                '{"evaluatorResults":[{
                  "evaluatorCode":"CUSTOM_BRAND_VOICE",
                  "resultSchemaVersion":"push-evaluator-result-envelope-v2",
                  "status":"COMPLETED","applicability":"APPLICABLE",
                  "executionStatus":"COMPLETED",
                  "rawScore":0.66666666666666666667
                }]}'::jsonb
            )
            """.formatted(PROJECT_ID, CURRENT_RUN_ID));
        statement.execute("""
            INSERT INTO push_row_evaluations(
                id, project_id, source_run_id
            ) VALUES ('%s', '%s', '%s')
            """.formatted(currentRowEvaluation, PROJECT_ID, CURRENT_RUN_ID));
        statement.execute("""
            INSERT INTO push_semantic_batches(
                id, project_id, run_id, expected_references_json
            ) VALUES (
                '%s', '%s', '%s',
                '[{"itemRef":"row:claim-extract"}]'::jsonb
            )
            """.formatted(
            currentBatch, PROJECT_ID, CURRENT_RUN_ID
        ));
        statement.execute("""
            INSERT INTO push_semantic_stage_attempts(
                id, project_id, run_id, row_evaluation_id,
                semantic_batch_id, semantic_task_type, status,
                prompt_version, input_tokens, output_tokens,
                latency_millis, started_at, completed_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s',
                'CLAIM_EXTRACT', 'COMPLETED', 'claim-v1',
                9, 4, 120, '%s', '%s'
            )
            """.formatted(
            currentAttempt, PROJECT_ID, CURRENT_RUN_ID,
            currentRowEvaluation, currentBatch,
            started.plusSeconds(20), started.plusSeconds(21)
        ));
        statement.execute("""
            INSERT INTO push_semantic_llm_exchanges(
                attempt_id, project_id, run_id, provider_name, model_name,
                token_usage_confirmed, input_tokens, output_tokens,
                request_text, response_text, unavailable_reason
            ) VALUES (
                '%s', '%s', '%s', 'OLLAMA', 'gpt-oss:20b',
                TRUE, 9, 4,
                'Проверь утверждения', '{"claims":[]}', NULL
            )
            """.formatted(currentAttempt, PROJECT_ID, CURRENT_RUN_ID));
        insertAttribution(
            statement, CURRENT_RUN_ID, currentAttempt, CURRENT_VERSION_ID
        );

        insertConfigurableExchange(
            statement, "TOV_TITLE_LENGTH", started.plusSeconds(23)
        );
        insertConfigurableExchange(
            statement, "TOV_COUNTRY_CONTEXT", started.plusSeconds(24)
        );
        insertConfigurableExchange(
            statement, "TOV_FRIENDLY_TONE", started.plusSeconds(25)
        );
        insertConfigurableExchange(
            statement, "CUSTOM_BRAND_VOICE", started.plusSeconds(26)
        );
    }

    private static void insertConfigurableExchange(
        Statement statement,
        String evaluatorCode,
        Instant startedAt
    ) throws Exception {
        UUID rowEvaluation = UUID.nameUUIDFromBytes(
            ("history-row|" + evaluatorCode)
                .getBytes(StandardCharsets.UTF_8)
        );
        UUID batch = UUID.nameUUIDFromBytes(
            ("history-batch|" + evaluatorCode)
                .getBytes(StandardCharsets.UTF_8)
        );
        UUID attempt = UUID.nameUUIDFromBytes(
            ("history-attempt|" + evaluatorCode)
                .getBytes(StandardCharsets.UTF_8)
        );
        statement.execute("""
            INSERT INTO push_row_evaluations(
                id, project_id, source_run_id
            ) VALUES ('%s', '%s', '%s')
            """.formatted(
            rowEvaluation, PROJECT_ID, CURRENT_RUN_ID
        ));
        statement.execute("""
            INSERT INTO push_semantic_batches(
                id, project_id, run_id, expected_references_json
            ) VALUES (
                '%s', '%s', '%s',
                '[{"itemRef":"opaque:must-not-identify-evaluator"}]'::jsonb
            )
            """.formatted(
            batch, PROJECT_ID, CURRENT_RUN_ID
        ));
        statement.execute("""
            INSERT INTO push_semantic_stage_attempts(
                id, project_id, run_id, row_evaluation_id,
                semantic_batch_id, semantic_task_type, status,
                prompt_version, input_tokens, output_tokens,
                latency_millis, started_at, completed_at
            ) VALUES (
                '%s', '%s', '%s', '%s', '%s',
                'CONFIGURABLE_EVALUATOR_EXECUTE', 'COMPLETED',
                'stored-v1', 5, 3, 80, '%s', '%s'
            )
            """.formatted(
            attempt, PROJECT_ID, CURRENT_RUN_ID, rowEvaluation, batch,
            startedAt, startedAt.plusMillis(80)
        ));
        statement.execute("""
            INSERT INTO push_semantic_llm_exchanges(
                attempt_id, project_id, run_id, provider_name, model_name,
                token_usage_confirmed, input_tokens, output_tokens,
                request_text, response_text, unavailable_reason
            ) VALUES (
                '%s', '%s', '%s', 'OLLAMA', 'gpt-oss:20b',
                TRUE, 5, 3,
                'request for %s',
                '{"outcome":"COMPLIANT","code":"%s"}', NULL
            )
            """.formatted(
            attempt, PROJECT_ID, CURRENT_RUN_ID,
            evaluatorCode, evaluatorCode
        ));
        UUID evaluatorVersionId = switch (evaluatorCode) {
            case "TOV_TITLE_LENGTH" -> UUID.fromString(
                "50000000-0000-0000-0000-000000000411"
            );
            case "TOV_COUNTRY_CONTEXT" -> UUID.fromString(
                "50000000-0000-0000-0000-000000000412"
            );
            case "TOV_FRIENDLY_TONE" -> UUID.fromString(
                "50000000-0000-0000-0000-000000000413"
            );
            case "CUSTOM_BRAND_VOICE" -> UUID.fromString(
                "50000000-0000-0000-0000-000000000414"
            );
            default -> throw new IllegalArgumentException(evaluatorCode);
        };
        insertAttribution(
            statement, CURRENT_RUN_ID, attempt, evaluatorVersionId
        );
    }

    private static void insertAttribution(
        Statement statement,
        UUID runId,
        UUID attemptId,
        UUID evaluatorVersionId
    ) throws Exception {
        statement.execute("""
            INSERT INTO push_evaluator_quality_attempt_members(
                project_id, run_id, attempt_id, evaluator_version_id,
                allocation_method, allocation_fraction
            ) VALUES (
                '%s', '%s', '%s', '%s', 'SINGLE', 1
            )
            """.formatted(
            PROJECT_ID, runId, attemptId, evaluatorVersionId
        ));
        statement.execute("""
            INSERT INTO push_evaluator_quality_attempt_attributions(
                project_id, run_id, attempt_id, evaluator_version_id,
                attribution_status, allocation_method,
                allocation_fraction, provider, model, currency,
                rate_card_version_id
            ) VALUES (
                '%s', '%s', '%s', '%s', 'EXACT',
                'DIRECT_ATTEMPT_V1', 1, 'OLLAMA', 'gpt-oss:20b',
                'USD', '%s'
            )
            """.formatted(
            PROJECT_ID, runId, attemptId, evaluatorVersionId,
            RATE_CARD_ID
        ));
    }

    private static Connection jdbc() throws Exception {
        return DriverManager.getConnection(
            POSTGRES.getJdbcUrl(),
            POSTGRES.getUsername(),
            POSTGRES.getPassword()
        );
    }
}
