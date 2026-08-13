package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.ContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.JobStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RunHistoryItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RunHistoryPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.StatusProjection;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PostgresPushEvaluationQueryRepositoryPostgresTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000001"
    );
    private static final UUID OTHER_PROJECT_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000002"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000003"
    );
    private static final UUID EXPIRED_RUN_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000004"
    );
    private static final UUID TOMBSTONE_RUN_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000005"
    );
    private static final UUID EXPIRED_ROW_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000014"
    );
    private static final UUID ROW_ONE_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000011"
    );
    private static final UUID ROW_TWO_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000012"
    );
    private static final UUID ROW_THREE_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000013"
    );
    private static final UUID INITIAL_EVALUATION_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000021"
    );
    private static final UUID LATEST_EVALUATION_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000022"
    );
    private static final UUID MISMATCHED_EVALUATION_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000023"
    );
    private static final UUID ATTEMPT_ONE_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000031"
    );
    private static final UUID ATTEMPT_TWO_ID = UUID.fromString(
            "52000000-0000-0000-0000-000000000032"
    );

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("qa_agent_platform_push_query")
                    .withUsername("qa")
                    .withPassword("qa");

    private static PostgresPushEvaluationQueryRepository repository;

    @BeforeAll
    static void prepareDatabase() throws SQLException {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            createMinimalReadSchema(statement);
            seedReadModel(statement);
        }
        repository = new PostgresPushEvaluationQueryRepository(
                DatabaseClient.create(ConnectionFactories.get(
                        "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                                + POSTGRES.getPassword() + "@"
                                + POSTGRES.getHost() + ":"
                                + POSTGRES.getMappedPort(5432) + "/"
                                + POSTGRES.getDatabaseName()
                )),
                new ObjectMapper().findAndRegisterModules()
        );
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void statusIsProjectScopedAndContainsOnlySafeOrderedDiagnostics() {
        StatusProjection status = repository.findStatus(PROJECT_ID, RUN_ID).block();

        assertThat(status).isNotNull();
        assertThat(status.runId()).isEqualTo(RUN_ID);
        assertThat(status.projectId()).isEqualTo(PROJECT_ID);
        assertThat(status.sourceSha256()).isEqualTo("a".repeat(64));
        assertThat(status.sourceState()).isEqualTo(SourceState.AVAILABLE);
        assertThat(status.retentionDeadline()).isNull();
        assertThat(status.partialFailureCount()).isEqualTo(1);
        assertThat(status.preflight().headers())
                .containsExactly("user_id", "title", "description");
        assertThat(status.preflight().previewRows()).isEmpty();
        assertThat(status.job()).isNotNull();
        assertThat(status.job().status()).isEqualTo(JobStatus.QUEUED);
        assertThat(status.job().checkpointRowNumber()).isEqualTo(2);
        assertThat(status.processedRows()).isEqualTo(2);
        assertThat(status.job().attemptCount()).isEqualTo(2);
        assertThat(status.timeline())
                .extracting(value -> value.newStatus())
                .containsExactly(RunStatus.UPLOADED, RunStatus.VALIDATING);
        assertThat(status.timeline())
                .extracting(value -> value.sequenceNumber())
                .containsExactly(1L, 2L);
        assertThat(status.evaluatorPlan()).isNotNull();
        assertThat(status.evaluatorPlan().executionPlanDigest())
                .isEqualTo("b".repeat(64));
        assertThat(status.evaluatorPlan().publicationVersion())
                .isEqualTo("push-evaluator-profile-v1-publication-v1");
        assertThat(status.evaluatorPlan().bindings())
                .extracting(value -> value.evaluatorCode())
                .containsExactly("TOV_TITLE_LENGTH", "TOV_DESCRIPTION");

        assertThat(repository.findStatus(OTHER_PROJECT_ID, RUN_ID).blockOptional())
                .isEmpty();
        assertThat(repository.findStatus(PROJECT_ID, UUID.randomUUID()).blockOptional())
                .isEmpty();
        assertThat(repository.findStatus(
                PROJECT_ID,
                TOMBSTONE_RUN_ID
        ).blockOptional()).isEmpty();
    }

    @Test
    void rowsAreProjectScopedCountedAndOrderedAcrossZeroBasedPages() {
        RowsPage first = repository.findRows(PROJECT_ID, RUN_ID, 0, 2).block();
        RowsPage second = repository.findRows(PROJECT_ID, RUN_ID, 1, 2).block();
        RowsPage beyondLast = repository.findRows(PROJECT_ID, RUN_ID, 2, 2).block();

        assertThat(first).isNotNull();
        assertThat(first.page()).isZero();
        assertThat(first.size()).isEqualTo(2);
        assertThat(first.totalItems()).isEqualTo(3);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(first.items()).extracting(RowItem::rowId)
                .containsExactly(ROW_ONE_ID, ROW_TWO_ID);
        assertThat(first.items()).extracting(RowItem::rowNumber)
                .containsExactly(1, 2);
        assertThat(first.items().getFirst().initialRowEvaluationId())
                .isEqualTo(INITIAL_EVALUATION_ID);
        assertThat(first.items().getFirst().latestRowEvaluationId())
                .isEqualTo(LATEST_EVALUATION_ID);
        assertThat(first.items().getFirst().latestRevisionNumber()).isEqualTo(2);
        assertThat(first.items().getFirst().latestRevisionStatus())
                .isEqualTo(RowEvaluationStatus.COMPLETED);
        assertThat(first.items().getFirst().inputTokens()).isEqualTo(200);
        assertThat(first.items().getFirst().outputTokens()).isEqualTo(142);
        assertThat(first.items().getFirst().totalTokens()).isEqualTo(342);
        assertThat(first.items().getFirst().processingDurationMillis())
                .isEqualTo(900);
        assertThat(first.items().getFirst().completedChecks()).isEqualTo(1);
        assertThat(first.items().getFirst().totalChecks()).isEqualTo(2);
        assertThat(first.items().get(1).latestRowEvaluationId()).isNull();
        assertThat(first.items().get(1).latestRevisionStatus()).isNull();
        assertThat(first.items().get(1).completedChecks()).isZero();
        assertThat(first.items().get(1).totalChecks()).isEqualTo(2);

        assertThat(second).isNotNull();
        assertThat(second.items()).extracting(RowItem::rowId)
                .containsExactly(ROW_THREE_ID);
        assertThat(beyondLast).isNotNull();
        assertThat(beyondLast.totalItems()).isEqualTo(3);
        assertThat(beyondLast.items()).isEmpty();

        assertThat(repository.findRows(OTHER_PROJECT_ID, RUN_ID, 0, 2).blockOptional())
                .isEmpty();
    }

    @Test
    void databaseDeadlineOverridesLaggingPersistedSourceAndRowVisibility() {
        StatusProjection status = repository.findStatus(
                PROJECT_ID,
                EXPIRED_RUN_ID
        ).block();
        RowsPage rows = repository.findRows(
                PROJECT_ID,
                EXPIRED_RUN_ID,
                0,
                10
        ).block();

        assertThat(status).isNotNull();
        assertThat(status.sourceState()).isEqualTo(SourceState.EXPIRED);
        assertThat(status.retentionDeadline()).isBefore(status.observedAt());
        assertThat(rows).isNotNull();
        assertThat(rows.items()).hasSize(1);
        assertThat(rows.items().getFirst().sourceState())
                .isEqualTo(SourceState.EXPIRED);
        assertThat(rows.items().getFirst().contentVisibility())
                .isEqualTo(ContentVisibility.EXPIRED);
    }

    @Test
    void historyIncludesActualSemanticTokenUsagePerRun() {
        RunHistoryPage history = repository.findHistory(
                PROJECT_ID,
                0,
                20
        ).block();

        assertThat(history).isNotNull();
        assertThat(history.totalItems()).isEqualTo(2);
        assertThat(history.items()).hasSize(2);
        RunHistoryItem evaluated = history.items().stream()
                .filter(item -> item.runId().equals(RUN_ID))
                .findFirst()
                .orElseThrow();
        RunHistoryItem withoutSemanticCalls = history.items().stream()
                .filter(item -> item.runId().equals(EXPIRED_RUN_ID))
                .findFirst()
                .orElseThrow();

        assertThat(evaluated.sourceFilename())
                .isEqualTo("push-quality-annotated.csv");
        assertThat(evaluated.inputTokens()).isEqualTo(1200);
        assertThat(evaluated.outputTokens()).isEqualTo(642);
        assertThat(evaluated.totalTokens()).isEqualTo(1842);
        assertThat(evaluated.processedRows()).isEqualTo(2);
        assertThat(evaluated.completedChecks()).isEqualTo(1);
        assertThat(evaluated.totalChecks()).isEqualTo(6);
        assertThat(evaluated.llmCallCount()).isEqualTo(2);
        assertThat(evaluated.llmAverageLatencyMillis()).isEqualTo(850);
        assertThat(evaluated.durationMillis()).isGreaterThan(60_000);
        assertThat(withoutSemanticCalls.totalTokens()).isZero();
        assertThat(withoutSemanticCalls.completedChecks()).isZero();
        assertThat(withoutSemanticCalls.totalChecks()).isZero();
        assertThat(withoutSemanticCalls.llmCallCount()).isZero();
        assertThat(withoutSemanticCalls.llmAverageLatencyMillis()).isZero();
        assertThat(withoutSemanticCalls.durationMillis()).isBetween(999L, 1_001L);
    }

    @Test
    void historyAcceptsOnlyCanonicalV1BeforeCountAndPagination() {
        RunHistoryPage v1 = repository.findHistory(
                PROJECT_ID,
                0,
                20,
                "V1"
        ).block();

        assertThat(v1).isNotNull();
        assertThat(v1.totalItems()).isEqualTo(2);
        assertThat(v1.items()).extracting(RunHistoryItem::runId)
                .containsExactlyInAnyOrder(RUN_ID, EXPIRED_RUN_ID);
        assertThatThrownBy(() -> repository.findHistory(
                PROJECT_ID,
                0,
                20,
                "V3"
        ).block())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Push audit API version must be V1");
    }

    private static void createMinimalReadSchema(Statement statement) throws SQLException {
        statement.execute("""
                CREATE TABLE push_evaluation_runs (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    audit_api_version VARCHAR(2) NOT NULL DEFAULT 'V1',
                    source_artifact_uri TEXT DEFAULT 'encrypted://source',
                    source_sha256 VARCHAR(64),
                    source_state VARCHAR(24) NOT NULL,
                    retention_deadline TIMESTAMPTZ,
                    draft_expires_at TIMESTAMPTZ,
                    source_expires_at TIMESTAMPTZ,
                    metadata_expires_at TIMESTAMPTZ,
                    retention_policy_version VARCHAR(80),
                    preflight_summary_json JSONB NOT NULL,
                    input_snapshot_json JSONB,
                    status VARCHAR(24) NOT NULL,
                    progress NUMERIC(7,6) NOT NULL,
                    total_rows INTEGER NOT NULL,
                    processed_rows INTEGER NOT NULL,
                    partial_failure_count INTEGER NOT NULL,
                    total_score NUMERIC(6,3),
                    verdict VARCHAR(16),
                    decision_version BIGINT NOT NULL,
                    run_type VARCHAR(24) NOT NULL,
                    parent_run_id UUID,
                    root_run_id UUID,
                    version BIGINT NOT NULL,
                    created_at TIMESTAMPTZ NOT NULL,
                    uploaded_at TIMESTAMPTZ NOT NULL,
                    started_at TIMESTAMPTZ,
                    updated_at TIMESTAMPTZ NOT NULL,
                    completed_at TIMESTAMPTZ,
                    failure_code VARCHAR(80),
                    deleted_at TIMESTAMPTZ
                )
                """);
        statement.execute("""
                CREATE VIEW push_quality_product_runs_v1 AS
                WITH db_time AS MATERIALIZED (
                    SELECT statement_timestamp() AS observed_at
                )
                SELECT run.*,
                       db_time.observed_at,
                       CASE
                           WHEN run.source_state <> 'AVAILABLE'
                           THEN run.source_state
                           WHEN run.source_artifact_uri IS NULL
                             OR btrim(run.source_artifact_uri) = ''
                           THEN 'EXPIRED'
                           WHEN run.started_at IS NULL
                            AND COALESCE(
                                run.draft_expires_at,
                                run.retention_deadline
                            ) <= db_time.observed_at
                           THEN 'EXPIRED'
                           WHEN run.started_at IS NOT NULL
                            AND run.status IN (
                                'COMPLETED', 'FAILED', 'CANCELLED'
                            )
                            AND (
                                run.source_expires_at IS NULL
                                OR run.source_expires_at
                                    <= db_time.observed_at
                            )
                           THEN 'EXPIRED'
                           ELSE 'AVAILABLE'
                       END::varchar(24) AS effective_source_state
                  FROM push_evaluation_runs run
                 CROSS JOIN db_time
                 WHERE run.deleted_at IS NULL
                """);
        statement.execute("""
                CREATE VIEW push_quality_product_runs_v1_api AS
                SELECT product.*
                  FROM push_quality_product_runs_v1 product
                """);
        statement.execute("""
                CREATE TABLE push_evaluation_jobs (
                    run_id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    status VARCHAR(24) NOT NULL,
                    checkpoint_row_number INTEGER NOT NULL,
                    attempt_count INTEGER NOT NULL,
                    next_attempt_at TIMESTAMPTZ NOT NULL,
                    pause_requested_at TIMESTAMPTZ,
                    failure_code VARCHAR(80)
                )
                """);
        statement.execute("""
                CREATE TABLE push_evaluation_state_events (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    run_id UUID NOT NULL,
                    sequence_number BIGINT NOT NULL,
                    previous_status VARCHAR(24),
                    new_status VARCHAR(24) NOT NULL,
                    reason_code VARCHAR(80),
                    occurred_at TIMESTAMPTZ NOT NULL
                )
                """);
        statement.execute("""
                CREATE TABLE push_row_evaluations (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    source_run_id UUID NOT NULL,
                    source_row_id UUID NOT NULL,
                    revision_number INTEGER NOT NULL,
                    status VARCHAR(24) NOT NULL,
                    created_at TIMESTAMPTZ NOT NULL
                )
                """);
        statement.execute("""
                CREATE TABLE push_semantic_stage_attempts (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    run_id UUID NOT NULL,
                    row_evaluation_id UUID NOT NULL,
                    semantic_batch_id UUID NOT NULL,
                    semantic_task_type VARCHAR(80) NOT NULL,
                    status VARCHAR(32) NOT NULL,
                    input_tokens INTEGER NOT NULL,
                    output_tokens INTEGER NOT NULL,
                    latency_millis BIGINT NOT NULL
                )
                """);
        statement.execute("""
                CREATE TABLE push_semantic_llm_exchanges (
                    attempt_id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    run_id UUID NOT NULL
                )
                """);
        statement.execute("""
                CREATE TABLE push_evaluation_rows (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    run_id UUID NOT NULL,
                    row_number INTEGER NOT NULL,
                    system_verdict VARCHAR(16),
                    effective_verdict VARCHAR(16),
                    quality_score NUMERIC(6,3),
                    max_severity VARCHAR(16),
                    requires_human_review BOOLEAN NOT NULL,
                    cluster_id UUID,
                    display_metrics_json JSONB NOT NULL DEFAULT '{}'::jsonb,
                    semantic_state VARCHAR(32) NOT NULL,
                    review_state VARCHAR(24) NOT NULL,
                    source_state VARCHAR(24) NOT NULL,
                    content_visibility VARCHAR(24) NOT NULL,
                    row_version BIGINT NOT NULL,
                    review_version BIGINT NOT NULL,
                    initial_row_evaluation_id UUID,
                    latest_row_evaluation_id UUID,
                    updated_at TIMESTAMPTZ NOT NULL
                )
                """);
    }

    private static void seedReadModel(Statement statement) throws SQLException {
        statement.executeUpdate("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, audit_api_version,
                    source_sha256, source_state, retention_deadline,
                    preflight_summary_json, status, progress, total_rows,
                    processed_rows, partial_failure_count, total_score, verdict,
                    decision_version, run_type, version, created_at, uploaded_at,
                    started_at, updated_at, completed_at, failure_code,
                    input_snapshot_json
                ) VALUES (
                    '%s', '%s', 'V1', repeat('a', 64), 'AVAILABLE',
                    '2026-08-04T08:00:00Z',
                    $json${
                      "status":"READY",
                      "sourceFilename":"push-quality-annotated.csv",
                      "encoding":"UTF-8",
                      "delimiter":",",
                      "headers":["user_id","title","description"],
                      "totalRows":3,
                      "previewRowLimit":20,
                      "previewRows":[{
                        "user_id":"private-recipient",
                        "title":"private title",
                        "description":"private body"
                      }],
                      "proposedColumnMapping":{
                        "userId":"user_id",
                        "title":"title",
                        "description":"description"
                      },
                      "errors":[]
                    }$json$::jsonb,
                    'VALIDATING', 0.333333, 3, 1, 1, NULL, NULL,
                    0, 'INITIAL', 1,
                    '2026-07-28T08:00:00Z', '2026-07-28T08:00:00Z',
                    '2026-07-28T08:01:00Z', '2026-07-28T08:02:00Z',
                    NULL, NULL,
                    $json${
                      "profileRuntime":{
                        "profileFamilyId":"10000000-0000-0000-0000-000000000001",
                        "evaluatorPublication":{
                          "profileId":"20000000-0000-0000-0000-000000000001",
                          "profileVersion":1,
                          "publicationVersion":"push-evaluator-profile-v1-publication-v1",
                          "executionPlanDigest":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                          "bindings":[{
                            "evaluatorCode":"TOV_TITLE_LENGTH",
                            "evaluatorVersionId":"30000000-0000-0000-0000-000000000001",
                            "evaluatorVersion":1,
                            "familyCode":"TONE_OF_VOICE",
                            "taskType":"CONFIGURABLE_EVALUATOR_EXECUTE"
                          },{
                            "evaluatorCode":"TOV_DESCRIPTION",
                            "evaluatorVersionId":"30000000-0000-0000-0000-000000000002",
                            "evaluatorVersion":1,
                            "familyCode":"TONE_OF_VOICE",
                            "taskType":"CONFIGURABLE_EVALUATOR_EXECUTE"
                          }]
                        }
                      }
                    }$json$::jsonb
                )
                """.formatted(RUN_ID, PROJECT_ID));
        statement.executeUpdate("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, audit_api_version, source_sha256, source_state,
                    retention_deadline, draft_expires_at, source_expires_at,
                    metadata_expires_at, retention_policy_version,
                    preflight_summary_json, status, progress, total_rows,
                    processed_rows, partial_failure_count, total_score, verdict,
                    decision_version, run_type, version, created_at, uploaded_at,
                    started_at, updated_at, completed_at, failure_code
                )
                SELECT
                    '%s', project_id, 'V1', source_sha256, 'AVAILABLE',
                    '2099-01-01T00:00:00Z', NULL,
                    clock_timestamp() - interval '1 second',
                    clock_timestamp() + interval '365 days',
                    'push-retention-v1',
                    preflight_summary_json, 'COMPLETED', 1, 1, 1, 0,
                    90, 'PASS', 1, run_type, 2, created_at, uploaded_at,
                    clock_timestamp() - interval '2 seconds',
                    clock_timestamp() - interval '1 second',
                    clock_timestamp() - interval '1 second', NULL
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(EXPIRED_RUN_ID, RUN_ID));
        statement.executeUpdate("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, source_artifact_uri, source_sha256,
                    source_state, retention_deadline, draft_expires_at,
                    source_expires_at, metadata_expires_at,
                    retention_policy_version, preflight_summary_json, status,
                    progress, total_rows, processed_rows,
                    partial_failure_count, total_score, verdict,
                    decision_version, run_type, version, created_at,
                    uploaded_at, started_at, updated_at, completed_at,
                    failure_code, deleted_at
                )
                SELECT '%s', project_id, source_artifact_uri, source_sha256,
                       source_state, retention_deadline, draft_expires_at,
                       source_expires_at, metadata_expires_at,
                       retention_policy_version, preflight_summary_json,
                       status, progress, total_rows, processed_rows,
                       partial_failure_count, total_score, verdict,
                       decision_version, run_type, version, created_at,
                       uploaded_at, started_at, updated_at, completed_at,
                       failure_code, clock_timestamp()
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(TOMBSTONE_RUN_ID, EXPIRED_RUN_ID));
        statement.executeUpdate("""
                INSERT INTO push_evaluation_jobs (
                    run_id, project_id, status, checkpoint_row_number,
                    attempt_count, next_attempt_at, failure_code
                ) VALUES (
                    '%s', '%s', 'QUEUED', 2, 2,
                    '2026-07-28T08:03:00Z', NULL
                )
                """.formatted(RUN_ID, PROJECT_ID));
        statement.executeUpdate("""
                INSERT INTO push_evaluation_state_events (
                    id, project_id, run_id, sequence_number, previous_status,
                    new_status, reason_code, occurred_at
                ) VALUES
                    (
                        gen_random_uuid(), '%s', '%s', 2, 'UPLOADED',
                        'VALIDATING', 'EXPLICIT_START', '2026-07-28T08:01:00Z'
                    ),
                    (
                        gen_random_uuid(), '%s', '%s', 1, NULL,
                        'UPLOADED', 'UPLOAD_PREFLIGHT_COMPLETED',
                        '2026-07-28T08:00:00Z'
                    )
                """.formatted(PROJECT_ID, RUN_ID, PROJECT_ID, RUN_ID));
        statement.executeUpdate("""
                INSERT INTO push_row_evaluations (
                    id, project_id, source_run_id, source_row_id,
                    revision_number, status, created_at
                ) VALUES
                (
                    '%s', '%s', '%s', '%s', 1, 'COMPLETED',
                    '2026-07-28T08:01:10Z'
                ),
                (
                    '%s', '%s', '%s', '%s', 2, 'COMPLETED',
                    '2026-07-28T08:01:20Z'
                ),
                (
                    '%s', '%s', '%s', '%s', 3, 'FAILED',
                    '2026-07-28T08:01:30Z'
                )
                """.formatted(
                        INITIAL_EVALUATION_ID,
                        PROJECT_ID,
                        RUN_ID,
                        ROW_ONE_ID,
                        LATEST_EVALUATION_ID,
                        PROJECT_ID,
                        RUN_ID,
                        ROW_ONE_ID,
                        MISMATCHED_EVALUATION_ID,
                        PROJECT_ID,
                        UUID.randomUUID(),
                        ROW_ONE_ID
                ));
        statement.executeUpdate(rowInsert(
                RUN_ID,
                ROW_THREE_ID,
                3,
                "PASS",
                null,
                null
        ));
        statement.executeUpdate(rowInsert(
                RUN_ID,
                ROW_ONE_ID,
                1,
                "REVIEW",
                INITIAL_EVALUATION_ID,
                LATEST_EVALUATION_ID
        ));
        statement.executeUpdate(rowInsert(
                RUN_ID,
                ROW_TWO_ID,
                2,
                "WARN",
                null,
                MISMATCHED_EVALUATION_ID
        ));
        statement.executeUpdate(rowInsert(
                EXPIRED_RUN_ID,
                EXPIRED_ROW_ID,
                1,
                "PASS",
                null,
                null
        ));
        statement.executeUpdate("""
                INSERT INTO push_semantic_stage_attempts (
                    id, project_id, run_id, row_evaluation_id,
                    semantic_batch_id, semantic_task_type, status,
                    input_tokens, output_tokens, latency_millis
                ) VALUES
                    (
                        '%s', '%s', '%s', '%s',
                        gen_random_uuid(),
                        'CONFIGURABLE_EVALUATOR_EXECUTE', 'COMPLETED',
                        1000, 500, 800
                    ),
                    (
                        '%s', '%s', '%s', '%s',
                        gen_random_uuid(),
                        'CONFIGURABLE_EVALUATOR_EXECUTE', 'COMPLETED',
                        200, 142, 900
                    )
                """.formatted(
                        ATTEMPT_ONE_ID,
                        PROJECT_ID,
                        RUN_ID,
                        INITIAL_EVALUATION_ID,
                        ATTEMPT_TWO_ID,
                        PROJECT_ID,
                        RUN_ID,
                        LATEST_EVALUATION_ID
                ));
        statement.executeUpdate("""
                INSERT INTO push_semantic_llm_exchanges (
                    attempt_id, project_id, run_id
                ) VALUES
                    ('%s', '%s', '%s'),
                    ('%s', '%s', '%s')
                """.formatted(
                        ATTEMPT_ONE_ID,
                        PROJECT_ID,
                        RUN_ID,
                        ATTEMPT_TWO_ID,
                        PROJECT_ID,
                        RUN_ID
                ));
    }

    private static String rowInsert(
            UUID runId,
            UUID rowId,
            int rowNumber,
            String verdict,
            UUID initialEvaluationId,
            UUID latestEvaluationId
    ) {
        return """
                INSERT INTO push_evaluation_rows (
                    id, project_id, run_id, row_number, system_verdict,
                    effective_verdict, quality_score, max_severity,
                    requires_human_review, semantic_state, review_state,
                    source_state, content_visibility, row_version, review_version,
                    initial_row_evaluation_id, latest_row_evaluation_id, updated_at
                ) VALUES (
                    '%s', '%s', '%s', %d, '%s', '%s', 75.125, 'HIGH',
                    true, 'COMPLETED', 'UNREVIEWED',
                    'AVAILABLE', 'AVAILABLE', 1, 0,
                    %s, %s, '2026-07-28T08:02:00Z'
                )
                """.formatted(
                rowId,
                PROJECT_ID,
                runId,
                rowNumber,
                verdict,
                verdict,
                sqlUuid(initialEvaluationId),
                sqlUuid(latestEvaluationId)
        );
    }

    private static String sqlUuid(UUID value) {
        return value == null ? "NULL" : "'" + value + "'";
    }
}
