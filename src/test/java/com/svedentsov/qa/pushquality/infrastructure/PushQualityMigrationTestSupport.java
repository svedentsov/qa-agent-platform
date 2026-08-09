package com.svedentsov.qa.pushquality.infrastructure;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;

import java.sql.SQLException;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;

public final class PushQualityMigrationTestSupport {

    private PushQualityMigrationTestSupport() {
    }

    public static int migrateAllPending(Flyway flyway) {
        int pending = flyway.info().pending().length;
        assertThat(pending)
                .as("the selected migration path must contain pending changes")
                .isPositive();

        MigrateResult result = flyway.migrate();
        assertThat(result.migrationsExecuted)
                .as("Flyway must execute every dynamically discovered migration")
                .isEqualTo(pending);
        return pending;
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
}
