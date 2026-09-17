package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .AdmissionCommand;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .CorrectionSource;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts.CreatedRun;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .ReplayQuery;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .SelectedCorrection;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .EvaluationContext;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
        .IngestionContext;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * PostgreSQL acceptance coverage for the exact individual revision selected
 * by a corrected full-batch run.
 */
@Tag("push-quality-postgres")
public class PostgresPushCorrectedRunRepositoryTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "8b000000-0000-0000-0000-000000000001"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
            "8b000000-0000-0000-0000-000000000002"
    );
    private static final UUID PARENT_RUN_ID = UUID.fromString(
            "8b000000-0000-0000-0000-000000000003"
    );
    private static final UUID SOURCE_ROW_ID = UUID.fromString(
            "8b000000-0000-0000-0000-000000000004"
    );
    private static final UUID ORIGIN_ROW_ID = UUID.fromString(
            "8b000000-0000-0000-0000-000000000005"
    );
    private static final UUID BASE_CONTENT_ID = UUID.fromString(
            "8b000000-0000-0000-0000-000000000006"
    );
    private static final UUID EDITED_CONTENT_ID = UUID.fromString(
            "8b000000-0000-0000-0000-000000000007"
    );
    private static final UUID INITIAL_EVALUATION_ID = UUID.fromString(
            "8b000000-0000-0000-0000-000000000008"
    );
    private static final UUID EDITED_EVALUATION_ID = UUID.fromString(
            "8b000000-0000-0000-0000-000000000009"
    );
    private static final UUID CHILD_RUN_ID = UUID.fromString(
            "8b000000-0000-0000-0000-00000000000a"
    );
    private static final UUID APPROVAL_ID = UUID.fromString(
            "8b000000-0000-0000-0000-00000000000b"
    );
    private static final UUID ROLLED_BACK_CHILD_ID = UUID.fromString(
            "8b000000-0000-0000-0000-00000000000c"
    );
    private static final UUID MISMATCHED_CHILD_ID = UUID.fromString(
            "8b000000-0000-0000-0000-00000000000d"
    );
    private static final UUID MISMATCHED_ARTIFACT_ID = UUID.fromString(
            "8b000000-0000-0000-0000-00000000000e"
    );
    private static final UUID NEAR_EXPIRY_CHILD_ID = UUID.fromString(
            "8b000000-0000-0000-0000-00000000000f"
    );
    private static final UUID NEAR_EXPIRY_APPROVAL_ID = UUID.fromString(
            "8b000000-0000-0000-0000-000000000010"
    );

    private static final String OWNER_ID = "corrected-run-owner";
    private static final String SOURCE_HASH = "1".repeat(64);
    private static final String BASE_CONTENT_HASH = "2".repeat(64);
    private static final String EDITED_CONTENT_HASH = "3".repeat(64);
    private static final String USER_ID_HMAC = "4".repeat(64);
    private static final String CONFIG_FINGERPRINT = "5".repeat(64);
    private static final String IDEMPOTENCY_HASH = "6".repeat(64);
    private static final String REQUEST_FINGERPRINT = "7".repeat(64);
    private static final String REASON_FINGERPRINT = "8".repeat(64);
    private static final String CORRECTION_ARTIFACT_HASH = "9".repeat(64);
    private static final String EDITED_LOCATOR =
            "pushquality://corrected-run/private/edited-content";

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("push_corrected_run_acceptance")
                    .withUsername("qa")
                    .withPassword("qa");

    private static PostgresPushCorrectedRunRepository correctedRuns;
    private static PostgresPushCsvIngestionRepository ingestion;
    private static PostgresPushEvaluationRepository evaluation;

    @BeforeAll
    public static void prepareDatabase() throws SQLException {
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            PushQualityMigrationTestSupport
                    .createChatSourceBindingBaseline(statement);
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            statement.execute("CREATE EXTENSION IF NOT EXISTS pgcrypto");
            statement.execute("""
                    CREATE TABLE test_case_projects (
                        id UUID PRIMARY KEY,
                        name VARCHAR(255) NOT NULL,
                        created_by VARCHAR(255) NOT NULL
                    )
                    """);
            statement.executeUpdate("""
                    INSERT INTO test_case_projects(id, name, created_by)
                    VALUES ('%s', 'Corrected run acceptance', '%s')
                    """.formatted(PROJECT_ID, OWNER_ID));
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

        ConnectionFactory connectionFactory = ConnectionFactories.get(
                "r2dbc:postgresql://" + POSTGRES.getUsername() + ":"
                        + POSTGRES.getPassword() + "@" + POSTGRES.getHost()
                        + ":" + POSTGRES.getMappedPort(5432) + "/"
                        + POSTGRES.getDatabaseName()
        );
        DatabaseClient database = DatabaseClient.create(connectionFactory);
        R2dbcTransactionManager transactions =
                new R2dbcTransactionManager(connectionFactory);
        ObjectMapper objectMapper =
                new ObjectMapper().findAndRegisterModules();
        correctedRuns = new PostgresPushCorrectedRunRepository(
                database,
                transactions
        );
        ingestion = new PostgresPushCsvIngestionRepository(
                database,
                transactions,
                objectMapper
        );
        evaluation = new PostgresPushEvaluationRepository(
                database,
                transactions,
                objectMapper
        );

        seedCompletedEditedSelection();
    }

    @AfterAll
    public static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    public void admitsExactEditedRevisionAndPublishesAtomicWorkerBinding()
            throws SQLException {
        CorrectionSource source = correctedRuns.findCorrectionSource(
                PROJECT_ID,
                PARENT_RUN_ID,
                SOURCE_ROW_ID,
                EDITED_EVALUATION_ID
        ).block();
        assertThat(source).isNotNull();
        assertThat(source.contentRevisionId())
                .isEqualTo(EDITED_CONTENT_ID);
        assertThat(source.contentHash()).isEqualTo(EDITED_CONTENT_HASH);
        assertThat(source.artifactLocator())
                .isEqualTo(EDITED_LOCATOR);
        assertThat(source.available()).isTrue();

        AdmissionCommand command = command(
                CHILD_RUN_ID,
                APPROVAL_ID,
                IDEMPOTENCY_HASH,
                REQUEST_FINGERPRINT
        );

        CreatedRun created = correctedRuns.admit(command).block();

        assertThat(created).isNotNull();
        assertThat(created.runId()).isEqualTo(CHILD_RUN_ID);
        assertThat(created.parentRunId()).isEqualTo(PARENT_RUN_ID);
        assertThat(created.rootRunId()).isEqualTo(PARENT_RUN_ID);
        assertThat(created.changedOriginRowId()).isEqualTo(ORIGIN_ROW_ID);
        assertThat(created.replay()).isFalse();
        assertThat(created.admittedAt()).isNotNull();

        assertThat(count(
                "push_evaluation_runs",
                "id = '" + CHILD_RUN_ID + "'"
        )).isOne();
        assertThat(count(
                "push_corrected_run_inputs",
                "child_run_id = '" + CHILD_RUN_ID + "'"
        )).isOne();
        assertThat(count(
                "push_corrected_run_inputs",
                "child_run_id = '" + CHILD_RUN_ID + "'"
                        + " AND child_content_artifact_id = '"
                        + command.correctionArtifactId() + "'"
                        + " AND child_content_artifact_locator = '"
                        + command.correctionArtifactLocator() + "'"
                        + " AND child_content_artifact_sha256 = '"
                        + command.correctionArtifactSha256() + "'"
                        + " AND selected_content_hash = '"
                        + EDITED_CONTENT_HASH + "'"
        )).isOne();
        assertThat(count(
                "push_semantic_execution_approvals",
                "id = '" + APPROVAL_ID + "' AND run_id = '"
                        + CHILD_RUN_ID + "' AND status = 'ACTIVE'"
        )).isOne();
        assertThat(count(
                "push_evaluation_state_events",
                "run_id = '" + CHILD_RUN_ID
                        + "' AND sequence_number = 1"
        )).isOne();
        assertThat(count(
                "push_evaluation_jobs",
                "run_id = '" + CHILD_RUN_ID + "' AND status = 'QUEUED'"
        )).isOne();

        SelectedCorrection selected = correctedRuns
                .findSelectedCorrection(PROJECT_ID, CHILD_RUN_ID)
                .block();
        assertExactSelection(
                selected,
                command.correctionArtifactLocator()
        );

        IngestionContext ingestionContext = ingestion
                .loadContext(PROJECT_ID, CHILD_RUN_ID)
                .block();
        assertThat(ingestionContext).isNotNull();
        assertExactSelection(
                ingestionContext.selectedCorrection(),
                command.correctionArtifactLocator()
        );

        execute("""
                UPDATE push_evaluation_runs
                   SET status = 'EVALUATING',
                       updated_at = clock_timestamp(),
                       version = version + 1
                 WHERE id = '%s'
                """.formatted(CHILD_RUN_ID));
        EvaluationContext evaluationContext = evaluation
                .loadEvaluationContext(PROJECT_ID, CHILD_RUN_ID)
                .block();
        assertThat(evaluationContext).isNotNull();
        assertExactSelection(
                evaluationContext.selectedCorrection(),
                command.correctionArtifactLocator()
        );

        CreatedRun replay = correctedRuns.admit(command).block();
        assertThat(replay).isNotNull();
        assertThat(replay.runId()).isEqualTo(CHILD_RUN_ID);
        assertThat(replay.replay()).isTrue();
        assertThat(replay.admittedAt()).isEqualTo(created.admittedAt());
        assertThat(count(
                "push_evaluation_runs",
                "id = '" + CHILD_RUN_ID + "'"
        )).isOne();

        ReplayQuery conflictingReplay = new ReplayQuery(
                PROJECT_ID,
                OWNER_ID,
                PARENT_RUN_ID,
                SOURCE_ROW_ID,
                EDITED_EVALUATION_ID,
                7,
                IDEMPOTENCY_HASH,
                "9".repeat(64)
        );
        assertThatThrownBy(() ->
                correctedRuns.findReplay(conflictingReplay).block()
        )
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(
                        ((ResponseStatusException) error)
                                .getStatusCode()
                ).isEqualTo(HttpStatus.CONFLICT));

        AdmissionCommand failsAfterChildAndInput = command(
                ROLLED_BACK_CHILD_ID,
                APPROVAL_ID,
                "a".repeat(64),
                "b".repeat(64)
        );
        assertThatThrownBy(() ->
                correctedRuns.admit(failsAfterChildAndInput).block()
        ).hasMessageContaining("push_semantic_execution_approvals");
        assertNoAdmissionArtifacts(ROLLED_BACK_CHILD_ID);

        seedBareCorrectedChild(MISMATCHED_CHILD_ID);
        assertThatThrownBy(() -> execute("""
                INSERT INTO push_corrected_run_inputs (
                    child_run_id, project_id, parent_run_id,
                    source_row_id, origin_row_id,
                    selected_row_evaluation_id, content_revision_id,
                    child_content_artifact_id,
                    child_content_artifact_locator,
                    child_content_artifact_sha256,
                    selected_content_hash,
                    correction_retention_deadline,
                    expected_parent_decision_version,
                    request_fingerprint, reason_fingerprint,
                    created_by, created_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s',
                    '%s', '%s', '%s',
                    'pushquality://projects/%s/runs/%s/normalized/%s',
                    repeat('9', 64), '%s',
                    (
                        SELECT LEAST(
                            parent.source_expires_at,
                            content.retention_deadline
                        )
                          FROM push_evaluation_runs parent,
                               push_content_revisions content
                         WHERE parent.id = '%s'
                           AND content.id = '%s'
                    ),
                    7,
                    repeat('c', 64), repeat('d', 64),
                    '%s', clock_timestamp()
                )
                """.formatted(
                MISMATCHED_CHILD_ID,
                PROJECT_ID,
                PARENT_RUN_ID,
                SOURCE_ROW_ID,
                ORIGIN_ROW_ID,
                EDITED_EVALUATION_ID,
                BASE_CONTENT_ID,
                MISMATCHED_ARTIFACT_ID,
                PROJECT_ID,
                MISMATCHED_CHILD_ID,
                MISMATCHED_ARTIFACT_ID,
                BASE_CONTENT_HASH,
                PARENT_RUN_ID,
                EDITED_CONTENT_ID,
                OWNER_ID
        )))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining(
                        "invalid corrected run input selection"
                );
        assertThat(count(
                "push_corrected_run_inputs",
                "child_run_id = '" + MISMATCHED_CHILD_ID + "'"
        )).isZero();

        execute("""
                UPDATE push_evaluation_runs
                   SET source_expires_at =
                           clock_timestamp() + interval '20 minutes',
                       retention_deadline =
                           clock_timestamp() + interval '20 minutes'
                 WHERE id = '%s'
                """.formatted(PARENT_RUN_ID));
        AdmissionCommand nearExpiry = command(
                NEAR_EXPIRY_CHILD_ID,
                NEAR_EXPIRY_APPROVAL_ID,
                "c".repeat(64),
                "d".repeat(64)
        );
        assertThatThrownBy(() -> correctedRuns.admit(nearExpiry).block())
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(
                        ((ResponseStatusException) error)
                                .getStatusCode()
                ).isEqualTo(HttpStatus.GONE));
        assertNoAdmissionArtifacts(NEAR_EXPIRY_CHILD_ID);
    }

    private static AdmissionCommand command(
            UUID childRunId,
            UUID approvalId,
            String idempotencyHash,
            String requestFingerprint
    ) {
        UUID correctionArtifactId = UUID.randomUUID();
        return new AdmissionCommand(
                childRunId,
                PARENT_RUN_ID,
                PROJECT_ID,
                SOURCE_ROW_ID,
                EDITED_EVALUATION_ID,
                approvalId,
                correctionArtifactId,
                OWNER_ID,
                "pushquality://corrected-run/source",
                SOURCE_HASH,
                "pushquality://projects/"
                        + PROJECT_ID
                        + "/runs/"
                        + childRunId
                        + "/normalized/"
                        + correctionArtifactId,
                CORRECTION_ARTIFACT_HASH,
                EDITED_CONTENT_HASH,
                correctionDeadline(),
                7,
                idempotencyHash,
                requestFingerprint,
                REASON_FINGERPRINT,
                Instant.now()
        );
    }

    private static Instant correctionDeadline() {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT LEAST(run.source_expires_at, content.retention_deadline)
                       FROM push_evaluation_runs run,
                            push_content_revisions content
                      WHERE run.id = '%s'
                        AND content.id = '%s'
                     """.formatted(PARENT_RUN_ID, EDITED_CONTENT_ID))) {
            assertThat(result.next()).isTrue();
            return result.getObject(1, OffsetDateTime.class).toInstant();
        } catch (SQLException error) {
            throw new IllegalStateException(
                    "Could not load correction retention deadline",
                    error
            );
        }
    }

    private static void assertExactSelection(
            SelectedCorrection selected,
            String expectedChildLocator
    ) {
        assertThat(selected).isNotNull();
        assertThat(selected.parentRunId()).isEqualTo(PARENT_RUN_ID);
        assertThat(selected.sourceRowId()).isEqualTo(SOURCE_ROW_ID);
        assertThat(selected.originRowId()).isEqualTo(ORIGIN_ROW_ID);
        assertThat(selected.rowEvaluationId())
                .isEqualTo(EDITED_EVALUATION_ID);
        assertThat(selected.contentRevisionId())
                .isEqualTo(EDITED_CONTENT_ID);
        assertThat(selected.rowNumber()).isEqualTo(17);
        assertThat(selected.userIdHmac()).isEqualTo(USER_ID_HMAC);
        assertThat(selected.contentHash()).isEqualTo(EDITED_CONTENT_HASH);
        assertThat(selected.artifactLocator())
                .isEqualTo(expectedChildLocator);
    }

    private static void assertNoAdmissionArtifacts(UUID childRunId)
            throws SQLException {
        assertThat(count(
                "push_evaluation_runs",
                "id = '" + childRunId + "'"
        )).isZero();
        assertThat(count(
                "push_corrected_run_inputs",
                "child_run_id = '" + childRunId + "'"
        )).isZero();
        assertThat(count(
                "push_evaluation_state_events",
                "run_id = '" + childRunId + "'"
        )).isZero();
        assertThat(count(
                "push_evaluation_jobs",
                "run_id = '" + childRunId + "'"
        )).isZero();
    }

    private static void seedCompletedEditedSelection() throws SQLException {
        execute("""
                INSERT INTO push_evaluation_profiles (
                    id, project_id, name, version, status,
                    profile_schema_version, platform_profile, brand_policy,
                    rules_json, thresholds_json, model_capability_profile,
                    config_fingerprint, created_by
                ) VALUES (
                    '%s', '%s', 'default', 1, 'PUBLISHED',
                    'push-evaluation-profile-v1', '{}', '{}',
                    '{}', '{"semanticEvaluation":{"enabled":false}}',
                    '{}', '%s', '%s'
                )
                """.formatted(
                PROFILE_ID,
                PROJECT_ID,
                CONFIG_FINGERPRINT,
                OWNER_ID
        ));
        execute("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, owner_id, source_artifact_uri,
                    source_sha256, source_state, retention_deadline,
                    retention_policy_version, source_expires_at,
                    metadata_expires_at, preflight_status,
                    preflight_summary_json, column_mapping_json,
                    input_snapshot_json, profile_id, profile_version,
                    status, progress, total_rows, processed_rows,
                    partial_failure_count, total_score, verdict,
                    decision_version, created_at, uploaded_at, started_at,
                    updated_at, completed_at, run_type,
                    input_snapshot_hash, config_fingerprint
                ) VALUES (
                    '%s', '%s', '%s',
                    'pushquality://corrected-run/source', '%s',
                    'AVAILABLE', clock_timestamp() + interval '7 days',
                    'push-retention-v1',
                    clock_timestamp() + interval '7 days',
                    clock_timestamp() + interval '365 days',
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
                    }'::jsonb,
                    '{
                      "campaignType":"PROMO",
                      "locale":"ru-RU",
                      "platform":"ANDROID",
                      "profileRuntime":{
                        "profileSchemaVersion":"push-evaluation-profile-v1",
                        "evaluatorPublication":{
                          "runtimeConfiguration":{},
                          "bindings":[{
                            "taskType":"CONFIGURABLE_EVALUATOR_EXECUTE"
                          }]
                        }
                      }
                    }'::jsonb,
                    '%s', 1, 'COMPLETED', 1, 1, 1, 0, 91, 'PASS', 7,
                    clock_timestamp() - interval '5 minutes',
                    clock_timestamp() - interval '4 minutes',
                    clock_timestamp() - interval '3 minutes',
                    clock_timestamp() - interval '1 minute',
                    clock_timestamp() - interval '2 minutes',
                    'INITIAL', repeat('e', 64), '%s'
                )
                """.formatted(
                PARENT_RUN_ID,
                PROJECT_ID,
                OWNER_ID,
                SOURCE_HASH,
                PROFILE_ID,
                CONFIG_FINGERPRINT
        ));
        execute("""
                INSERT INTO push_content_revisions (
                    id, project_id, origin_row_id,
                    parent_content_revision_id, content_hash,
                    artifact_locator, content_visibility,
                    created_by, created_at, retention_deadline
                ) VALUES
                (
                    '%s', '%s', '%s', NULL, '%s',
                    'pushquality://corrected-run/private/base-content',
                    'AVAILABLE', '%s',
                    clock_timestamp() - interval '3 minutes',
                    clock_timestamp() + interval '6 days'
                ),
                (
                    '%s', '%s', '%s', '%s', '%s', '%s',
                    'AVAILABLE', '%s',
                    clock_timestamp() - interval '1 minute',
                    clock_timestamp() + interval '6 days'
                )
                """.formatted(
                BASE_CONTENT_ID,
                PROJECT_ID,
                ORIGIN_ROW_ID,
                BASE_CONTENT_HASH,
                OWNER_ID,
                EDITED_CONTENT_ID,
                PROJECT_ID,
                ORIGIN_ROW_ID,
                BASE_CONTENT_ID,
                EDITED_CONTENT_HASH,
                EDITED_LOCATOR,
                OWNER_ID
        ));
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
                    '%s', '%s', '%s', 17, '%s',
                    '%s', '%s', 'PASS', 'PASS', 91, 'LOW',
                    FALSE, 'COMPLETED', 'UNREVIEWED',
                    'AVAILABLE', 'AVAILABLE', '{}', 1,
                    clock_timestamp() - interval '3 minutes',
                    clock_timestamp() - interval '1 minute'
                )
                """.formatted(
                SOURCE_ROW_ID,
                PROJECT_ID,
                PARENT_RUN_ID,
                ORIGIN_ROW_ID,
                USER_ID_HMAC,
                BASE_CONTENT_HASH
        ));
        seedEvaluation(
                INITIAL_EVALUATION_ID,
                BASE_CONTENT_ID,
                null,
                1,
                "BATCH_INITIAL",
                true,
                "f".repeat(64),
                "SYSTEM_BATCH_EVALUATION"
        );
        seedEvaluation(
                EDITED_EVALUATION_ID,
                EDITED_CONTENT_ID,
                INITIAL_EVALUATION_ID,
                2,
                "EDITED_CONTENT",
                false,
                "0".repeat(64),
                "USER_REASON_SHA256:" + REASON_FINGERPRINT
        );
        execute("""
                UPDATE push_evaluation_rows
                   SET initial_row_evaluation_id = '%s',
                       latest_row_evaluation_id = '%s'
                 WHERE id = '%s'
                """.formatted(
                INITIAL_EVALUATION_ID,
                EDITED_EVALUATION_ID,
                SOURCE_ROW_ID
        ));
    }

    private static void seedEvaluation(
            UUID evaluationId,
            UUID contentId,
            UUID parentEvaluationId,
            int revisionNumber,
            String trigger,
            boolean contributes,
            String idempotencyHash,
            String commandReason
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
                    profile_version, rule_version,
                    semantic_cache_policy,
                    cache_status, attempt_count, version,
                    idempotency_key_hash, request_fingerprint,
                    command_reason, display_metrics_json,
                    requires_human_review, created_by,
                    created_at, started_at, completed_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s',
                    %s, '%s', %d, '%s', 'COMPLETED',
                    %s, 'PASS', 91, 'LOW', 'COMPLETED',
                    1, 'push-rules-v1',
                    'BYPASS', 'BYPASSED', 1, 0,
                    '%s', '%s', '%s', '{}', FALSE, '%s',
                    clock_timestamp() - interval '2 minutes',
                    clock_timestamp() - interval '2 minutes',
                    clock_timestamp() - interval '1 minute'
                )
                """.formatted(
                evaluationId,
                PROJECT_ID,
                PARENT_RUN_ID,
                PARENT_RUN_ID,
                SOURCE_ROW_ID,
                ORIGIN_ROW_ID,
                parent,
                contentId,
                revisionNumber,
                trigger,
                contributes,
                idempotencyHash,
                idempotencyHash,
                commandReason,
                OWNER_ID
        ));
    }

    private static void seedBareCorrectedChild(UUID childRunId)
            throws SQLException {
        execute("""
                INSERT INTO push_evaluation_runs (
                    id, project_id, owner_id,
                    source_artifact_uri, source_sha256, source_state,
                    retention_deadline, retention_policy_version,
                    preflight_status, preflight_summary_json,
                    column_mapping_json, input_snapshot_json,
                    profile_id, profile_version,
                    status, progress, total_rows, processed_rows,
                    partial_failure_count, decision_version,
                    created_at, uploaded_at, started_at, updated_at,
                    parent_run_id, root_run_id, run_type,
                    changed_origin_row_id, base_snapshot_hash,
                    input_snapshot_hash, config_fingerprint,
                    parent_decision_version, review_cutoff, version,
                    idempotency_key_hash
                )
                SELECT
                    '%s', project_id, owner_id,
                    source_artifact_uri, source_sha256, source_state,
                    LEAST(
                        source_expires_at,
                        (
                            SELECT retention_deadline
                              FROM push_content_revisions
                             WHERE id = '%s'
                        )
                    ),
                    retention_policy_version,
                    preflight_status, preflight_summary_json,
                    column_mapping_json, input_snapshot_json,
                    profile_id, profile_version,
                    'VALIDATING', 0, total_rows, 0, 0, 0,
                    clock_timestamp(), clock_timestamp(),
                    clock_timestamp(), clock_timestamp(),
                    id, id, 'ROW_CORRECTION', '%s',
                    input_snapshot_hash, repeat('1', 64),
                    config_fingerprint, decision_version,
                    clock_timestamp(), 1, repeat('d', 64)
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(
                childRunId,
                EDITED_CONTENT_ID,
                ORIGIN_ROW_ID,
                PARENT_RUN_ID
        ));
    }

    private static long count(String table, String predicate)
            throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT count(*) FROM " + table + " WHERE " + predicate
             )) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }
}
