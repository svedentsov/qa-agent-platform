package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .AdmissionCommand;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
        .RowDecision;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
        .SoftScore;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
        .Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .BatchFacts;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .ContentMeasurements;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .EvaluationContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .PersistedRowEvaluation;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts
        .ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer
        .RowDuplicateSignal;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.PostgreSQLContainer;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain
        .PushEvaluationAggregationContracts.HARD_GATE_POLICY_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushEvaluationAggregationContracts.SCORE_DEFINITION_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushEvaluationAggregationContracts.THRESHOLD_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
public class PostgresPushCorrectedRunReviewSnapshotTest {

    private static final UUID PROJECT_ID = id("01");
    private static final UUID PROFILE_ID = id("02");
    private static final UUID PARENT_RUN_ID = id("03");
    private static final UUID SELECTED_PARENT_ROW_ID = id("04");
    private static final UUID UNCHANGED_PARENT_ROW_ID = id("05");
    private static final UUID SELECTED_ORIGIN_ID = id("06");
    private static final UUID UNCHANGED_ORIGIN_ID = id("07");
    private static final UUID SELECTED_BASE_CONTENT_ID = id("08");
    private static final UUID SELECTED_EDITED_CONTENT_ID = id("09");
    private static final UUID UNCHANGED_CONTENT_ID = id("0a");
    private static final UUID SELECTED_BASE_EVALUATION_ID = id("0b");
    private static final UUID SELECTED_EDITED_EVALUATION_ID = id("0c");
    private static final UUID UNCHANGED_PARENT_EVALUATION_ID = id("0d");
    private static final UUID REVIEW_BEFORE_ID = id("0e");
    private static final UUID REVIEW_AFTER_ID = id("0f");
    private static final UUID CHILD_RUN_ID = id("10");
    private static final UUID CHILD_APPROVAL_ID = id("11");
    private static final UUID CHILD_ARTIFACT_ID = id("12");
    private static final UUID SELECTED_CHILD_ROW_ID = id("13");
    private static final UUID UNCHANGED_CHILD_ROW_ID = id("14");
    private static final UUID SELECTED_CHILD_EVALUATION_ID = id("15");
    private static final UUID UNCHANGED_CHILD_EVALUATION_ID = id("16");
    private static final UUID STALE_CHILD_RUN_ID = id("17");
    private static final UUID STALE_APPROVAL_ID = id("18");
    private static final UUID STALE_ARTIFACT_ID = id("19");
    private static final UUID WARN_PARENT_ROW_ID = id("21");
    private static final UUID WARN_ORIGIN_ID = id("22");
    private static final UUID WARN_CONTENT_ID = id("23");
    private static final UUID WARN_PARENT_EVALUATION_ID = id("24");
    private static final UUID WARN_CHILD_ROW_ID = id("25");
    private static final UUID WARN_CHILD_EVALUATION_ID = id("26");

    private static final String OWNER = "review-snapshot-owner";
    private static final String SOURCE_HASH = "1".repeat(64);
    private static final String CONFIG_HASH = "2".repeat(64);
    private static final String SELECTED_BASE_HASH = "3".repeat(64);
    private static final String SELECTED_EDITED_HASH = "4".repeat(64);
    private static final String UNCHANGED_HASH = "5".repeat(64);
    private static final String SELECTED_USER_HMAC = "6".repeat(64);
    private static final String UNCHANGED_USER_HMAC = "7".repeat(64);
    private static final String WARN_HASH = "8".repeat(64);
    private static final String WARN_USER_HMAC = "9".repeat(64);
    private static final Instant RETENTION_DEADLINE =
            Instant.parse("2099-01-01T00:00:00Z");

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("push_corrected_review_snapshot")
                    .withUsername("qa")
                    .withPassword("qa");

