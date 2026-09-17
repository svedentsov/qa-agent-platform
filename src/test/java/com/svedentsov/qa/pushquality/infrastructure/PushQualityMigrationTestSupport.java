package com.svedentsov.qa.pushquality.infrastructure;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.configuration.ClassicConfiguration;
import org.flywaydb.core.api.output.MigrateResult;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

public final class PushQualityMigrationTestSupport {

    private PushQualityMigrationTestSupport() {
    }

    public static void truncateFixtureGraphWithV753LineageReset(
            Statement statement,
            String truncateSql
    ) throws SQLException {
        // Only fixture reset may bypass these specific TRUNCATE guards. Older
        // migration targets may not contain V788/V789; preserve disabled guards.
        List<String> guards = new ArrayList<>();
        try (var rows = statement.executeQuery("""
                SELECT format('%I.%I', n.nspname, c.relname) AS relation,
                       quote_ident(t.tgname) AS guard
                  FROM pg_trigger t
                  JOIN pg_class c ON c.oid = t.tgrelid
                  JOIN pg_namespace n ON n.oid = c.relnamespace
                 WHERE n.nspname = 'public' AND t.tgenabled = 'O'
                   AND t.tgname IN (
                       'trg_push_evaluator_quality_attempt_member_no_truncate',
                       'trg_push_evaluator_quality_attempt_attribution_no_truncate',
                       'trg_push_evaluator_attempt_subjects_no_truncate',
                       'trg_push_evaluator_attempt_results_no_truncate',
                       'trg_push_evaluator_attempt_values_no_truncate',
                       'trg_push_control_admission_repair_no_truncate',
                       'trg_native_control_execution_recovery_no_truncate_v849',
                       'no_truncate_recorded_call',
                       'no_truncate_preparation',
                       'no_truncate_provenance')
                 ORDER BY c.relname, t.tgname
                """)) {
            while (rows.next()) {
                guards.add(rows.getString("relation") + " DISABLE TRIGGER "
                        + rows.getString("guard"));
            }
        }
        List<String> disabled = new ArrayList<>();
        try {
            for (String guard : guards) {
                statement.execute("ALTER TABLE " + guard);
                disabled.add(guard);
            }
            statement.execute(truncateSql);
        } finally {
            SQLException restoreFailure = null;
            for (String guard : disabled) {
                try {
                    statement.execute("ALTER TABLE "
                            + guard.replace(" DISABLE TRIGGER ", " ENABLE TRIGGER "));
                } catch (SQLException failure) {
                    if (restoreFailure == null) restoreFailure = failure;
                    else restoreFailure.addSuppressed(failure);
                }
            }
            if (restoreFailure != null) throw restoreFailure;
        }
    }

    public static int migrateAllPending(Flyway flyway) {
        MigrationInfo[] pendingMigrations = flyway.info().pending();
        int pending = pendingMigrations.length;
        assertThat(pending)
                .as("the selected migration path must contain pending changes")
                .isPositive();

        MigrationVersion target = flyway.getConfiguration().getTarget();
        boolean targetIncludesExternalPublicationHistory =
                target == null
                        || MigrationVersion.LATEST.equals(target)
                        || target.compareTo(
                                MigrationVersion.fromVersion("656")
                        ) >= 0;
        if (targetIncludesExternalPublicationHistory
                && Arrays.stream(pendingMigrations).anyMatch(info ->
                MigrationVersion.fromVersion("638").equals(
                        info.getVersion()
                ))) {
            return migrateCatalogWithExternalPublicationHistory(
                    flyway,
                    pending
            );
        }

        MigrateResult result = flyway.migrate();
        assertThat(result.migrationsExecuted)
                .as("Flyway must execute every dynamically discovered migration")
                .isEqualTo(pending);
        return pending;
    }

