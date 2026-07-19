-- Separate schema migration authority from the application's runtime authority.
-- The role creation itself is an operator/bootstrap responsibility because Flyway
-- must never receive CREATEROLE. This migration is deliberately a no-op for a
-- named role that is absent, which keeps developer/Testcontainers baselines usable.

CREATE OR REPLACE FUNCTION iam_reject_audit_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' AND current_user = 'qa_audit_retention' THEN
        RETURN OLD;
    END IF;
    RAISE EXCEPTION 'IAM security audit events are append-only' USING ERRCODE = '55000';
END;
$$;

DO $database_privileges$
DECLARE
    migration_owner NAME := current_user;
    protected_table TEXT;
    protected_mutation_tables TEXT[] := ARRAY[
        'agent_workspace_defect_journey_commands',
        'agent_workspace_defect_journey_command_completions',
        'agent_workspace_regression_ci_receipts',
        'agent_workspace_j3_local_defect_bindings',
        'agent_j4_local_browser_receipts',
        'agent_j3_protected_text_artifacts',
        'agent_j3_journey_pauses',
        'agent_j3_journey_pause_decisions',
        'agent_j3_selected_run_handles'
    ];
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT USAGE ON SCHEMA public TO qa_runtime;
        REVOKE CREATE ON SCHEMA public FROM qa_runtime;

        GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO qa_runtime;
        GRANT USAGE, SELECT, UPDATE ON ALL SEQUENCES IN SCHEMA public TO qa_runtime;
        GRANT EXECUTE ON ALL FUNCTIONS IN SCHEMA public TO qa_runtime;

        -- Flyway ownership and history are not part of the application contract.
        IF to_regclass('public.flyway_schema_history') IS NOT NULL THEN
            REVOKE ALL ON TABLE flyway_schema_history FROM qa_runtime;
        END IF;

        -- Preserve the immutable/guarded boundaries established by older migrations.
        FOREACH protected_table IN ARRAY protected_mutation_tables LOOP
            IF to_regclass('public.' || protected_table) IS NOT NULL THEN
                EXECUTE format(
                    'REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON TABLE %I FROM qa_runtime',
                    protected_table
                );
            END IF;
        END LOOP;
        IF to_regclass('public.agent_j6_local_encryption_keys') IS NOT NULL THEN
            REVOKE ALL ON TABLE agent_j6_local_encryption_keys FROM qa_runtime;
        END IF;

        -- Runtime may append and inspect security events, but may never rewrite,
        -- delete, or truncate them.
        REVOKE UPDATE, DELETE, TRUNCATE ON TABLE iam_security_audit_events FROM qa_runtime;

        EXECUTE format(
            'ALTER DEFAULT PRIVILEGES FOR ROLE %I IN SCHEMA public '
            'GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO qa_runtime',
            migration_owner
        );
        EXECUTE format(
            'ALTER DEFAULT PRIVILEGES FOR ROLE %I IN SCHEMA public '
            'GRANT USAGE, SELECT, UPDATE ON SEQUENCES TO qa_runtime',
            migration_owner
        );
        EXECUTE format(
            'ALTER DEFAULT PRIVILEGES FOR ROLE %I IN SCHEMA public '
            'GRANT EXECUTE ON FUNCTIONS TO qa_runtime',
            migration_owner
        );
    END IF;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_audit_retention') THEN
        GRANT USAGE ON SCHEMA public TO qa_audit_retention;
        REVOKE CREATE ON SCHEMA public FROM qa_audit_retention;
        REVOKE ALL ON TABLE iam_security_audit_events FROM qa_audit_retention;
        GRANT SELECT, DELETE ON TABLE iam_security_audit_events TO qa_audit_retention;
        GRANT EXECUTE ON FUNCTION iam_reject_audit_mutation() TO qa_audit_retention;
    END IF;
END;
$database_privileges$;

COMMENT ON FUNCTION iam_reject_audit_mutation() IS
    'Rejects audit UPDATE and all ordinary DELETE operations; retention DELETE requires SET ROLE qa_audit_retention.';