    private static PostgresPushCorrectedRunRepository correctedRuns;
    private static PostgresPushEvaluationRepository evaluations;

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
                    VALUES ('%s', 'Review snapshot', '%s')
                    """.formatted(PROJECT_ID, OWNER));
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
        R2dbcTransactionManager transactionManager =
                new R2dbcTransactionManager(connectionFactory);
        correctedRuns = new PostgresPushCorrectedRunRepository(
                database,
                transactionManager
        );
        evaluations = new PostgresPushEvaluationRepository(
                database,
                transactionManager,
                new ObjectMapper().findAndRegisterModules()
        );
    }

    @BeforeEach
    public void seedParentBatch() throws SQLException {
        resetFixtureGraph();
        seedProfile();
        seedParentRun();
        seedParentContent();
        seedParentRows();
        seedParentEvaluations();
        seedReviewBeforeAdmission();
    }

    @AfterAll
    public static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    public void inheritsOnlyPreCutoffReviewsAndAggregatesEffectiveVerdicts()
            throws SQLException {
        var created = correctedRuns.admit(command(
                CHILD_RUN_ID,
                CHILD_APPROVAL_ID,
                CHILD_ARTIFACT_ID,
                1,
                "8",
                "9"
        )).block();

        assertThat(created).isNotNull();
        assertThat(snapshotCount(CHILD_RUN_ID, SELECTED_ORIGIN_ID)).isZero();
        assertThat(snapshotCount(CHILD_RUN_ID, UNCHANGED_ORIGIN_ID)).isOne();
        assertThat(snapshotCount(CHILD_RUN_ID, WARN_ORIGIN_ID)).isOne();
        assertThat(snapshotValue(
                CHILD_RUN_ID,
                UNCHANGED_ORIGIN_ID,
                "effective_verdict"
        ))
                .isEqualTo("BLOCK");
        assertThat(snapshotValue(
                CHILD_RUN_ID,
                UNCHANGED_ORIGIN_ID,
                "review_state"
        ))
                .isEqualTo("OVERRIDDEN");
        assertThat(snapshotLong(
                CHILD_RUN_ID,
                UNCHANGED_ORIGIN_ID,
                "review_version"
        )).isOne();
        assertThat(snapshotValue(
                CHILD_RUN_ID,
                UNCHANGED_ORIGIN_ID,
                "parent_review_decision_id"
        )).isEqualTo(REVIEW_BEFORE_ID.toString());
        assertThat(snapshotValue(
                CHILD_RUN_ID,
                WARN_ORIGIN_ID,
                "effective_verdict"
        )).isEqualTo("WARN");
        assertThat(snapshotValue(
                CHILD_RUN_ID,
                WARN_ORIGIN_ID,
                "review_state"
        )).isEqualTo("UNREVIEWED");
        assertThat(snapshotLong(
                CHILD_RUN_ID,
                WARN_ORIGIN_ID,
                "review_version"
        )).isZero();

        seedReviewAfterAdmission(CHILD_RUN_ID);

        assertThat(snapshotValue(
                CHILD_RUN_ID,
                UNCHANGED_ORIGIN_ID,
                "effective_verdict"
        ))
                .isEqualTo("BLOCK");
        assertThat(snapshotValue(
                CHILD_RUN_ID,
                UNCHANGED_ORIGIN_ID,
                "review_state"
        ))
                .isEqualTo("OVERRIDDEN");
        assertThat(snapshotLong(
                CHILD_RUN_ID,
                UNCHANGED_ORIGIN_ID,
                "review_version"
        )).isOne();
        assertThat(snapshotValue(
                CHILD_RUN_ID,
                UNCHANGED_ORIGIN_ID,
                "parent_review_decision_id"
        )).isEqualTo(REVIEW_BEFORE_ID.toString());

        prepareChildEvaluation(CHILD_RUN_ID);
        EvaluationContext context = evaluations.loadEvaluationContext(
                PROJECT_ID,
                CHILD_RUN_ID
        ).block();
        assertThat(context).isNotNull();
        ClaimedJob claim = claimedJob(CHILD_RUN_ID, context.startedAt());
        evaluations.persistEvaluations(
                claim,
                context,
                List.of(
                        selectedChildEvaluation(),
                        unchangedChildEvaluation(),
                        warnChildEvaluation()
                )
        ).block();

        assertChildProjection(
                SELECTED_CHILD_ROW_ID,
                SELECTED_CHILD_EVALUATION_ID,
                "REVIEW",
                "REVIEW",
                "PENDING",
                0
        );
        assertChildProjection(
                UNCHANGED_CHILD_ROW_ID,
                UNCHANGED_CHILD_EVALUATION_ID,
                "PASS",
                "BLOCK",
                "OVERRIDDEN",
                1
        );
        assertChildProjection(
                WARN_CHILD_ROW_ID,
                WARN_CHILD_EVALUATION_ID,
                "WARN",
                "WARN",
                "UNREVIEWED",
                0
        );

        execute("""
                UPDATE push_evaluation_runs
                   SET status = 'AGGREGATING',
                       progress = 0.9,
                       processed_rows = 3,
                       updated_at = clock_timestamp(),
                       version = version + 1
                 WHERE id = '%s'
                """.formatted(CHILD_RUN_ID));
        BatchFacts facts = evaluations.loadBatchFacts(
                PROJECT_ID,
                CHILD_RUN_ID
        ).block();

        assertThat(facts).isNotNull();
        assertThat(facts.rows())
                .extracting(row -> Map.entry(row.rowId(), row.verdict()))
                .containsExactly(
                        Map.entry(SELECTED_CHILD_ROW_ID, Verdict.REVIEW),
                        Map.entry(UNCHANGED_CHILD_ROW_ID, Verdict.BLOCK),
                        Map.entry(WARN_CHILD_ROW_ID, Verdict.WARN)
                );
    }

    @Test
    public void rejectsStaleParentDecisionWithoutCreatingChildArtifacts()
            throws SQLException {
        seedReviewAfterAdmission(null);

        assertThatThrownBy(() -> correctedRuns.admit(command(
                STALE_CHILD_RUN_ID,
                STALE_APPROVAL_ID,
                STALE_ARTIFACT_ID,
                1,
                "a",
                "b"
        )).block())
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(error -> assertThat(
                        ((ResponseStatusException) error).getStatusCode()
                ).isEqualTo(HttpStatus.PRECONDITION_FAILED));

        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_runs
                 WHERE id = '%s'
                """.formatted(STALE_CHILD_RUN_ID))).isZero();
        assertThat(count("""
                SELECT count(*)
                  FROM push_corrected_run_inputs
                 WHERE child_run_id = '%s'
                """.formatted(STALE_CHILD_RUN_ID))).isZero();
        assertThat(count("""
                SELECT count(*)
                  FROM push_corrected_run_review_snapshots
                 WHERE child_run_id = '%s'
                """.formatted(STALE_CHILD_RUN_ID))).isZero();
    }

    private static void seedProfile() throws SQLException {
        execute("""
                INSERT INTO push_evaluation_profiles (
                    id, project_id, name, version, status,
                    profile_schema_version, platform_profile, brand_policy,
                    rules_json, thresholds_json, model_capability_profile,
                    config_fingerprint, created_by
                ) VALUES (
                    '%s', '%s', 'default', 1, 'PUBLISHED',
                    'push-evaluation-profile-v1', '{}', '{}', '{}', '{}',
                    '{}', '%s', '%s'
                )
                """.formatted(
                PROFILE_ID,
                PROJECT_ID,
                CONFIG_HASH,
                OWNER
        ));
    }

    private static void seedParentRun() throws SQLException {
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
                    'pushquality://review-snapshot/source', '%s',
                    'AVAILABLE', '%s', 'push-retention-v1', '%s',
                    '%s', 'READY', '{}',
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
                      "platform":"ANDROID"
                    }'::jsonb,
                    '%s', 1, 'COMPLETED', 1, 3, 3, 0, 95, 'WARN', 1,
                    clock_timestamp() - interval '5 minutes',
                    clock_timestamp() - interval '4 minutes',
                    clock_timestamp() - interval '3 minutes',
                    clock_timestamp() - interval '1 minute',
                    clock_timestamp() - interval '2 minutes',
                    'INITIAL', repeat('c', 64), '%s'
                )
                """.formatted(
                PARENT_RUN_ID,
                PROJECT_ID,
                OWNER,
                SOURCE_HASH,
                RETENTION_DEADLINE,
                RETENTION_DEADLINE,
                RETENTION_DEADLINE,
                PROFILE_ID,
                CONFIG_HASH
        ));
    }

    private static void seedParentContent() throws SQLException {
        execute("""
                INSERT INTO push_content_revisions (
                    id, project_id, origin_row_id,
                    parent_content_revision_id, content_hash,
                    artifact_locator, content_visibility,
                    created_by, created_at, retention_deadline
                ) VALUES
                (
                    '%s', '%s', '%s', NULL, '%s',
                    'pushquality://review-snapshot/selected/base',
                    'AVAILABLE', '%s',
                    clock_timestamp() - interval '4 minutes', '%s'
                ),
                (
                    '%s', '%s', '%s', '%s', '%s',
                    'pushquality://review-snapshot/selected/edited',
                    'AVAILABLE', '%s',
                    clock_timestamp() - interval '3 minutes', '%s'
                ),
                (
                    '%s', '%s', '%s', NULL, '%s',
                    'pushquality://review-snapshot/unchanged',
                    'AVAILABLE', '%s',
                    clock_timestamp() - interval '4 minutes', '%s'
                ),
                (
                    '%s', '%s', '%s', NULL, '%s',
                    'pushquality://review-snapshot/warn',
                    'AVAILABLE', '%s',
                    clock_timestamp() - interval '4 minutes', '%s'
                )
                """.formatted(
                SELECTED_BASE_CONTENT_ID,
                PROJECT_ID,
                SELECTED_ORIGIN_ID,
                SELECTED_BASE_HASH,
                OWNER,
                RETENTION_DEADLINE,
                SELECTED_EDITED_CONTENT_ID,
                PROJECT_ID,
                SELECTED_ORIGIN_ID,
                SELECTED_BASE_CONTENT_ID,
                SELECTED_EDITED_HASH,
                OWNER,
                RETENTION_DEADLINE,
                UNCHANGED_CONTENT_ID,
                PROJECT_ID,
                UNCHANGED_ORIGIN_ID,
                UNCHANGED_HASH,
                OWNER,
                RETENTION_DEADLINE,
                WARN_CONTENT_ID,
                PROJECT_ID,
                WARN_ORIGIN_ID,
                WARN_HASH,
                OWNER,
                RETENTION_DEADLINE
        ));
    }

    private static void seedParentRows() throws SQLException {
        execute("""
                INSERT INTO push_evaluation_rows (
                    id, project_id, run_id, row_number, origin_row_id,
                    user_id_hmac, content_hash,
                    system_verdict, effective_verdict, quality_score,
                    requires_human_review, semantic_state, review_state,
                    source_state, content_visibility, display_metrics_json,
                    row_version, review_version, created_at, updated_at
                ) VALUES
                (
                    '%s', '%s', '%s', 1, '%s', '%s', '%s',
                    'PASS', 'PASS', 100, FALSE, 'NOT_REQUESTED',
                    'UNREVIEWED', 'AVAILABLE', 'AVAILABLE', '{}', 1, 0,
                    clock_timestamp() - interval '4 minutes',
                    clock_timestamp() - interval '2 minutes'
                ),
                (
                    '%s', '%s', '%s', 2, '%s', '%s', '%s',
                    'PASS', 'BLOCK', 100, FALSE, 'NOT_REQUESTED',
                    'OVERRIDDEN', 'AVAILABLE', 'AVAILABLE', '{}', 1, 1,
                    clock_timestamp() - interval '4 minutes',
                    clock_timestamp() - interval '2 minutes'
                ),
                (
                    '%s', '%s', '%s', 3, '%s', '%s', '%s',
                    'WARN', 'WARN', 85, FALSE, 'NOT_REQUESTED',
                    'UNREVIEWED', 'AVAILABLE', 'AVAILABLE', '{}', 1, 0,
                    clock_timestamp() - interval '4 minutes',
                    clock_timestamp() - interval '2 minutes'
                )
                """.formatted(
                SELECTED_PARENT_ROW_ID,
                PROJECT_ID,
                PARENT_RUN_ID,
                SELECTED_ORIGIN_ID,
                SELECTED_USER_HMAC,
                SELECTED_BASE_HASH,
                UNCHANGED_PARENT_ROW_ID,
                PROJECT_ID,
                PARENT_RUN_ID,
                UNCHANGED_ORIGIN_ID,
                UNCHANGED_USER_HMAC,
                UNCHANGED_HASH,
                WARN_PARENT_ROW_ID,
                PROJECT_ID,
                PARENT_RUN_ID,
                WARN_ORIGIN_ID,
                WARN_USER_HMAC,
                WARN_HASH
        ));
    }

    private static void seedParentEvaluations() throws SQLException {
        seedParentEvaluation(
                SELECTED_BASE_EVALUATION_ID,
                SELECTED_PARENT_ROW_ID,
                SELECTED_ORIGIN_ID,
                SELECTED_BASE_CONTENT_ID,
                null,
                1,
                "BATCH_INITIAL",
                true,
                "PASS",
                "d"
        );
        seedParentEvaluation(
                SELECTED_EDITED_EVALUATION_ID,
                SELECTED_PARENT_ROW_ID,
                SELECTED_ORIGIN_ID,
                SELECTED_EDITED_CONTENT_ID,
                SELECTED_BASE_EVALUATION_ID,
                2,
                "EDITED_CONTENT",
                false,
                "PASS",
                "e"
        );
        seedParentEvaluation(
                UNCHANGED_PARENT_EVALUATION_ID,
                UNCHANGED_PARENT_ROW_ID,
                UNCHANGED_ORIGIN_ID,
                UNCHANGED_CONTENT_ID,
                null,
                1,
                "BATCH_INITIAL",
                true,
                "PASS",
                "f"
        );
        seedParentEvaluation(
                WARN_PARENT_EVALUATION_ID,
                WARN_PARENT_ROW_ID,
                WARN_ORIGIN_ID,
                WARN_CONTENT_ID,
                null,
                1,
                "BATCH_INITIAL",
                true,
                "WARN",
                "a"
        );
        execute("""
                UPDATE push_evaluation_rows
                   SET initial_row_evaluation_id = '%s',
                       latest_row_evaluation_id = '%s'
                 WHERE id = '%s';
                UPDATE push_evaluation_rows
                   SET initial_row_evaluation_id = '%s',
                       latest_row_evaluation_id = '%s'
                 WHERE id = '%s';
                UPDATE push_evaluation_rows
                   SET initial_row_evaluation_id = '%s',
                       latest_row_evaluation_id = '%s'
                 WHERE id = '%s'
                """.formatted(
                SELECTED_BASE_EVALUATION_ID,
                SELECTED_EDITED_EVALUATION_ID,
                SELECTED_PARENT_ROW_ID,
                UNCHANGED_PARENT_EVALUATION_ID,
                UNCHANGED_PARENT_EVALUATION_ID,
                UNCHANGED_PARENT_ROW_ID,
                WARN_PARENT_EVALUATION_ID,
                WARN_PARENT_EVALUATION_ID,
                WARN_PARENT_ROW_ID
        ));
    }

    private static void seedParentEvaluation(
            UUID evaluationId,
            UUID rowId,
            UUID originId,
            UUID contentId,
            UUID parentEvaluationId,
            int revision,
            String trigger,
            boolean contributes,
            String systemVerdict,
            String hashCharacter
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
                    quality_score, semantic_state, profile_version,
                    rule_version,
                    semantic_cache_policy,
                    cache_status, attempt_count, version,
                    idempotency_key_hash, request_fingerprint,
                    command_reason, display_metrics_json,
                    requires_human_review, created_by,
                    created_at, started_at, completed_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s',
                    %s, '%s', %d, '%s', 'COMPLETED',
                    %s, '%s', 100, 'NOT_REQUESTED', 1,
                    'push-rules-v1',
                    'BYPASS', 'BYPASSED', 1, 0,
                    repeat('%s', 64), repeat('%s', 64),
                    '%s', '{}', FALSE, '%s',
                    clock_timestamp() - interval '3 minutes',
                    clock_timestamp() - interval '3 minutes',
                    clock_timestamp() - interval '2 minutes'
                )
                """.formatted(
                evaluationId,
                PROJECT_ID,
                PARENT_RUN_ID,
                PARENT_RUN_ID,
                rowId,
                originId,
                parent,
                contentId,
                revision,
                trigger,
                contributes,
                systemVerdict,
                hashCharacter,
                hashCharacter,
                "EDITED_CONTENT".equals(trigger)
                        ? "USER_REASON_SHA256:" + "a".repeat(64)
                        : "SYSTEM_BATCH_EVALUATION",
                OWNER
        ));
    }

    private static void seedReviewBeforeAdmission() throws SQLException {
        execute("""
                INSERT INTO push_row_review_projections (
                    row_evaluation_id, project_id, effective_verdict,
                    review_state, review_version, updated_at
                ) VALUES (
                    '%s', '%s', 'BLOCK', 'OVERRIDDEN', 1,
                    clock_timestamp() - interval '90 seconds'
                );
                INSERT INTO push_row_review_decisions (
                    id, project_id, row_evaluation_id, finding_id,
                    action, reason, previous_effective_verdict,
                    new_effective_verdict, decision_version,
                    created_by, created_at
                ) VALUES (
                    '%s', '%s', '%s', NULL,
                    'BLOCK_ROW', 'confirmed before admission',
                    'PASS', 'BLOCK', 1, '%s',
                    clock_timestamp() - interval '90 seconds'
                )
                """.formatted(
                UNCHANGED_PARENT_EVALUATION_ID,
                PROJECT_ID,
                REVIEW_BEFORE_ID,
                PROJECT_ID,
                UNCHANGED_PARENT_EVALUATION_ID,
                OWNER
        ));
    }

    private static void seedReviewAfterAdmission(UUID admittedChild)
            throws SQLException {
        String after = admittedChild == null
                ? "clock_timestamp()"
                : "(SELECT review_cutoff + interval '1 second' "
                + "FROM push_evaluation_runs WHERE id = '"
                + admittedChild + "')";
        execute("""
                INSERT INTO push_row_review_decisions (
                    id, project_id, row_evaluation_id, finding_id,
                    action, reason, previous_effective_verdict,
                    new_effective_verdict, decision_version,
                    created_by, created_at
                ) VALUES (
                    '%s', '%s', '%s', NULL,
                    'APPROVE_ROW', 'changed after admission',
                    'BLOCK', 'PASS', 2, '%s', %s
                );
                UPDATE push_row_review_projections
                   SET effective_verdict = 'PASS',
                       review_state = 'APPROVED',
                       review_version = 2,
                       updated_at = %s
                 WHERE row_evaluation_id = '%s';
                UPDATE push_evaluation_rows
                   SET effective_verdict = 'PASS',
                       review_state = 'APPROVED',
                       review_version = 2,
                       updated_at = GREATEST(updated_at, %s)
                 WHERE id = '%s';
                UPDATE push_evaluation_runs
                   SET decision_version = 2,
                       updated_at = GREATEST(updated_at, %s)
                 WHERE id = '%s'
                """.formatted(
                REVIEW_AFTER_ID,
                PROJECT_ID,
                UNCHANGED_PARENT_EVALUATION_ID,
                OWNER,
                after,
                after,
                UNCHANGED_PARENT_EVALUATION_ID,
                after,
                UNCHANGED_PARENT_ROW_ID,
                after,
                PARENT_RUN_ID
        ));
    }

    private static AdmissionCommand command(
            UUID childRunId,
            UUID approvalId,
            UUID artifactId,
            long expectedDecisionVersion,
            String idempotencyCharacter,
            String requestCharacter
    ) {
        return new AdmissionCommand(
                childRunId,
                PARENT_RUN_ID,
                PROJECT_ID,
                SELECTED_PARENT_ROW_ID,
                SELECTED_EDITED_EVALUATION_ID,
                approvalId,
                artifactId,
                OWNER,
                "pushquality://review-snapshot/source",
                SOURCE_HASH,
                correctionLocator(childRunId, artifactId),
                "d".repeat(64),
                SELECTED_EDITED_HASH,
                RETENTION_DEADLINE,
                expectedDecisionVersion,
                idempotencyCharacter.repeat(64),
                requestCharacter.repeat(64),
                "c".repeat(64),
                Instant.now()
        );
    }

    private static String correctionLocator(UUID childRunId, UUID artifactId) {
        return "pushquality://projects/" + PROJECT_ID + "/runs/"
                + childRunId + "/normalized/" + artifactId;
    }

    private static void prepareChildEvaluation(UUID childRunId)
            throws SQLException {
        execute("""
                UPDATE push_evaluation_runs
                   SET status = 'EVALUATING',
                       progress = 0.1,
                       updated_at = clock_timestamp(),
                       version = version + 1
                 WHERE id = '%s';
                UPDATE push_evaluation_jobs
                   SET status = 'CLAIMED',
                       checkpoint_row_number = 0,
                       attempt_count = 1,
                       lease_owner = 'review-snapshot-worker',
                       lease_token = '%s',
                       lease_expires_at = '%s',
                       updated_at = clock_timestamp()
                 WHERE run_id = '%s';
                INSERT INTO push_evaluation_rows (
                    id, project_id, run_id, row_number, origin_row_id,
                    user_id_hmac, content_hash, created_at, updated_at
                ) VALUES
                (
                    '%s', '%s', '%s', 1, '%s', '%s', '%s',
                    clock_timestamp(), clock_timestamp()
                ),
                (
                    '%s', '%s', '%s', 2, '%s', '%s', '%s',
                    clock_timestamp(), clock_timestamp()
                ),
                (
                    '%s', '%s', '%s', 3, '%s', '%s', '%s',
                    clock_timestamp(), clock_timestamp()
                )
                """.formatted(
                childRunId,
                id("20"),
                RETENTION_DEADLINE,
                childRunId,
                SELECTED_CHILD_ROW_ID,
                PROJECT_ID,
                childRunId,
                SELECTED_ORIGIN_ID,
                SELECTED_USER_HMAC,
                SELECTED_EDITED_HASH,
                UNCHANGED_CHILD_ROW_ID,
                PROJECT_ID,
                childRunId,
                UNCHANGED_ORIGIN_ID,
                UNCHANGED_USER_HMAC,
                UNCHANGED_HASH,
                WARN_CHILD_ROW_ID,
                PROJECT_ID,
                childRunId,
                WARN_ORIGIN_ID,
                WARN_USER_HMAC,
                WARN_HASH
        ));
    }

    private static ClaimedJob claimedJob(UUID childRunId, Instant startedAt) {
        return new ClaimedJob(
                childRunId,
                PROJECT_ID,
                RunStatus.EVALUATING,
                0,
                1,
                "review-snapshot-worker",
                id("20"),
                RETENTION_DEADLINE,
                1,
                startedAt
        );
    }

    private static PersistedRowEvaluation selectedChildEvaluation() {
        return childEvaluation(
                SELECTED_CHILD_ROW_ID,
                SELECTED_ORIGIN_ID,
                SELECTED_EDITED_CONTENT_ID,
                SELECTED_CHILD_EVALUATION_ID,
                1,
                SELECTED_USER_HMAC,
                SELECTED_EDITED_HASH,
                "1",
                Verdict.REVIEW,
                true,
                BigDecimal.valueOf(80)
        );
    }

    private static PersistedRowEvaluation unchangedChildEvaluation() {
        return childEvaluation(
                UNCHANGED_CHILD_ROW_ID,
                UNCHANGED_ORIGIN_ID,
                UNCHANGED_CONTENT_ID,
                UNCHANGED_CHILD_EVALUATION_ID,
                2,
                UNCHANGED_USER_HMAC,
                UNCHANGED_HASH,
                "2",
                Verdict.PASS,
                false,
                BigDecimal.valueOf(100)
        );
    }

    private static PersistedRowEvaluation warnChildEvaluation() {
        return childEvaluation(
                WARN_CHILD_ROW_ID,
                WARN_ORIGIN_ID,
                WARN_CONTENT_ID,
                WARN_CHILD_EVALUATION_ID,
                3,
                WARN_USER_HMAC,
                WARN_HASH,
                "3",
                Verdict.WARN,
                false,
                BigDecimal.valueOf(85)
        );
    }

    private static PersistedRowEvaluation childEvaluation(
            UUID rowId,
            UUID originId,
            UUID contentId,
            UUID evaluationId,
            int rowNumber,
            String userHmac,
            String contentHash,
            String fingerprintCharacter,
            Verdict verdict,
            boolean requiresReview,
            BigDecimal score
    ) {
        SoftScore softScore = new SoftScore(
                score,
                Map.of("clarity", score),
                SCORE_DEFINITION_VERSION
        );
        RowDecision decision = new RowDecision(
                rowId,
                softScore,
                verdict,
                null,
                requiresReview,
                0,
                THRESHOLD_VERSION,
                HARD_GATE_POLICY_VERSION
        );
        return new PersistedRowEvaluation(
                rowId,
                originId,
                contentId,
                evaluationId,
                rowNumber,
                userHmac,
                contentHash,
                fingerprintCharacter.repeat(64),
                List.of(),
                decision,
                new RowDuplicateSignal(rowId, null, 1, null, 1),
                ContentMeasurements.unavailable(),
                Instant.now().plusSeconds(5)
        );
    }

    private static void assertChildProjection(
            UUID rowId,
            UUID evaluationId,
            String systemVerdict,
            String effectiveVerdict,
            String reviewState,
            long reviewVersion
    ) throws SQLException {
        assertThat(count("""
                SELECT count(*)
                  FROM push_evaluation_rows
                 WHERE id = '%s'
                   AND system_verdict = '%s'
                   AND effective_verdict = '%s'
                   AND review_state = '%s'
                   AND review_version = %d
                """.formatted(
                rowId,
                systemVerdict,
                effectiveVerdict,
                reviewState,
                reviewVersion
        ))).isOne();
        assertThat(count("""
                SELECT count(*)
                  FROM push_row_review_projections
                 WHERE row_evaluation_id = '%s'
                   AND effective_verdict = '%s'
                   AND review_state = '%s'
                   AND review_version = %d
                """.formatted(
                evaluationId,
                effectiveVerdict,
                reviewState,
                reviewVersion
        ))).isOne();
    }

    private static long snapshotCount(UUID childRunId, UUID originId)
            throws SQLException {
        return count("""
                SELECT count(*)
                  FROM push_corrected_run_review_snapshots
                 WHERE child_run_id = '%s'
                   AND origin_row_id = '%s'
                """.formatted(childRunId, originId));
    }

    private static String snapshotValue(
            UUID childRunId,
            UUID originId,
            String column
    )
            throws SQLException {
        return text("""
                SELECT %s::text
                  FROM push_corrected_run_review_snapshots
                 WHERE child_run_id = '%s'
                   AND origin_row_id = '%s'
                """.formatted(column, childRunId, originId));
    }

    private static long snapshotLong(
            UUID childRunId,
            UUID originId,
            String column
    )
            throws SQLException {
        return count("""
                SELECT %s
                  FROM push_corrected_run_review_snapshots
                 WHERE child_run_id = '%s'
                   AND origin_row_id = '%s'
                """.formatted(column, childRunId, originId));
    }

    private static void execute(String sql) throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static void resetFixtureGraph() throws SQLException {
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            PushQualityMigrationTestSupport
                    .truncateFixtureGraphWithV753LineageReset(
                            statement,
                            """
                            TRUNCATE TABLE
                                push_evaluation_profiles,
                                push_content_revisions
                            CASCADE
                            """
                    );
        }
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

    private static UUID id(String suffix) {
        return UUID.fromString(
                "8c000000-0000-0000-0000-0000000000" + suffix
        );
    }
}
