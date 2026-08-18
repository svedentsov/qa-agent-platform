package com.svedentsov.qa.audit.testing;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Minimal faithful subset of the pre-V411 scheduler schema required by Audit migrations.
 *
 * <p>Tests that baseline Flyway at V410 must still model source relations created by older
 * migrations. Otherwise a migration that installs an independent source trigger is exercised
 * against a database shape that could never be a real V410 installation.</p>
 */
public final class AuditPostgresBaseline410Fixture {

    private AuditPostgresBaseline410Fixture() {
    }

    public static void createSchedulerSourceTables(Statement statement) throws SQLException {
        // V410 installations already contain the durable source registry and chat branch schema.
        // Replay the exact earlier source migrations over minimal legacy relations instead of
        // maintaining a second, drifting table copy in this fixture.
        statement.execute("CREATE EXTENSION IF NOT EXISTS pgcrypto");
        statement.execute("""
                CREATE TABLE IF NOT EXISTS chat_sessions (
                    session_id UUID PRIMARY KEY,
                    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
                )
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS chat_messages (
                    id UUID PRIMARY KEY,
                    session_id UUID NOT NULL REFERENCES chat_sessions(session_id) ON DELETE CASCADE,
                    parent_id UUID,
                    role VARCHAR(50) NOT NULL,
                    content TEXT NOT NULL DEFAULT '',
                    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
                )
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS knowledge_spaces (
                    id UUID PRIMARY KEY,
                    name VARCHAR(255) NOT NULL DEFAULT 'V410 test space'
                )
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS file_metadata (
                    id UUID PRIMARY KEY,
                    user_name VARCHAR(255) NOT NULL,
                    file_name VARCHAR(255) NOT NULL,
                    space_id UUID REFERENCES knowledge_spaces(id),
                    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
                )
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS knowledge_pages (
                    id UUID PRIMARY KEY,
                    title VARCHAR(1024) NOT NULL DEFAULT 'V410 test page',
                    content TEXT NOT NULL DEFAULT '',
                    space_id UUID REFERENCES knowledge_spaces(id),
                    source_file_id UUID REFERENCES file_metadata(id),
                    source_owner_id VARCHAR(255),
                    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
                )
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS vector_store (
                    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                    metadata JSONB NOT NULL DEFAULT '{}'::jsonb
                )
                """);
        executeMigration(statement, "/db/migration/V109__Create_issues_tables.sql");
        executeMigration(statement, "/db/migration/V321__Create_agent_source_registry.sql");
        executeMigration(statement, "/db/migration/V322__Create_agent_source_ingestion_outbox.sql");
        executeMigration(statement, "/db/migration/V323__Create_agent_source_legacy_origin_lineage.sql");
        executeMigration(statement, "/db/migration/V326__Create_agent_source_file_upload_receipts.sql");
        executeMigration(statement, "/db/migration/V328__Create_agent_chat_branches_and_binding_guards.sql");
        executeMigration(statement, "/db/migration/V331__Persist_agent_chat_branch_turn_lineage.sql");
        statement.execute("""
                CREATE TABLE IF NOT EXISTS turn_journal_heads (
                    journal_id UUID PRIMARY KEY,
                    command_id UUID NOT NULL UNIQUE,
                    session_id UUID NOT NULL,
                    branch_id UUID NOT NULL,
                    turn_id UUID NOT NULL,
                    owner_user_id VARCHAR(255) NOT NULL,
                    status VARCHAR(16) NOT NULL DEFAULT 'OPEN',
                    next_sequence BIGINT NOT NULL DEFAULT 0,
                    fully_projected_sequence BIGINT NOT NULL DEFAULT -1,
                    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                    optimistic_version BIGINT NOT NULL DEFAULT 0,
                    CONSTRAINT uq_turn_journal_exact_turn
                        UNIQUE (session_id, branch_id, turn_id),
                    CONSTRAINT fk_turn_journal_turn
                        FOREIGN KEY (session_id, turn_id)
                        REFERENCES chat_messages(session_id, id)
                        ON DELETE RESTRICT
                )
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS scheduled_jobs (
                    id BIGINT PRIMARY KEY GENERATED BY DEFAULT AS IDENTITY,
                    name VARCHAR(255) NOT NULL,
                    description TEXT,
                    trigger_type VARCHAR(50) NOT NULL,
                    cron_expression VARCHAR(100),
                    interval_ms BIGINT,
                    execute_at TIMESTAMPTZ,
                    handler_class VARCHAR(500) NOT NULL,
                    parameters TEXT,
                    status VARCHAR(50) NOT NULL DEFAULT 'PENDING',
                    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                    updated_at TIMESTAMPTZ,
                    last_execution_at TIMESTAMPTZ,
                    retry_count BIGINT DEFAULT 0,
                    max_retries BIGINT,
                    timeout_ms BIGINT,
                    enabled BOOLEAN NOT NULL DEFAULT TRUE
                )
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS job_executions (
                    id BIGINT PRIMARY KEY GENERATED BY DEFAULT AS IDENTITY,
                    scheduled_job_id BIGINT NOT NULL REFERENCES scheduled_jobs(id) ON DELETE CASCADE,
                    status VARCHAR(50) NOT NULL,
                    started_at TIMESTAMPTZ NOT NULL,
                    finished_at TIMESTAMPTZ,
                    duration_ms BIGINT,
                    error_message TEXT,
                    result_data TEXT
                )
                """);
        statement.execute("""
                CREATE TABLE IF NOT EXISTS schedule_audit_events (
                    id BIGINT PRIMARY KEY GENERATED BY DEFAULT AS IDENTITY,
                    scheduled_job_id BIGINT NOT NULL REFERENCES scheduled_jobs(id) ON DELETE CASCADE,
                    job_execution_id BIGINT REFERENCES job_executions(id) ON DELETE SET NULL,
                    action VARCHAR(100) NOT NULL,
                    actor VARCHAR(255),
                    source VARCHAR(100),
                    message TEXT,
                    metadata TEXT,
                    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
                )
                """);
    }

    private static void executeMigration(Statement statement, String resource)
            throws SQLException {
        try (InputStream input = AuditPostgresBaseline410Fixture.class
                .getResourceAsStream(resource)) {
            if (input == null) {
                throw new SQLException("Missing migration fixture resource: " + resource);
            }
            statement.execute(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException exception) {
            throw new SQLException("Cannot read migration fixture resource: " + resource, exception);
        }
    }
}