    private static int migrateCatalogWithExternalPublicationHistory(
            Flyway flyway,
            int pending
    ) {
        int executed = migrateTo(flyway, "637");
        withStatement(flyway, statement ->
                PushQualityMigrationPostgresTest
                        .insertExternallyPublishedGlobalEvaluatorBases(
                                statement
                        ));

        executed += migrateTo(flyway, "642");
        withStatement(flyway, statement -> {
            PushQualityMigrationPostgresTest
                    .normalizeExternalCatalogPublicationTimes(statement);
            PushQualityMigrationPostgresTest
                    .insertExternallyPublishedCurrentVersions(statement);
        });

        executed += migrateTo(flyway, "656");
        withStatement(flyway, statement -> {
            PushQualityMigrationPostgresTest
                    .insertExternallyCompactedUserBenefitVersion(
                            statement
                    );
            createJ6PlaintextCutoverBaseline(statement);
            createAuditExportDatabaseCutoverBaseline(statement);
        });

        MigrateResult result = flyway.migrate();
        executed += result.migrationsExecuted;
        assertThat(result.success)
                .as("the final migration stage must succeed")
                .isTrue();
        assertThat(executed)
                .as("Flyway must execute every dynamically discovered migration")
                .isEqualTo(pending);
        return executed;
    }

    private static void createJ6PlaintextCutoverBaseline(Statement statement)
            throws SQLException {
        // V466 modular Push tests baseline all older application migrations.
        // Recreate only the pre-V466 J6 relations required by the later
        // plaintext cutover; values are deliberately absent.
        statement.execute("""
                CREATE TABLE IF NOT EXISTS agent_j6_verified_test_data_specs (
                    plan_id UUID PRIMARY KEY
                )
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS agent_test_data_lifecycle_documents (
                    document_id UUID PRIMARY KEY
                )
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS agent_j6_local_operation_reservations (
                    operation_id UUID PRIMARY KEY
                )
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS agent_j6_local_encryption_keys (
                    key_version INTEGER PRIMARY KEY
                )
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS agent_j6_local_datasets (
                    dataset_id UUID PRIMARY KEY,
                    plan_id UUID,
                    workspace_id UUID,
                    tenant_id VARCHAR(120),
                    project_id UUID,
                    session_id UUID,
                    schema_hash CHAR(64),
                    constraints_hash CHAR(64),
                    source_snapshot_hash CHAR(64),
                    content_hash CHAR(64),
                    manifest_hash CHAR(64),
                    row_count BIGINT,
                    deterministic_seed_hash CHAR(64),
                    quarantine_handle_hash CHAR(64),
                    encryption_key_version INTEGER,
                    encrypted_payload BYTEA,
                    state VARCHAR(32),
                    retention_expires_at TIMESTAMPTZ,
                    created_at TIMESTAMPTZ,
                    cleaned_at TIMESTAMPTZ,
                    cleanup_reason VARCHAR(32)
                )
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS agent_j6_local_dataset_bindings (
                    binding_id UUID PRIMARY KEY,
                    dataset_id UUID
                )
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS agent_j6_local_access_grants (
                    grant_id UUID PRIMARY KEY,
                    dataset_id UUID
                )
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS agent_j6_cleanup_authorizations (
                    approval_id UUID PRIMARY KEY,
                    dataset_id UUID,
                    action_hash CHAR(64),
                    approved_at TIMESTAMPTZ,
                    expires_at TIMESTAMPTZ,
                    used_at TIMESTAMPTZ
                )
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS agent_j6_cleanup_queue (
                    retention_job_id VARCHAR(160) PRIMARY KEY,
                    dataset_id UUID,
                    state VARCHAR(24),
                    attempt_count INTEGER,
                    last_error_code VARCHAR(160),
                    cleaned_at TIMESTAMPTZ
                )
                """);
    }

    private static void createAuditExportDatabaseCutoverBaseline(
            Statement statement
    ) throws SQLException {
        // The V466 Push-only baseline also predates the audit-export module in
        // this fixture. V827 needs only the recorded job identity and the
        // legacy artifact state to prove that an empty cutover is safe.
        statement.execute("""
                CREATE TABLE IF NOT EXISTS audit_export_jobs (
                    job_id UUID PRIMARY KEY,
                    artifact_ref VARCHAR(80),
                    artifact_cleaned_at TIMESTAMPTZ
                )
                """);
    }

    private static int migrateTo(Flyway source, String target) {
        ClassicConfiguration configuration = new ClassicConfiguration(
                source.getConfiguration()
        );
        configuration.setTarget(MigrationVersion.fromVersion(target));
        MigrateResult result = new Flyway(configuration).migrate();
        assertThat(result.success)
                .as("migration stage through V%s must succeed", target)
                .isTrue();
        return result.migrationsExecuted;
    }

