package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort;
import com.svedentsov.qa.pushquality.application
        .PushQualityAuditReceiptBoundary;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .RowEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.Resource;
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

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

@Tag("push-quality-postgres")
class PushQualityMigrationPostgresTest {

    private static final String PROJECT_ID = "10000000-0000-0000-0000-000000000001";
    private static final String PROFILE_ID = "20000000-0000-0000-0000-000000000001";
    private static final String RUN_ID = "30000000-0000-0000-0000-000000000001";
    private static final String LEGACY_READY_RUN_ID =
            "30000000-0000-0000-0000-000000000002";
    private static final String LEGACY_MAPPING_RUN_ID =
            "30000000-0000-0000-0000-000000000003";
    private static final String LEGACY_ORIGIN_ID =
            "40000000-0000-0000-0000-000000000001";
    private static final String LEGACY_CONTENT_ID =
            "50000000-0000-0000-0000-000000000001";
    private static final String LEGACY_ROW_ID =
            "60000000-0000-0000-0000-000000000001";
    private static final String LEGACY_ROW_EVALUATION_ID =
            "70000000-0000-0000-0000-000000000001";
    private static final String RETAINED_EVALUATOR_CODE =
            "TOV_MIGRATION_RETAINED";
    private static final String RETAINED_PROMPT_VERSION_ID =
            "80000000-0000-0000-0000-000000000001";
    private static final String RETAINED_PROMPT_ARTIFACT_ID =
            "80000000-0000-0000-0000-000000000002";
    private static final AtomicInteger ROW_NUMBER = new AtomicInteger(1_000);

    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_pushquality")
            .withUsername("qa")
            .withPassword("qa");