    private static void withStatement(
            Flyway flyway,
            SqlStatementAction action
    ) {
        try (Connection connection = flyway.getConfiguration()
                .getDataSource().getConnection();
             Statement statement = connection.createStatement()) {
            action.execute(statement);
        } catch (SQLException exception) {
            throw new IllegalStateException(
                    "Cannot recreate external evaluator publication history",
                    exception
            );
        }
    }

    @FunctionalInterface
    private interface SqlStatementAction {
        void execute(Statement statement) throws SQLException;
    }

    public static void assertRepeatIsNoOp(Flyway flyway) {
        assertThat(flyway.info().pending())
                .as("the repeated migration path must have no pending changes")
                .isEmpty();
        assertThat(flyway.migrate().migrationsExecuted)
                .as("a repeated migration must be a zero-change operation")
                .isZero();
    }

    public static void createChatSourceBindingBaseline(Statement statement)
            throws SQLException {
        // V466 modular tests represent an already-running application schema.
        // Recreate non-Push prerequisites that were introduced before that
        // baseline and are referenced by later published Push migrations.
        statement.execute("CREATE EXTENSION IF NOT EXISTS pgcrypto");
        statement.execute("""
                CREATE TABLE IF NOT EXISTS iam_users (
                    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                    account_type VARCHAR(16) NOT NULL DEFAULT 'HUMAN',
                    identity_source VARCHAR(16) NOT NULL DEFAULT 'LOCAL',
                    username VARCHAR(100) NOT NULL,
                    normalized_username VARCHAR(100) NOT NULL UNIQUE,
                    display_name VARCHAR(200) NOT NULL,
                    password_hash VARCHAR(500),
                    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
                    interactive_login_allowed BOOLEAN NOT NULL DEFAULT TRUE,
                    security_version BIGINT NOT NULL DEFAULT 1
                )
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS agentops_scorecards (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    run_id UUID
                )
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS agent_alerts (
                    id UUID PRIMARY KEY,
                    scorecard_id UUID,
                    project_id UUID NOT NULL
                )
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS iam_permissions (
                    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                    code VARCHAR(100) NOT NULL UNIQUE,
                    category VARCHAR(80) NOT NULL,
                    name VARCHAR(180) NOT NULL,
                    description VARCHAR(1000) NOT NULL,
                    risk_level VARCHAR(20) NOT NULL,
                    audience VARCHAR(20) NOT NULL,
                    grant_policy VARCHAR(24) NOT NULL,
                    direct_grant_allowed BOOLEAN NOT NULL DEFAULT FALSE,
                    display_order INTEGER NOT NULL DEFAULT 0,
                    enabled BOOLEAN NOT NULL DEFAULT TRUE,
                    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
                )
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS iam_permission_dependencies (
                    permission_id UUID NOT NULL
                        REFERENCES iam_permissions(id) ON DELETE RESTRICT,
                    required_permission_id UUID NOT NULL
                        REFERENCES iam_permissions(id) ON DELETE RESTRICT,
                    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                    PRIMARY KEY (permission_id, required_permission_id)
                )
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS iam_roles (
                    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                    code VARCHAR(64) NOT NULL,
                    name VARCHAR(160) NOT NULL,
                    description TEXT,
                    is_system BOOLEAN NOT NULL DEFAULT FALSE,
                    is_default BOOLEAN NOT NULL DEFAULT FALSE,
                    is_editable BOOLEAN NOT NULL DEFAULT TRUE,
                    is_archived BOOLEAN NOT NULL DEFAULT FALSE,
                    security_version BIGINT NOT NULL DEFAULT 1,
                    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                    version BIGINT NOT NULL DEFAULT 0,
                    CONSTRAINT uq_iam_roles_code UNIQUE (code),
                    CONSTRAINT ck_iam_roles_code CHECK (
                        code ~ '^[A-Z][A-Z0-9_]{1,63}$'
                    ),
                    CONSTRAINT ck_iam_roles_name_not_blank CHECK (
                        btrim(name) <> ''
                    ),
                    CONSTRAINT ck_iam_roles_security_version CHECK (
                        security_version > 0
                    ),
                    CONSTRAINT ck_iam_roles_version CHECK (version >= 0),
                    CONSTRAINT ck_iam_roles_archived_default CHECK (
                        NOT (is_archived AND is_default)
                    )
                )
                """);
        statement.execute("""
                CREATE UNIQUE INDEX IF NOT EXISTS uq_iam_roles_single_default
                    ON iam_roles (is_default)
                    WHERE is_default AND NOT is_archived
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS iam_user_roles (
                    user_id UUID NOT NULL
                        REFERENCES iam_users(id) ON DELETE RESTRICT,
                    role_id UUID NOT NULL
                        REFERENCES iam_roles(id) ON DELETE RESTRICT,
                    assigned_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                    assigned_by UUID,
                    reason VARCHAR(500),
                    PRIMARY KEY (user_id, role_id)
                )
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS iam_user_permissions (
                    user_id UUID NOT NULL
                        REFERENCES iam_users(id) ON DELETE RESTRICT,
                    permission_id UUID NOT NULL
                        REFERENCES iam_permissions(id) ON DELETE RESTRICT,
                    assigned_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                    assigned_by UUID,
                    reason VARCHAR(500),
                    PRIMARY KEY (user_id, permission_id)
                )
                """);
        statement.execute("""
                INSERT INTO iam_permissions (
                    id, code, category, name, description, risk_level,
                    audience, grant_policy, direct_grant_allowed,
                    display_order, enabled
                ) VALUES (
                    '10000000-0000-0000-0000-000000000001',
                    'PLATFORM_USE', 'PLATFORM', 'Platform use',
                    'Baseline permission required by post-V466 Push grants.',
                    'LOW', 'HUMAN', 'BASELINE', FALSE, 1, TRUE
                )
                ON CONFLICT (code) DO NOTHING
                """);
        statement.execute("""
                CREATE TABLE chat_sessions (
                    session_id UUID PRIMARY KEY
                )
                """);
        statement.execute("""
                CREATE TABLE agent_session_artifact_bindings (
                    binding_id UUID PRIMARY KEY,
                    session_id UUID NOT NULL
                        REFERENCES chat_sessions(session_id)
                        ON DELETE CASCADE,
                    branch_id UUID NOT NULL,
                    turn_id UUID NOT NULL,
                    source_id UUID NOT NULL,
                    version_id UUID NOT NULL,
                    owner_id VARCHAR(255) NOT NULL,
                    tenant_id VARCHAR(120),
                    project_id UUID,
                    space_id UUID,
                    access_scope VARCHAR(20) NOT NULL,
                    binding_type VARCHAR(20) NOT NULL,
                    alias_at_bind_time VARCHAR(1024) NOT NULL,
                    bound_by VARCHAR(20) NOT NULL,
                    bound_by_actor_id VARCHAR(255),
                    created_at TIMESTAMPTZ NOT NULL
                )
                """);
        statement.execute("""
                CREATE TABLE agent_session_artifact_binding_origins (
                    binding_id UUID NOT NULL,
                    origin_type VARCHAR(32) NOT NULL,
                    origin_id UUID NOT NULL,
                    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                    CONSTRAINT pk_agent_session_artifact_binding_origins
                        PRIMARY KEY (binding_id, origin_type, origin_id),
                    CONSTRAINT agent_session_artifact_binding_origins_binding_id_fkey
                        FOREIGN KEY (binding_id)
                        REFERENCES agent_session_artifact_bindings(binding_id)
                        ON DELETE RESTRICT
                )
                """);
    }