    @BeforeAll
    static void migrate() throws SQLException {
        postgres.start();
        try (Connection connection = postgres.createConnection("");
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
                    VALUES ('%s', 'Push quality test', 'migration-test')
                    """.formatted(PROJECT_ID));
            createAuditBaseline(statement);
            PushQualityMigrationTestSupport
                    .createChatSourceBindingBaseline(statement);
        }

        Flyway throughV470 = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .baselineVersion("466")
                .target("470")
                .load();
        throughV470.baseline();
        PushQualityMigrationTestSupport.migrateAllPending(throughV470);

        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_runs (
                        id, project_id, owner_id, preflight_status, status, run_type,
                        created_at, uploaded_at
                    ) VALUES
                        ('%s', '%s', 'legacy-owner', 'PASSED', 'UPLOADED', 'INITIAL',
                         now(), now()),
                        ('%s', '%s', 'legacy-owner', 'FAILED', 'UPLOADED', 'INITIAL',
                         now(), now())
                    """.formatted(
                    LEGACY_READY_RUN_ID,
                    PROJECT_ID,
                    LEGACY_MAPPING_RUN_ID,
                    PROJECT_ID
            ));
            statement.executeUpdate("""
                    INSERT INTO push_content_revisions (
                        id, project_id, origin_row_id, content_hash,
                        encrypted_artifact_locator, content_visibility,
                        created_by, created_at, retention_deadline
                    ) VALUES (
                        '%s', '%s', '%s', repeat('1', 64),
                        'pushquality://legacy/content', 'AVAILABLE',
                        'migration-test', now() - interval '3 minutes',
                        now() + interval '1 day'
                    )
                    """.formatted(
                    LEGACY_CONTENT_ID,
                    PROJECT_ID,
                    LEGACY_ORIGIN_ID
            ));
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_rows (
                        id, project_id, run_id, row_number, origin_row_id,
                        user_id_hmac, content_hash, requires_human_review,
                        display_metrics_json, created_at, updated_at
                    ) VALUES (
                        '%s', '%s', '%s', 1, '%s',
                        repeat('2', 64), repeat('1', 64), true,
                        '{"titleGraphemes":11}', now() - interval '3 minutes',
                        now() - interval '1 minute'
                    )
                    """.formatted(
                    LEGACY_ROW_ID,
                    PROJECT_ID,
                    LEGACY_READY_RUN_ID,
                    LEGACY_ORIGIN_ID
            ));
            statement.executeUpdate("""
                    INSERT INTO push_row_evaluations (
                        id, project_id, source_run_id, root_run_id,
                        source_row_id, origin_row_id, content_revision_id,
                        revision_number, trigger, status,
                        contributes_to_batch_verdict, system_verdict,
                        quality_score, max_severity, profile_version,
                        rule_version, recommendation_policy_version,
                        idempotency_key_hash, created_by, created_at,
                        started_at, completed_at
                    ) VALUES (
                        '%s', '%s', '%s', '%s',
                        '%s', '%s', '%s',
                        1, 'BATCH_INITIAL', 'COMPLETED',
                        true, 'PASS', 98.5, 'INFO', 1,
                        'rules-v1', 'recommendations-v1',
                        repeat('3', 64), 'migration-test',
                        now() - interval '3 minutes',
                        now() - interval '2 minutes',
                        now() - interval '1 minute'
                    )
                    """.formatted(
                    LEGACY_ROW_EVALUATION_ID,
                    PROJECT_ID,
                    LEGACY_READY_RUN_ID,
                    LEGACY_READY_RUN_ID,
                    LEGACY_ROW_ID,
                    LEGACY_ORIGIN_ID,
                    LEGACY_CONTENT_ID
            ));
            statement.executeUpdate("""
                    UPDATE push_evaluation_rows
                       SET initial_row_evaluation_id = '%s',
                           latest_row_evaluation_id = '%s'
                     WHERE id = '%s'
                    """.formatted(
                    LEGACY_ROW_EVALUATION_ID,
                    LEGACY_ROW_EVALUATION_ID,
                    LEGACY_ROW_ID
            ));
        }

        Flyway throughV578 = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .baselineVersion("466")
                .target("578")
                .load();
        PushQualityMigrationTestSupport.migrateAllPending(throughV578);

        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            insertRetainedEvaluatorAndPrompt(statement);
        }

        Flyway flyway = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .baselineVersion("466")
                .load();
        PushQualityMigrationTestSupport.migrateAllPending(flyway);
        flyway.validate();
        PushQualityMigrationTestSupport.assertRepeatIsNoOp(flyway);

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
                        '{}', '{}', '{}', '{}', '{}', repeat('a', 64), 'migration-test'
                    )
                    """.formatted(PROFILE_ID, PROJECT_ID));
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_runs (
                        id, project_id, owner_id, source_artifact_uri, source_sha256,
                        preflight_status, status, run_type, created_at, uploaded_at
                    ) VALUES (
                        '%s', '%s', 'owner-1', 'pushquality://source/one',
                        repeat('b', 64), 'READY', 'UPLOADED', 'INITIAL', now(), now()
                    )
                    """.formatted(RUN_ID, PROJECT_ID));
        }
    }

    @AfterAll
    static void stopPostgres() {
        postgres.stop();
    }

    @Test
    void migrationCreatesPushSchemaWithoutRawContentOrPublicGrants() throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.tables
                     WHERE table_schema = 'public'
                       AND table_name LIKE 'push_%'
                    """)).isPositive();
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.columns
                     WHERE table_schema = 'public'
                       AND table_name LIKE 'push_%'
                       AND column_name IN (
                           'user_id', 'title', 'body', 'raw_content',
                           'model_response', 'reasoning', 'chain_of_thought'
                       )
                    """)).isZero();
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.role_table_grants
                     WHERE table_schema = 'public'
                       AND table_name LIKE 'push_%'
                       AND grantee = 'PUBLIC'
                    """)).isZero();
        }
    }

    @Test
    void headPhysicallyRetiresImprovementAndRemediationStorage() throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.columns
                     WHERE table_schema = 'public'
                       AND table_name IN (
                           'push_row_evaluations',
                           'push_evaluation_findings'
                       )
                       AND (
                           column_name IN (
                               'recommendation_policy_version',
                               'improvement_plan_json',
                               'requires_external_fact'
                           )
                           OR column_name LIKE 'remediation%'
                       )
                    """)).isZero();
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM pg_class
                     WHERE oid = to_regclass(
                         'public.push_semantic_finding_lineage'
                     )
                    """)).isZero();
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM pg_constraint
                     WHERE pg_get_constraintdef(oid) LIKE '%REMEDIATION_PLAN%'
                    """)).isZero();
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM pg_proc
                     WHERE pronamespace = 'public'::regnamespace
                       AND proname IN (
                           'guard_terminal_push_row_evaluation',
                           'promote_push_evaluation_batch',
                           'push_quality_product_row_snapshots_v1',
                           'reserve_push_semantic_budget_attempt',
                           'reserve_push_semantic_budget_attempt_schema_aware'
                       )
                       AND lower(pg_get_functiondef(oid)) ~
                           '(remediation|improvement_plan|recommendation_policy)'
                    """)).isZero();
        }
    }

    @Test
    void headAllowsShippedPackagedEvaluatorsToRemainDraft() throws SQLException {
        try (Connection connection = postgres.createConnection("")) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("""
                        INSERT INTO push_evaluator_definitions (
                            project_id, evaluator_code, family_code,
                            ownership_kind, lifecycle_state, restore_state,
                            label, description, definition_revision,
                            ever_bound, ever_executed,
                            created_by, created_at, updated_by, updated_at,
                            archived_by, archived_at, archive_reason
                        ) VALUES (
                            '%s', 'PACKAGED_DRAFT_MIGRATION_PROBE', 'FORMAT',
                            'PACKAGED', 'DRAFT', NULL,
                            'Packaged draft probe',
                            'Verifies clean-rollout seed lifecycle compatibility.',
                            1, FALSE, FALSE,
                            'migration-test', now(), 'migration-test', now(),
                            NULL, NULL, NULL
                        )
                        """.formatted(PROJECT_ID));

                assertThat(scalar(statement, """
                        SELECT count(*)
                          FROM push_evaluator_definitions
                         WHERE project_id = '%s'
                           AND evaluator_code =
                               'PACKAGED_DRAFT_MIGRATION_PROBE'
                           AND ownership_kind = 'PACKAGED'
                           AND lifecycle_state = 'DRAFT'
                        """.formatted(PROJECT_ID))).isEqualTo(1);
            } finally {
                connection.rollback();
            }
        }
    }

    @Test
    void operationLedgerContractIsQueryableVersionedAndRuntimeReadable() throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            String versionedKeyHash = "7".repeat(64);
            String versionedRequestFingerprint = "8".repeat(64);
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_run_commands (
                        id, project_id, run_id, command_type,
                        idempotency_key_hash, actor_id, reason_code,
                        previous_run_status, result_run_status,
                        operation_generation, request_fingerprint,
                        occurred_at
                    ) VALUES (
                        'f1200000-0000-0000-0000-000000000001',
                        '%s', '%s', 'CANCEL', '%s', 'ref11-test',
                        'REF11_VERSIONED_OPERATION',
                        'UPLOADED', 'CANCELLED', 7, '%s', now()
                    )
                    """.formatted(
                    PROJECT_ID,
                    RUN_ID,
                    versionedKeyHash,
                    versionedRequestFingerprint
            ));
            String legacyKeyHash = "9".repeat(64);
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_run_commands (
                        id, project_id, run_id, command_type,
                        idempotency_key_hash, actor_id, reason_code,
                        previous_run_status, result_run_status, occurred_at
                    ) VALUES (
                        'f1200000-0000-0000-0000-000000000002',
                        '%s', '%s', 'DRAFT_EXPIRE', '%s', 'ref11-test',
                        'REF11_LEGACY_OPERATION',
                        'UPLOADED', 'CANCELLED', now()
                    )
                    """.formatted(
                    PROJECT_ID,
                    RUN_ID,
                    legacyKeyHash
            ));
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.columns
                     WHERE table_schema = 'public'
                       AND table_name IN (
                           'push_evaluation_run_commands',
                           'push_row_evaluation_commands',
                           'push_corrected_run_inputs',
                           'push_evaluation_exports',
                           'push_personalization_decisions',
                           'push_personalization_send_events',
                           'push_personalization_outcomes'
                       )
                       AND column_name = 'operation_generation'
                    """)).isEqualTo(7);
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.columns
                     WHERE table_schema = 'public'
                       AND table_name IN (
                           'push_evaluation_run_commands',
                           'push_personalization_decisions',
                           'push_personalization_send_events',
                           'push_personalization_outcomes'
                       )
                       AND column_name = 'request_fingerprint'
                       AND is_nullable = 'NO'
                    """)).isEqualTo(4);
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.views
                     WHERE table_schema = 'public'
                       AND table_name = 'push_quality_operation_ledger_v1'
                    """)).isOne();
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM push_quality_operation_ledger_v1
                     WHERE operation_generation >= 0
                       AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
                       AND request_fingerprint ~ '^[0-9a-f]{64}$'
                    """)).isGreaterThanOrEqualTo(2);
            assertThat(text(statement, """
                    SELECT operation_kind || ':' || scope_type || ':'
                           || scope_primary_id || ':'
                           || operation_generation || ':'
                           || idempotency_key_hash || ':'
                           || request_fingerprint
                      FROM push_quality_operation_ledger_v1
                     WHERE idempotency_key_hash = '%s'
                    """.formatted(versionedKeyHash))).isEqualTo(
                    "RUN_CANCEL:RUN:" + RUN_ID + ":7:"
                            + versionedKeyHash + ":"
                            + versionedRequestFingerprint
            );
            assertThat(text(statement, """
                    SELECT operation_generation || ':'
                           || request_fingerprint
                      FROM push_quality_operation_ledger_v1
                     WHERE idempotency_key_hash = '%s'
                    """.formatted(legacyKeyHash)))
                    .isEqualTo("0:" + legacyKeyHash);
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.role_table_grants
                     WHERE table_schema = 'public'
                       AND table_name = 'push_quality_operation_ledger_v1'
                       AND grantee = 'qa_runtime'
                       AND privilege_type = 'SELECT'
                    """)).isOne();
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.role_table_grants
                     WHERE table_schema = 'public'
                       AND table_name = 'push_quality_operation_ledger_v1'
                       AND grantee = 'PUBLIC'
                    """)).isZero();
        }
    }

    @Test
    void cutoverRemovesLegacyRunsAndRegistersClosedAuditBoundary() throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM push_evaluation_runs
                     WHERE id IN ('%s', '%s')
                    """.formatted(
                    LEGACY_READY_RUN_ID,
                    LEGACY_MAPPING_RUN_ID
            ))).isZero();

            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM audit_retention_policies
                     WHERE retention_class = 'PUSH_QUALITY_AUDIT'
                       AND retain_for = interval '365 days'
                       AND enabled
                       AND updated_by = 'PCQG-E0-08_APPROVED'
                    """)).isOne();

            insertValidPushQualityCoordinates(statement, "audit_runtime_source_receipts");
            insertValidPushQualityCoordinates(statement, "audit_source_expectations");

            assertThatThrownBy(() -> statement.executeUpdate("""
                    INSERT INTO audit_runtime_source_receipts (
                        producer_id, expected_event_type, occurred_at, source_system,
                        source_record_type, source_record_id, source_sequence
                    ) VALUES (
                        'pushquality-boundary', 'pushquality.upload.completed', now(),
                        'pushquality', 'push_evaluation_lifecycle_event',
                        '30000000-0000-0000-0000-000000000001', 0
                    )
                    """))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("ck_audit_runtime_receipt_contract");

            assertThatThrownBy(() -> statement.executeUpdate("""
                    INSERT INTO audit_source_expectations (
                        producer_id, expected_event_type, expected_at, source_system,
                        source_record_type, source_record_id, source_sequence
                    ) VALUES (
                        'pushquality-boundary', 'pushquality.export.completed', now(),
                        'pushquality', 'push_evaluation_lifecycle_event',
                        '30000000-0000-0000-0000-000000000001:EXPORT_COMPLETED', 0
                    )
                    """))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("ck_audit_source_expectation_contract");
        }
    }

    @Test
    void databaseEnforcesExplicitStartAndFreezesStartedConfiguration() throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE push_evaluation_runs
                       SET status = 'EVALUATING'
                     WHERE id = '%s'
                    """.formatted(RUN_ID)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("chk_push_evaluation_runs_");

            statement.executeUpdate("""
                    UPDATE push_evaluation_runs
                       SET status = 'VALIDATING',
                           started_at = now(),
                           profile_id = '%s',
                           profile_version = 1,
                           column_mapping_json = '{"userId":"user_id","title":"title","body":"body"}',
                           input_snapshot_json = '{"schemaVersion":"push-input-snapshot-v1"}',
                           input_snapshot_hash = repeat('c', 64),
                           config_fingerprint = repeat('d', 64),
                           updated_at = now()
                     WHERE id = '%s'
                    """.formatted(PROFILE_ID, RUN_ID));

            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE push_evaluation_runs
                       SET column_mapping_json = '{"body":"different"}'
                     WHERE id = '%s'
                    """.formatted(RUN_ID)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("snapshot is immutable");
        }
    }

    @Test
    void publishedProfilesAreImmutableAndRuntimeHasOnlyDeclaredAccess() throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE push_evaluation_profiles
                       SET name = 'changed'
                     WHERE id = '%s'
                    """.formatted(PROFILE_ID)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("profiles are immutable");

            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.role_table_grants
                     WHERE table_schema = 'public'
                       AND table_name LIKE 'push_%'
                       AND grantee = 'qa_runtime'
                    """)).isGreaterThan(0L);
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.role_table_grants
                     WHERE table_schema = 'public'
                       AND table_name IN (
                           'push_content_revisions',
                           'push_evaluation_findings',
                           'push_row_review_decisions',
                           'push_row_metric_results',
                           'push_evaluation_state_events'
                       )
                       AND grantee = 'qa_runtime'
                       AND privilege_type = 'DELETE'
                    """)).isZero();
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.role_table_grants
                     WHERE table_schema = 'public'
                       AND table_name IN (
                           'push_dashboard_snapshots',
                           'push_dashboard_snapshot_tokens'
                       )
                       AND grantee = 'qa_runtime'
                       AND privilege_type = 'DELETE'
                    """)).isEqualTo(2L);
        }
    }

    @Test
    void commandLedgerIsAppendOnlyAndNonClaimedJobsCannotRetainLeases()
            throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThatThrownBy(() -> statement.executeUpdate("""
                    INSERT INTO push_evaluation_jobs (
                        run_id, project_id, status, checkpoint_row_number,
                        lease_owner, lease_token, lease_expires_at,
                        next_attempt_at, created_at, updated_at
                    ) VALUES (
                        '%s', '%s', 'RETRY_WAIT', 0,
                        'stale-worker', gen_random_uuid(), now() + interval '1 minute',
                        now(), now(), now()
                    )
                    """.formatted(RUN_ID, PROJECT_ID)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("chk_push_evaluation_jobs_lease");

            statement.executeUpdate("""
                    INSERT INTO push_evaluation_run_commands (
                        id, project_id, run_id, command_type,
                        idempotency_key_hash, actor_id, reason_code,
                        previous_run_status, result_run_status, occurred_at
                    ) VALUES (
                        gen_random_uuid(), '%s', '%s', 'DRAFT_EXPIRE',
                        repeat('f', 64), 'retention-worker', 'DRAFT_EXPIRED',
                        'UPLOADED', 'CANCELLED', now()
                    )
                    """.formatted(PROJECT_ID, RUN_ID));

            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE push_evaluation_run_commands
                       SET reason_code = 'CHANGED'
                     WHERE run_id = '%s'
                    """.formatted(RUN_ID)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("append-only");

            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.role_table_grants
                     WHERE table_schema = 'public'
                       AND table_name = 'push_evaluation_run_commands'
                       AND grantee = 'qa_runtime'
                       AND privilege_type IN ('UPDATE', 'DELETE')
                    """)).isZero();
        }
    }

    @Test
    void cutoverRemovesLegacyRetentionStateAndEnforcesWorkCoordinates()
            throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM push_evaluation_runs
                     WHERE id IN ('%s', '%s')
                    """.formatted(LEGACY_READY_RUN_ID, LEGACY_MAPPING_RUN_ID)))
                    .isZero();
            assertThat(scalar(statement, """
                    SELECT count(*) FROM push_retention_work
                    """)).isZero();

            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM pg_indexes
                     WHERE schemaname = 'public'
                       AND indexname IN (
                           'idx_push_evaluation_runs_draft_expiry',
                           'idx_push_evaluation_runs_source_expiry',
                           'idx_push_evaluation_runs_metadata_expiry',
                           'idx_push_retention_work_claim'
                       )
                    """)).isEqualTo(4L);

            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.role_usage_grants
                     WHERE object_schema = 'public'
                       AND object_name = 'push_retention_sync_ticket_seq'
                       AND object_type = 'SEQUENCE'
                       AND grantee = 'qa_runtime'
                       AND privilege_type = 'USAGE'
                    """)).isOne();

            assertThatThrownBy(() -> statement.executeUpdate("""
                    INSERT INTO push_retention_work (
                        id, policy_version, work_type, project_id,
                        resource_id, run_id, export_id, status, phase
                    ) VALUES (
                        gen_random_uuid(), 'push-retention-v1', 'DRAFT_SOURCE', '%s',
                        gen_random_uuid(), '%s', NULL,
                        'PENDING', 'DISCOVERED'
                    )
                    """.formatted(PROJECT_ID, RUN_ID)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("chk_push_retention_work_coordinates");

            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.table_constraints
                     WHERE table_schema = 'public'
                       AND table_name = 'push_evaluation_runs'
                       AND constraint_name =
                           'chk_push_evaluation_runs_retention_deadlines'
                    """)).isOne();
        }
    }

    @Test
    void cutoverRemovesLegacyIndividualRevisionFacts()
            throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM push_row_evaluations
                     WHERE id = '%s'
                    """.formatted(LEGACY_ROW_EVALUATION_ID))).isZero();
        }
    }

    @Test
    void individualRevisionConstraintsAllowOnlyOneActiveEvaluationPerOrigin()
            throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            RowEvaluationFixture fixture = insertIndividualEvaluation(
                    statement,
                    "QUEUED",
                    0
            );

            assertThat(text(statement, """
                    SELECT requires_human_review || ':'
                           || (display_metrics_json ->> 'titleGraphemes')
                      FROM push_row_evaluations
                     WHERE id = '%s'
                    """.formatted(fixture.evaluationId())))
                    .isEqualTo("true:7");

            UUID competingEvaluationId = UUID.randomUUID();
            assertThatThrownBy(() -> statement.executeUpdate("""
                    INSERT INTO push_row_evaluations (
                        id, project_id, source_run_id, root_run_id,
                        source_row_id, origin_row_id, content_revision_id,
                        revision_number, trigger, status,
                        contributes_to_batch_verdict, semantic_state,
                        profile_version, rule_version,
                        semantic_cache_policy,
                        cache_status, idempotency_key_hash,
                        request_fingerprint, command_reason,
                        created_by
                    ) VALUES (
                        '%s', '%s', '%s', '%s',
                        '%s', '%s', '%s',
                        2, 'SAME_CONTENT', 'QUEUED',
                        false, 'NOT_REQUESTED',
                        1, 'rules-v1',
                        'ALLOW_REUSE',
                        'MISS', '%s',
                        '%s', 'Second individual request',
                        'migration-test'
                    )
                    """.formatted(
                    competingEvaluationId,
                    PROJECT_ID,
                    RUN_ID,
                    RUN_ID,
                    fixture.rowId(),
                    fixture.originId(),
                    fixture.contentRevisionId(),
                    hash(UUID.randomUUID()),
                    hash(competingEvaluationId)
            )))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining(
                            "uq_push_row_evaluations_active_origin"
                    );
        }
    }

    @Test
    void individualCommandAndJobContractsAreAppendOnlyAndLeaseFenced()
            throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            RowEvaluationFixture fixture = insertIndividualEvaluation(
                    statement,
                    "QUEUED",
                    0
            );
            UUID commandId = insertCreateCommand(statement, fixture);

            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE push_row_evaluation_commands
                       SET reason_code = 'CHANGED'
                     WHERE id = '%s'
                    """.formatted(commandId)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("append-only");

            assertThatThrownBy(() -> statement.executeUpdate("""
                    INSERT INTO push_row_evaluation_jobs (
                        row_evaluation_id, project_id, source_run_id,
                        source_row_id, status, last_command_id,
                        available_at, attempt_count, version,
                        created_at, updated_at
                    ) VALUES (
                        '%s', '%s', '%s',
                        '%s', 'RUNNING', '%s',
                        now(), 0, 0, now(), now()
                    )
                    """.formatted(
                    fixture.evaluationId(),
                    PROJECT_ID,
                    RUN_ID,
                    fixture.rowId(),
                    commandId
            )))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining(
                            "chk_push_row_evaluation_jobs_lease"
                    );

            insertReadyJob(statement, fixture, commandId);

            statement.executeUpdate("""
                    UPDATE push_row_evaluation_jobs
                       SET status = 'RUNNING',
                           lease_owner = 'worker-1',
                           lease_token = gen_random_uuid(),
                           lease_expires_at = now() - interval '1 minute',
                           attempt_count = attempt_count + 1,
                           version = version + 1,
                           started_at = now() - interval '2 minutes',
                           updated_at = now() - interval '2 minutes'
                     WHERE row_evaluation_id = '%s'
                    """.formatted(fixture.evaluationId()));

            assertThat(text(statement, """
                    SELECT status || ':' || attempt_count || ':' || version
                      FROM push_row_evaluation_jobs
                     WHERE row_evaluation_id = '%s'
                    """.formatted(fixture.evaluationId())))
                    .isEqualTo("RUNNING:1:1");

            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE push_row_evaluation_jobs
                       SET lease_expires_at = now() + interval '1 minute',
                           version = version + 1,
                           updated_at = now()
                     WHERE row_evaluation_id = '%s'
                    """.formatted(fixture.evaluationId())))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("requires a fresh claim token");

            statement.executeUpdate("""
                    UPDATE push_row_evaluation_jobs
                       SET lease_owner = 'worker-2',
                           lease_token = gen_random_uuid(),
                           lease_expires_at = now() + interval '1 minute',
                           attempt_count = attempt_count + 1,
                           version = version + 1,
                           updated_at = now()
                     WHERE row_evaluation_id = '%s'
                    """.formatted(fixture.evaluationId()));

            assertThat(text(statement, """
                    SELECT status || ':' || attempt_count || ':' || version
                      FROM push_row_evaluation_jobs
                     WHERE row_evaluation_id = '%s'
                    """.formatted(fixture.evaluationId())))
                    .isEqualTo("RUNNING:2:2");

            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE push_row_evaluation_jobs
                       SET lease_owner = 'worker-3',
                           lease_token = gen_random_uuid(),
                           lease_expires_at = now() + interval '2 minutes',
                           version = version + 1,
                           updated_at = now()
                     WHERE row_evaluation_id = '%s'
                    """.formatted(fixture.evaluationId())))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("lease identity is immutable");

            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.role_table_grants
                     WHERE table_schema = 'public'
                       AND table_name = 'push_row_evaluation_commands'
                       AND grantee = 'qa_runtime'
                       AND privilege_type IN ('UPDATE', 'DELETE')
                    """)).isZero();
        }
    }

    @Test
    void failedIndividualRevisionRequiresExactRetryCommandAndReadyJob()
            throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            RowEvaluationFixture fixture = insertIndividualEvaluation(
                    statement,
                    "FAILED",
                    1
            );
            UUID createCommandId = insertCreateCommand(statement, fixture);
            insertFailedJob(statement, fixture, createCommandId);

            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE push_row_evaluations
                       SET status = 'QUEUED',
                           failure_code = NULL,
                           completed_at = NULL,
                           version = version + 1
                     WHERE id = '%s'
                    """.formatted(fixture.evaluationId())))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("not command/job fenced");

            UUID retryCommandId = insertRetryCommand(statement, fixture);
            statement.executeUpdate("""
                    UPDATE push_row_evaluation_jobs
                       SET status = 'READY',
                           last_command_id = '%s',
                           failure_code = NULL,
                           failed_at = NULL,
                           completed_at = NULL,
                           available_at = now(),
                           updated_at = now(),
                           version = version + 1
                     WHERE row_evaluation_id = '%s'
                    """.formatted(retryCommandId, fixture.evaluationId()));

            statement.executeUpdate("""
                    UPDATE push_row_evaluations
                       SET status = 'QUEUED',
                           failure_code = NULL,
                           completed_at = NULL,
                           version = version + 1
                     WHERE id = '%s'
                    """.formatted(fixture.evaluationId()));

            assertThat(text(statement, """
                    SELECT status || ':' || attempt_count || ':' || version
                      FROM push_row_evaluations
                     WHERE id = '%s'
                    """.formatted(fixture.evaluationId())))
                    .isEqualTo("QUEUED:1:1");

            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE push_row_evaluations
                       SET request_fingerprint = repeat('f', 64),
                           version = version + 1
                     WHERE id = '%s'
                    """.formatted(fixture.evaluationId())))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("snapshot is immutable");
        }
    }

    @Test
    void finalCutoverRemovesCalibrationAndPurgesLegacyPromptAuthority()
            throws SQLException {
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.tables
                     WHERE table_schema = 'public'
                       AND table_name LIKE 'push\\_%' ESCAPE '\\'
                       AND lower(table_name) LIKE '%calibrat%'
                    """)).isZero();
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM information_schema.columns
                     WHERE table_schema = 'public'
                       AND table_name LIKE 'push\\_%' ESCAPE '\\'
                       AND lower(column_name) LIKE '%calibrat%'
                    """)).isZero();
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM push_evaluator_definitions
                     WHERE project_id = '%s'
                       AND evaluator_code = '%s'
                    """.formatted(PROJECT_ID, RETAINED_EVALUATOR_CODE)))
                    .isZero();
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM push_evaluator_prompt_versions
                     WHERE id = '%s'
                    """.formatted(RETAINED_PROMPT_VERSION_ID)))
                    .isZero();
            assertThat(scalar(statement, """
                    SELECT legacy_evaluator_definitions_deleted
                      FROM push_numeric_cutover_purge_manifests
                     WHERE migration_version = 'V606'
                    """)).isPositive();
        }
    }

    @Test
    void numericFormulaLineageRoundTripsWithoutRewritingLegacyRows()
            throws SQLException {
        String digest = "c".repeat(64);
        String numericFormula = """
                {
                  "snapshotVersion":"push-profile-score-formula-snapshot-v1",
                  "engineVersion":"push-weighted-group-score-v1",
                  "formulaDigest":"%s",
                  "definition":{"schemaVersion":"push-profile-score-formula-v2"}
                }
                """.formatted(digest).replaceAll("\\s+", "");
        String rowResult = """
                {"scoreFormulaResult":{
                    "snapshotVersion":"push-row-score-formula-result-v1",
                    "engineVersion":"push-weighted-group-score-v1",
                    "formulaDigest":"%s",
                    "state":"COMPLETE",
                    "score":0.75,
                    "coverage":0.5,
                    "displayScore":75
                }}
                """.formatted(digest).replaceAll("\\s+", "");
        String auditResult = """
                {
                  "snapshotVersion":"push-audit-score-formula-result-v1",
                  "engineVersion":"push-weighted-group-score-v1",
                  "formulaDigest":"%s",
                  "state":"COMPLETE",
                  "score":0.75,
                  "coverage":0.5,
                  "displayScore":75
                }
                """.formatted(digest).replaceAll("\\s+", "");
        UUID familyId = UUID.randomUUID();
        UUID profileId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();

        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_profile_families (
                        id, project_id, stable_key, display_name, description,
                        created_by, created_at, updated_by, updated_at
                    ) VALUES (
                        '%s', '%s', 'numeric-migration-%s',
                        'Numeric migration', '', 'migration-test', now(),
                        'migration-test', now()
                    )
                    """.formatted(familyId, PROJECT_ID, familyId));
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_profiles (
                        id, project_id, name, version, status,
                        profile_schema_version, platform_profile,
                        brand_policy, rules_json, thresholds_json,
                        model_capability_profile, config_fingerprint,
                        created_by
                    ) VALUES (
                        '%s', '%s', 'numeric-migration', 1, 'PUBLISHED',
                        'push-evaluation-profile-v1', '{}', '{}', '{}', '{}',
                        '{}', repeat('a', 64), 'migration-test'
                    )
                    """.formatted(profileId, PROJECT_ID));
            statement.executeUpdate("""
                    INSERT INTO push_evaluation_profile_version_bindings (
                        profile_id, project_id, profile_family_id,
                        availability_status, profile_schema_version,
                        published_at
                    ) VALUES (
                        '%s', '%s', '%s', 'PUBLISHED',
                        'push-evaluation-profile-v1', now()
                    )
                    """.formatted(profileId, PROJECT_ID, familyId));
            statement.executeUpdate("""
                    INSERT INTO push_profile_publication_snapshots (
                        project_id, profile_id, profile_family_id,
                        snapshot_version, form_schema_version,
                        profile_schema_version, form_fingerprint,
                        snapshot_fingerprint, policy_version, policy_digest,
                        rule_catalog_digest, score_definition_version,
                        score_definition_digest, publication_snapshot_json,
                        created_by, created_at
                    ) VALUES (
                        '%s', '%s', '%s',
                        'push-profile-publication-snapshot-v1',
                        'push-profile-builder-form-v1',
                        'push-evaluation-profile-v1', repeat('a', 64),
                        repeat('b', 64), 'policy-v1', repeat('d', 64),
                        repeat('e', 64), 'push-profile-score-formula-v2',
                        '%s',
                        jsonb_build_object(
                            'snapshotVersion',
                                'push-profile-publication-snapshot-v1',
                            'formSchemaVersion',
                                'push-profile-builder-form-v1',
                            'profileSchemaVersion',
                                'push-evaluation-profile-v1',
                            'formFingerprint', repeat('a', 64),
                            'snapshotFingerprint', repeat('b', 64),
                            'resolvedEvaluators', jsonb_build_array(
                                jsonb_build_object(
                                    'evaluatorCode', 'MIGRATION_NUMERIC',
                                    'versionBinding', '{}'::jsonb
                                )
                            ),
                            'score', jsonb_build_object(
                                'definitionVersion',
                                    'push-profile-score-formula-v2',
                                'definitionDigest', '%s',
                                'scoreFormula', '%s'::jsonb
                            )
                        ),
                        'migration-test', now()
                    )
                    """.formatted(
                    PROJECT_ID,
                    profileId,
                    familyId,
                    digest,
                    digest,
                    numericFormula
            ));
            assertThat(text(statement, """
                    SELECT score_formula_schema_version || ':'
                           || score_formula_digest
                      FROM push_profile_publication_snapshots
                     WHERE project_id = '%s'
                       AND profile_id = '%s'
                    """.formatted(PROJECT_ID, profileId)))
                    .isEqualTo("push-profile-score-formula-v2:" + digest);

            RowEvaluationFixture row = insertIndividualEvaluation(
                    statement,
                    "QUEUED",
                    0,
                    rowResult
            );
            assertThat(text(statement, """
                    SELECT score_formula_engine_version || ':'
                           || score_formula_digest
                      FROM push_row_evaluations
                     WHERE id = '%s'
                    """.formatted(row.evaluationId())))
                    .isEqualTo("push-weighted-group-score-v1:" + digest);

            statement.executeUpdate("""
                    INSERT INTO push_evaluation_runs (
                        id, project_id, owner_id, source_artifact_uri,
                        source_sha256, preflight_status, status, run_type,
                        total_score, score_formula_result_json,
                        created_at, uploaded_at
                    ) VALUES (
                        '%s', '%s', 'numeric-owner',
                        'pushquality://source/numeric', repeat('f', 64),
                        'READY', 'UPLOADED', 'INITIAL', 75,
                        '%s'::jsonb, now(), now()
                    )
                    """.formatted(runId, PROJECT_ID, auditResult));
            assertThat(text(statement, """
                    SELECT score_formula_engine_version || ':'
                           || score_formula_digest || ':' || total_score
                      FROM push_evaluation_runs
                     WHERE id = '%s'
                    """.formatted(runId)))
                    .isEqualTo("push-weighted-group-score-v1:"
                            + digest + ":75.000");
            assertThat(scalar(statement, """
                    SELECT count(*)
                      FROM push_evaluation_runs
                     WHERE project_id = gen_random_uuid()
                       AND id = '%s'
                    """.formatted(runId))).isZero();

            assertThatThrownBy(() -> statement.executeUpdate("""
                    UPDATE push_profile_publication_snapshots
                       SET created_by = 'mutated'
                     WHERE project_id = '%s'
                       AND profile_id = '%s'
                    """.formatted(PROJECT_ID, profileId)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("append-only");
            connection.rollback();
        }
    }

    @Test
    void rowWorkerLeaseUsesOneDatabaseClockAndNeverShortens()
            throws SQLException {
        RowEvaluationFixture fixture;
        UUID leaseToken = UUID.randomUUID();
        Instant initialExpiry;
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            fixture = insertIndividualEvaluation(statement, "QUEUED", 1);
            UUID commandId = insertCreateCommand(statement, fixture);
            insertReadyJob(statement, fixture, commandId);
            assertThat(statement.executeUpdate("""
                    UPDATE push_row_evaluation_jobs
                       SET status = 'RUNNING',
                           lease_owner = 'row-lease-contract',
                           lease_token = '%s',
                           lease_expires_at = clock_timestamp()
                               + interval '2 minutes',
                           attempt_count = 1,
                           version = 1,
                           started_at = clock_timestamp(),
                           updated_at = clock_timestamp()
                     WHERE row_evaluation_id = '%s'
                    """.formatted(
                    leaseToken,
                    fixture.evaluationId()
            ))).isOne();
            try (ResultSet result = statement.executeQuery("""
                    SELECT lease_expires_at
                      FROM push_row_evaluation_jobs
                     WHERE row_evaluation_id = '%s'
                    """.formatted(fixture.evaluationId()))) {
                assertThat(result.next()).isTrue();
                initialExpiry = result.getTimestamp(1).toInstant();
            }
        }

        PostgresPushRowEvaluationRepository repository = rowRepository();
        var snapshot = repository.queueSnapshot()
                .block(Duration.ofSeconds(10));
        assertThat(snapshot).isNotNull();
        assertThat(snapshot.depth()).isNotNegative();
        assertThat(snapshot.oldestReadyAge())
                .isGreaterThanOrEqualTo(Duration.ZERO);
        assertThat(repository.renewLease(
                claimedRowJob(fixture, leaseToken, initialExpiry),
                Instant.EPOCH,
                Duration.ofSeconds(5)
        ).block(Duration.ofSeconds(10))).isTrue();

        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT lease_expires_at
                       FROM push_row_evaluation_jobs
                      WHERE row_evaluation_id = '%s'
                     """.formatted(fixture.evaluationId()))) {
            assertThat(result.next()).isTrue();
            assertThat(result.getTimestamp(1).toInstant())
                    .isAfterOrEqualTo(initialExpiry);
        }

        RowEvaluationFixture expiredFixture;
        UUID expiredLeaseToken = UUID.randomUUID();
        Instant expiredLeaseAt;
        try (Connection connection = postgres.createConnection("");
             Statement statement = connection.createStatement()) {
            expiredFixture = insertIndividualEvaluation(
                    statement,
                    "QUEUED",
                    1
            );
            UUID commandId = insertCreateCommand(statement, expiredFixture);
            insertReadyJob(statement, expiredFixture, commandId);
            assertThat(statement.executeUpdate("""
                    UPDATE push_row_evaluation_jobs
                       SET status = 'RUNNING',
                           lease_owner = 'row-lease-contract',
                           lease_token = '%s',
                           lease_expires_at = clock_timestamp()
                               - interval '1 minute',
                           attempt_count = 1,
                           version = 1,
                           started_at = clock_timestamp()
                               - interval '2 minutes',
                           updated_at = clock_timestamp()
                               - interval '2 minutes'
                     WHERE row_evaluation_id = '%s'
                    """.formatted(
                    expiredLeaseToken,
                    expiredFixture.evaluationId()
            ))).isOne();
            try (ResultSet result = statement.executeQuery("""
                    SELECT lease_expires_at
                      FROM push_row_evaluation_jobs
                     WHERE row_evaluation_id = '%s'
                    """.formatted(expiredFixture.evaluationId()))) {
                assertThat(result.next()).isTrue();
                expiredLeaseAt = result.getTimestamp(1).toInstant();
            }
        }
        assertThat(repository.renewLease(
                claimedRowJob(
                        expiredFixture,
                        expiredLeaseToken,
                        expiredLeaseAt
                ),
                Instant.parse("2099-01-01T00:00:00Z"),
                Duration.ofMinutes(1)
        ).block(Duration.ofSeconds(10))).isFalse();
    }

    private static PostgresPushRowEvaluationRepository rowRepository() {
        ConnectionFactory connectionFactory = ConnectionFactories.get(
                "r2dbc:postgresql://" + postgres.getUsername() + ":"
                        + postgres.getPassword() + "@" + postgres.getHost()
                        + ":" + postgres.getMappedPort(5432) + "/"
                        + postgres.getDatabaseName()
        );
        return new PostgresPushRowEvaluationRepository(
                DatabaseClient.create(connectionFactory),
                new R2dbcTransactionManager(connectionFactory),
                new ObjectMapper().findAndRegisterModules(),
                mock(PushQualityAuditPort.class),
                mock(PushQualityAuditReceiptBoundary.class)
        );
    }

    private static void insertRetainedEvaluatorAndPrompt(
            Statement statement
    ) throws SQLException {
        statement.executeUpdate("""
                INSERT INTO push_evaluator_definitions (
                    project_id, evaluator_code, implementation_key,
                    ownership_kind, lifecycle_state, label, description,
                    family_code, created_by, created_at, updated_by, updated_at
                ) VALUES (
                    '%s', '%s', '%s',
                    'PACKAGED', 'ACTIVE', 'Migration retained evaluator',
                    'Must survive the V579 operational cutover',
                    'TONE_OF_VOICE', 'migration-test', now(),
                    'migration-test', now()
                )
                """.formatted(
                PROJECT_ID,
                RETAINED_EVALUATOR_CODE,
                RETAINED_EVALUATOR_CODE
        ));
        statement.executeUpdate("""
                INSERT INTO push_evaluator_prompt_definitions (
                    project_id, evaluator_code, family_code, task_type,
                    definition_revision, current_version_id,
                    production_version_id, created_by, created_at,
                    updated_by, updated_at
                ) VALUES (
                    '%s', '%s', 'TONE_OF_VOICE',
                    'CONFIGURABLE_EVALUATOR_EXECUTE', 1, NULL, NULL,
                    'migration-test', now(), 'migration-test', now()
                )
                """.formatted(PROJECT_ID, RETAINED_EVALUATOR_CODE));
        statement.executeUpdate("""
                INSERT INTO push_evaluator_prompt_artifacts (
                    id, project_id, evaluator_code, lifecycle_state,
                    artifact_locator, plaintext_sha256, plaintext_bytes,
                    key_version, aad_version, envelope_version,
                    reservation_token, reserved_at, published_at
                ) VALUES (
                    '%s', '%s', '%s', 'PUBLISHED',
                    'pushquality://migration/retained-prompt', repeat('a', 64),
                    64, 1, 'push-evaluator-prompt-aad-v1', 1,
                    gen_random_uuid(), now(), now()
                )
                """.formatted(
                RETAINED_PROMPT_ARTIFACT_ID,
                PROJECT_ID,
                RETAINED_EVALUATOR_CODE
        ));
        statement.executeUpdate("""
                INSERT INTO push_evaluator_prompt_versions (
                    id, project_id, evaluator_code, version_number,
                    base_version_id, prompt_artifact_id, prompt_digest,
                    safety_envelope_version, rubric_version, rubric_digest,
                    output_schema_version, output_schema_digest,
                    model_binding_mode, model_ref, model_binding_version,
                    quality_state, protection_json, lint_issues_json,
                    model_configuration_json, runtime_configuration_json,
                    idempotency_key_hash, request_fingerprint,
                    created_by, created_at
                ) VALUES (
                    '%s', '%s', '%s', 2,
                    gen_random_uuid(), '%s', repeat('a', 64),
                    'safety-envelope-v1', 'rubric-v1', repeat('b', 64),
                    'configurable-evaluator-v1', repeat('c', 64),
                    'PROJECT_DEFAULT', NULL, 'model-binding-v1',
                    'CALIBRATED', '{}', '[]',
                    '{"temperature":0,"maxOutputTokens":1000}',
                    '{
                      "configurationVersion":"push-configurable-evaluator-runtime-v1",
                      "mechanism":"LLM",
                      "inputs":[
                        {"name":"title","source":"TITLE","required":true}
                      ],
                      "output":{
                        "schemaVersion":"configurable-evaluator-v1",
                        "allowedOutcomes":["COMPLIANT","VIOLATION"],
                        "evidenceRequired":true
                      },
                      "failureAction":"MARK_FAILED"
                    }',
                    repeat('d', 64), repeat('e', 64),
                    'migration-test', now()
                )
                """.formatted(
                RETAINED_PROMPT_VERSION_ID,
                PROJECT_ID,
                RETAINED_EVALUATOR_CODE,
                RETAINED_PROMPT_ARTIFACT_ID
        ));
        statement.executeUpdate("""
                UPDATE push_evaluator_prompt_definitions
                   SET current_version_id = '%s',
                       production_version_id = '%s',
                       definition_revision = 2,
                       updated_at = clock_timestamp()
                 WHERE project_id = '%s'
                   AND evaluator_code = '%s'
                """.formatted(
                RETAINED_PROMPT_VERSION_ID,
                RETAINED_PROMPT_VERSION_ID,
                PROJECT_ID,
                RETAINED_EVALUATOR_CODE
        ));
    }

    private static ClaimedJob claimedRowJob(
            RowEvaluationFixture fixture,
            UUID leaseToken,
            Instant leaseExpiresAt
    ) {
        UUID runId = UUID.fromString(RUN_ID);
        Resource resource = new Resource(
                fixture.evaluationId(),
                runId,
                fixture.rowId(),
                fixture.originId(),
                null,
                1,
                RowEvaluationStatus.EVALUATING,
                false,
                SemanticCachePolicy.ALLOW_REUSE,
                CacheStatus.MISS,
                0,
                0,
                1
        );
        return new ClaimedJob(
                UUID.fromString(PROJECT_ID),
                runId,
                resource,
                1,
                hash(fixture.rowId()),
                hash(fixture.contentRevisionId()),
                fixture.contentRevisionId(),
                runId,
                "private/row-lease-contract.enc",
                1,
                "rules-v1",
                "a".repeat(64),
                null,
                null,
                null,
                null,
                UUID.randomUUID(),
                "transactional",
                "ru-RU",
                "push-v1",
                Instant.now().plus(Duration.ofDays(1)),
                "row-lease-contract",
                leaseToken,
                leaseExpiresAt,
                1,
                1
        );
    }

    private static long scalar(Statement statement, String sql) throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static String text(Statement statement, String sql) throws SQLException {
        try (ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private static RowEvaluationFixture insertIndividualEvaluation(
            Statement statement,
            String status,
            int attemptCount
    ) throws SQLException {
        return insertIndividualEvaluation(
                statement,
                status,
                attemptCount,
                null
        );
    }

    private static RowEvaluationFixture insertIndividualEvaluation(
            Statement statement,
            String status,
            int attemptCount,
            String displayMetricsJson
    ) throws SQLException {
        UUID originId = UUID.randomUUID();
        UUID contentRevisionId = UUID.randomUUID();
        UUID rowId = UUID.randomUUID();
        UUID evaluationId = UUID.randomUUID();
        String contentHash = hash(contentRevisionId);
        String failureCode = "FAILED".equals(status)
                ? "'TECHNICAL_FAILURE'"
                : "NULL";
        String startedAt = "FAILED".equals(status)
                ? "now() - interval '1 minute'"
                : "NULL";
        String completedAt = "FAILED".equals(status) ? "now()" : "NULL";
        String semanticState = "FAILED".equals(status)
                ? "FAILED"
                : "NOT_REQUESTED";
        String displayMetrics = displayMetricsJson == null
                ? "NULL"
                : "'%s'::jsonb".formatted(
                displayMetricsJson.replace("'", "''")
        );

        statement.executeUpdate("""
                INSERT INTO push_content_revisions (
                    id, project_id, origin_row_id, content_hash,
                    encrypted_artifact_locator, content_visibility,
                    created_by, created_at, retention_deadline
                ) VALUES (
                    '%s', '%s', '%s', '%s',
                    'pushquality://projects/%s/runs/%s/normalized/%s',
                    'AVAILABLE', 'migration-test',
                    now() - interval '2 minutes', NULL
                )
                """.formatted(
                contentRevisionId,
                PROJECT_ID,
                originId,
                contentHash,
                PROJECT_ID,
                RUN_ID,
                contentRevisionId
        ));
        statement.executeUpdate("""
                INSERT INTO push_evaluation_rows (
                    id, project_id, run_id, row_number, origin_row_id,
                    user_id_hmac, content_hash, requires_human_review,
                    display_metrics_json, created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s', %d, '%s',
                    '%s', '%s', true, '{"titleGraphemes":7}',
                    now() - interval '2 minutes', now()
                )
                """.formatted(
                rowId,
                PROJECT_ID,
                RUN_ID,
                ROW_NUMBER.incrementAndGet(),
                originId,
                hash(rowId),
                contentHash
        ));
        statement.executeUpdate("""
                INSERT INTO push_row_evaluations (
                    id, project_id, source_run_id, root_run_id,
                    source_row_id, origin_row_id, content_revision_id,
                    revision_number, trigger, status,
                    contributes_to_batch_verdict, semantic_state,
                    profile_version, rule_version,
                    semantic_cache_policy, cache_status,
                    attempt_count, version,
                    idempotency_key_hash, request_fingerprint,
                    command_reason, failure_code, display_metrics_json,
                    created_by,
                    created_at, started_at, completed_at
                ) VALUES (
                    '%s', '%s', '%s', '%s',
                    '%s', '%s', '%s',
                    1, 'SAME_CONTENT', '%s',
                    false, '%s',
                    1, 'rules-v1',
                    'ALLOW_REUSE', 'MISS', %d, 0,
                    '%s', '%s',
                    'Manual QA re-evaluation', %s, %s, 'migration-test',
                    now() - interval '2 minutes', %s, %s
                )
                """.formatted(
                evaluationId,
                PROJECT_ID,
                RUN_ID,
                RUN_ID,
                rowId,
                originId,
                contentRevisionId,
                status,
                semanticState,
                attemptCount,
                hash(UUID.randomUUID()),
                hash(evaluationId),
                failureCode,
                displayMetrics,
                startedAt,
                completedAt
        ));
        return new RowEvaluationFixture(
                evaluationId,
                rowId,
                originId,
                contentRevisionId,
                attemptCount
        );
    }

    private static UUID insertCreateCommand(
            Statement statement,
            RowEvaluationFixture fixture
    ) throws SQLException {
        UUID commandId = UUID.randomUUID();
        statement.executeUpdate("""
                INSERT INTO push_row_evaluation_commands (
                    id, project_id, source_run_id, source_row_id,
                    row_evaluation_id, command_type, idempotency_key_hash,
                    request_fingerprint, actor_id, reason, reason_code,
                    previous_evaluation_status, result_evaluation_status,
                    next_attempt_number, occurred_at
                ) VALUES (
                    '%s', '%s', '%s', '%s',
                    '%s', 'CREATE', '%s',
                    '%s', 'qa-owner', 'Manual QA re-evaluation',
                    'USER_REQUESTED', NULL, 'QUEUED', 1,
                    now() - interval '90 seconds'
                )
                """.formatted(
                commandId,
                PROJECT_ID,
                RUN_ID,
                fixture.rowId(),
                fixture.evaluationId(),
                hash(commandId),
                hash(fixture.evaluationId())
        ));
        return commandId;
    }

    private static UUID insertRetryCommand(
            Statement statement,
            RowEvaluationFixture fixture
    ) throws SQLException {
        UUID commandId = UUID.randomUUID();
        statement.executeUpdate("""
                INSERT INTO push_row_evaluation_commands (
                    id, project_id, source_run_id, source_row_id,
                    row_evaluation_id, command_type, idempotency_key_hash,
                    request_fingerprint, actor_id, reason, reason_code,
                    previous_evaluation_status, result_evaluation_status,
                    next_attempt_number, occurred_at
                ) VALUES (
                    '%s', '%s', '%s', '%s',
                    '%s', 'TECHNICAL_RETRY', '%s',
                    '%s', 'qa-owner', 'Retry transient technical failure',
                    'USER_TECHNICAL_RETRY', 'FAILED', 'QUEUED', %d,
                    clock_timestamp()
                )
                """.formatted(
                commandId,
                PROJECT_ID,
                RUN_ID,
                fixture.rowId(),
                fixture.evaluationId(),
                hash(commandId),
                hash(UUID.randomUUID()),
                fixture.attemptCount() + 1
        ));
        return commandId;
    }

    private static void insertReadyJob(
            Statement statement,
            RowEvaluationFixture fixture,
            UUID commandId
    ) throws SQLException {
        statement.executeUpdate("""
                INSERT INTO push_row_evaluation_jobs (
                    row_evaluation_id, project_id, source_run_id,
                    source_row_id, status, last_command_id,
                    available_at, attempt_count, version,
                    created_at, updated_at
                ) VALUES (
                    '%s', '%s', '%s',
                    '%s', 'READY', '%s',
                    now() - interval '3 minutes', 0, 0,
                    now() - interval '3 minutes',
                    now() - interval '3 minutes'
                )
                """.formatted(
                fixture.evaluationId(),
                PROJECT_ID,
                RUN_ID,
                fixture.rowId(),
                commandId
        ));
    }

    private static void insertFailedJob(
            Statement statement,
            RowEvaluationFixture fixture,
            UUID commandId
    ) throws SQLException {
        statement.executeUpdate("""
                INSERT INTO push_row_evaluation_jobs (
                    row_evaluation_id, project_id, source_run_id,
                    source_row_id, status, last_command_id,
                    available_at, attempt_count, version, failure_code,
                    created_at, updated_at, started_at, failed_at, completed_at
                ) VALUES (
                    '%s', '%s', '%s',
                    '%s', 'FAILED', '%s',
                    now() - interval '1 minute', %d, 0, 'TECHNICAL_FAILURE',
                    now() - interval '2 minutes', now(),
                    now() - interval '1 minute', now(), now()
                )
                """.formatted(
                fixture.evaluationId(),
                PROJECT_ID,
                RUN_ID,
                fixture.rowId(),
                commandId,
                fixture.attemptCount()
        ));
    }

    private static String hash(UUID value) {
        return value.toString().replace("-", "").repeat(2);
    }

    private record RowEvaluationFixture(
            UUID evaluationId,
            UUID rowId,
            UUID originId,
            UUID contentRevisionId,
            int attemptCount
    ) {
    }

    static void createAuditBaseline(Statement statement) throws SQLException {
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
                        source_system, source_record_type, source_record_id, source_sequence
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
                        source_system, source_record_type, source_record_id, source_sequence
                    ),
                    CONSTRAINT ck_audit_runtime_receipt_producer CHECK (
                        producer_id = 'authentication-boundary'
                    ),
                    CONSTRAINT ck_audit_runtime_receipt_sequence CHECK (source_sequence = 0),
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

    private static void insertValidPushQualityCoordinates(
            Statement statement,
            String table
    ) throws SQLException {
        String occurredColumn = table.equals("audit_source_expectations")
                ? "expected_at"
                : "occurred_at";
        String[][] coordinates = {
                {"pushquality.upload.completed", "push_evaluation_lifecycle_event",
                        "UPLOAD_COMPLETED"},
                {"pushquality.preflight.completed", "push_evaluation_lifecycle_event",
                        "PREFLIGHT_COMPLETED"},
                {"pushquality.preflight.failed", "push_evaluation_lifecycle_event",
                        "PREFLIGHT_FAILED"},
                {"pushquality.evaluation.started", "push_evaluation_lifecycle_event",
                        "EVALUATION_STARTED"},
                {"pushquality.corrected_run.admitted",
                        "push_corrected_run_input",
                        "CORRECTED_RUN_ADMITTED"},
                {"pushquality.row_evaluation.started", "push_row_evaluation_command",
                        "ROW_EVALUATION_STARTED"},
                {"pushquality.row_evaluation.retry_requested",
                        "push_row_evaluation_command",
                        "ROW_EVALUATION_RETRY_REQUESTED"},
                {"pushquality.row_evaluation.completed", "push_row_evaluation_attempt",
                        "ROW_EVALUATION_COMPLETED"},
                {"pushquality.row_evaluation.failed", "push_row_evaluation_attempt",
                        "ROW_EVALUATION_FAILED"},
                {"pushquality.export.requested", "push_export_lifecycle_event",
                        "EXPORT_REQUESTED"},
                {"pushquality.export.completed", "push_export_lifecycle_event",
                        "EXPORT_COMPLETED"}
        };
        for (int index = 0; index < coordinates.length; index++) {
            String[] coordinate = coordinates[index];
            statement.executeUpdate("""
                    INSERT INTO %s (
                        producer_id, expected_event_type, %s, source_system,
                        source_record_type, source_record_id, source_sequence
                    ) VALUES (
                        'pushquality-boundary', '%s', now(), 'pushquality',
                        '%s', '40000000-0000-0000-0000-%012d:%s', 0
                    )
                    """.formatted(
                    table,
                    occurredColumn,
                    coordinate[0],
                    coordinate[1],
                    index + 1,
                    coordinate[2]
            ));
        }
    }
}