    /**
     * Recreates the IAM audit objects that are authoritative at the supported
     * V466 baseline. Later migrations replace the function body but rely on
     * the existing trigger attachment and source-expectation registration API.
     */
    public static void createIamAuditV466Baseline(Statement statement)
            throws SQLException {
        statement.execute("CREATE EXTENSION IF NOT EXISTS pgcrypto");
        statement.execute("""
                CREATE TABLE IF NOT EXISTS iam_security_audit_events (
                    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                    occurred_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                    event_type VARCHAR(100) NOT NULL,
                    outcome VARCHAR(16) NOT NULL DEFAULT 'SUCCESS',
                    actor_user_id UUID,
                    actor_username VARCHAR(100),
                    actor_type VARCHAR(16) NOT NULL DEFAULT 'HUMAN',
                    target_type VARCHAR(40),
                    target_id UUID,
                    target_identifier VARCHAR(200),
                    reason VARCHAR(1000),
                    correlation_id VARCHAR(100),
                    remote_address VARCHAR(64),
                    metadata JSONB NOT NULL DEFAULT '{}'::jsonb
                )
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS audit_source_expectations (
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
                        producer_id IN (
                            'iam-transactional-producer',
                            'schedule-projection',
                            'audit-retention-receipt-projector'
                        )
                    ),
                    CONSTRAINT ck_audit_source_expectation_event_type CHECK (
                        expected_event_type ~
                            '^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*){2,}$'
                    ),
                    CONSTRAINT ck_audit_source_expectation_source_id CHECK (
                        btrim(source_record_id) <> ''
                    ),
                    CONSTRAINT ck_audit_source_expectation_sequence CHECK (
                        source_sequence >= 0
                    ),
                    CONSTRAINT ck_audit_source_expectation_contract CHECK (
                        producer_id = 'iam-transactional-producer'
                        AND source_system = 'iam'
                        AND source_record_type = 'iam_security_audit_events'
                        AND (
                            source_sequence = 0
                            AND expected_event_type IN (
                                'access.bootstrap.completed',
                                'access.user.created',
                                'access.user.profile_updated',
                                'access.user.permissions_replaced',
                                'access.user.temporary_password_reset',
                                'access.user.password_changed',
                                'access.user.sessions_revoked',
                                'access.role.permissions_replaced',
                                'access.recovery.completed'
                            )
                            OR source_sequence = 1
                            AND expected_event_type = 'access.user.status_changed'
                        )
                    )
                )
                """);
        statement.execute("""
                DO $iam_baseline_producer_contract$
                DECLARE
                    current_definition TEXT;
                BEGIN
                    SELECT pg_get_expr(contract.conbin, contract.conrelid)
                      INTO current_definition
                      FROM pg_constraint contract
                     WHERE contract.conrelid =
                               'public.audit_source_expectations'::regclass
                       AND contract.conname =
                               'ck_audit_source_expectation_producer';

                    IF current_definition IS NULL THEN
                        RAISE EXCEPTION
                            'IAM baseline source producer contract is missing';
                    END IF;
                    IF position(
                        'iam-transactional-producer' IN current_definition
                    ) = 0 THEN
                        EXECUTE format(
                            'ALTER TABLE public.audit_source_expectations '
                            || 'DROP CONSTRAINT '
                            || 'ck_audit_source_expectation_producer, '
                            || 'ADD CONSTRAINT '
                            || 'ck_audit_source_expectation_producer '
                            || 'CHECK ((%s) OR '
                            || '(producer_id = ''iam-transactional-producer'')) '
                            || 'NOT VALID',
                            current_definition
                        );
                        ALTER TABLE audit_source_expectations
                            VALIDATE CONSTRAINT
                                ck_audit_source_expectation_producer;
                    END IF;
                END;
                $iam_baseline_producer_contract$
                """);
        statement.execute("""
                DO $iam_baseline_shape_contract$
                DECLARE
                    current_definition TEXT;
                    iam_definition TEXT := $iam_check$
                        producer_id = 'iam-transactional-producer'
                        AND source_system = 'iam'
                        AND source_record_type = 'iam_security_audit_events'
                        AND (
                            source_sequence = 0
                            AND expected_event_type IN (
                                'access.bootstrap.completed',
                                'access.user.created',
                                'access.user.profile_updated',
                                'access.user.permissions_replaced',
                                'access.user.temporary_password_reset',
                                'access.user.password_changed',
                                'access.user.sessions_revoked',
                                'access.role.permissions_replaced',
                                'access.recovery.completed'
                            )
                            OR source_sequence = 1
                            AND expected_event_type =
                                'access.user.status_changed'
                        )
                    $iam_check$;
                BEGIN
                    SELECT pg_get_expr(contract.conbin, contract.conrelid)
                      INTO current_definition
                      FROM pg_constraint contract
                     WHERE contract.conrelid =
                               'public.audit_source_expectations'::regclass
                       AND contract.conname =
                               'ck_audit_source_expectation_contract';

                    IF current_definition IS NULL THEN
                        RAISE EXCEPTION
                            'IAM baseline source shape contract is missing';
                    END IF;
                    IF position(
                        'access.bootstrap.completed' IN current_definition
                    ) = 0 THEN
                        EXECUTE format(
                            'ALTER TABLE public.audit_source_expectations '
                            || 'DROP CONSTRAINT '
                            || 'ck_audit_source_expectation_contract, '
                            || 'ADD CONSTRAINT '
                            || 'ck_audit_source_expectation_contract '
                            || 'CHECK ((%s) OR (%s)) NOT VALID',
                            current_definition,
                            iam_definition
                        );
                        ALTER TABLE audit_source_expectations
                            VALIDATE CONSTRAINT
                                ck_audit_source_expectation_contract;
                    END IF;
                END;
                $iam_baseline_shape_contract$
                """);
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
                SECURITY DEFINER
                SET search_path = pg_catalog, public
                AS $$
                DECLARE
                    inserted_rows INTEGER;
                BEGIN
                    INSERT INTO public.audit_source_expectations (
                        producer_id, expected_event_type, expected_at,
                        source_system, source_record_type, source_record_id, source_sequence
                    ) VALUES (
                        expected_producer_id, expected_type, occurred_at,
                        expected_source_system, expected_source_record_type,
                        expected_source_record_id, expected_source_sequence
                    )
                    ON CONFLICT (source_system, source_record_type, source_record_id, source_sequence)
                    DO NOTHING;

                    GET DIAGNOSTICS inserted_rows = ROW_COUNT;
                    IF inserted_rows = 0 AND NOT EXISTS (
                        SELECT 1
                          FROM public.audit_source_expectations expectation
                         WHERE expectation.source_system = expected_source_system
                           AND expectation.source_record_type = expected_source_record_type
                           AND expectation.source_record_id = expected_source_record_id
                           AND expectation.source_sequence = expected_source_sequence
                           AND expectation.producer_id = expected_producer_id
                           AND expectation.expected_event_type = expected_type
                           AND expectation.expected_at = occurred_at
                    ) THEN
                        RAISE EXCEPTION 'Audit source identity was reused with a different expectation'
                            USING ERRCODE = '23505';
                    END IF;
                END;
                $$
                """);
        statement.execute("""
                CREATE OR REPLACE FUNCTION audit_expect_iam_security_event()
                RETURNS TRIGGER
                LANGUAGE plpgsql
                SECURITY DEFINER
                SET search_path = pg_catalog, public
                AS $$
                BEGIN
                    RETURN NEW;
                END;
                $$
                """);
        statement.execute("""
                DROP TRIGGER IF EXISTS trg_audit_expect_iam_security_event
                    ON iam_security_audit_events
                """);
        statement.execute("""
                CREATE TRIGGER trg_audit_expect_iam_security_event
                AFTER INSERT ON iam_security_audit_events
                FOR EACH ROW EXECUTE FUNCTION audit_expect_iam_security_event()
                """);
        statement.execute("""
                REVOKE ALL ON FUNCTION audit_expect_iam_security_event()
                    FROM PUBLIC
                """);
        statement.execute("""
                REVOKE ALL ON FUNCTION audit_register_source_expectation(
                    VARCHAR, VARCHAR, TIMESTAMPTZ, VARCHAR,
                    VARCHAR, VARCHAR, BIGINT
                ) FROM PUBLIC
                """);
        statement.execute("""
                DO $iam_baseline_runtime_acl$
                BEGIN
                    IF EXISTS (
                        SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime'
                    ) THEN
                        REVOKE EXECUTE ON FUNCTION
                            audit_expect_iam_security_event()
                            FROM qa_runtime;
                        REVOKE EXECUTE ON FUNCTION
                            audit_register_source_expectation(
                                VARCHAR, VARCHAR, TIMESTAMPTZ, VARCHAR,
                                VARCHAR, VARCHAR, BIGINT
                            ) FROM qa_runtime;
                    END IF;
                END;
                $iam_baseline_runtime_acl$
                """);
    }
}
