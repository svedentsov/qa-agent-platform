-- V413 intentionally grants broad default privileges to the runtime role for
-- newly created application tables. Push Quality uses a narrower, explicit ACL
-- because several of its tables are append-only or mutate only fenced columns.
-- Revoke inherited defaults first so fresh V1 and supported modular V466
-- installations converge on the same least-privilege contract.

DO $push_quality_runtime_acl$
DECLARE
    table_row RECORD;
    column_row RECORD;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        RETURN;
    END IF;

    FOR table_row IN
        SELECT schemaname, tablename
          FROM pg_tables
         WHERE schemaname = 'public'
           AND tablename LIKE 'push\_%' ESCAPE '\'
         ORDER BY tablename
    LOOP
        EXECUTE format(
            'REVOKE ALL PRIVILEGES ON TABLE %I.%I FROM qa_runtime',
            table_row.schemaname,
            table_row.tablename
        );
    END LOOP;

    -- Explicit column grants survive a table-level REVOKE, so clear them too.
    FOR column_row IN
        SELECT table_schema, table_name, column_name
          FROM information_schema.columns
         WHERE table_schema = 'public'
           AND table_name LIKE 'push\_%' ESCAPE '\'
         ORDER BY table_name, ordinal_position
    LOOP
        EXECUTE format(
            'REVOKE ALL PRIVILEGES (%I) ON TABLE %I.%I FROM qa_runtime',
            column_row.column_name,
            column_row.table_schema,
            column_row.table_name
        );
    END LOOP;

    GRANT SELECT, INSERT, UPDATE ON TABLE
        push_evaluation_profiles,
        push_evaluation_runs,
        push_evaluation_rows,
        push_row_evaluations,
        push_row_evaluation_attempts,
        push_semantic_stage_attempts,
        push_row_review_projections,
        push_evaluation_jobs,
        push_evaluation_exports,
        push_retention_work,
        push_semantic_clustering_runs
    TO qa_runtime;

    GRANT SELECT, INSERT, DELETE ON TABLE
        push_dashboard_snapshot_tokens,
        push_dashboard_snapshots,
        push_project_operational_observations
    TO qa_runtime;

    GRANT SELECT, UPDATE ON TABLE
        push_retention_orphan_scan
    TO qa_runtime;

    GRANT SELECT ON TABLE
        push_corrected_run_review_snapshots
    TO qa_runtime;

    GRANT SELECT, INSERT ON TABLE
        push_agentops_publication_outbox,
        push_content_revisions,
        push_corrected_run_inputs,
        push_evaluation_clusters,
        push_evaluation_export_selections,
        push_evaluation_findings,
        push_evaluation_run_commands,
        push_evaluation_state_events,
        push_personalization_actions,
        push_personalization_bandit_policies,
        push_personalization_decision_actions,
        push_personalization_decisions,
        push_personalization_experiment_arms,
        push_personalization_experiments,
        push_personalization_outcomes,
        push_personalization_send_events,
        push_reference_snapshots,
        push_row_evaluation_commands,
        push_row_evaluation_jobs,
        push_row_metric_results,
        push_row_review_decisions,
        push_semantic_batches,
        push_semantic_calibration_reports,
        push_semantic_cluster_memberships,
        push_semantic_content_embeddings,
        push_semantic_execution_approvals,
        push_semantic_finding_lineage,
        push_semantic_stage_results,
        push_user_context_snapshots
    TO qa_runtime;

    GRANT UPDATE (content_visibility)
        ON TABLE push_content_revisions TO qa_runtime;
    GRANT UPDATE (last_accessed_at)
        ON TABLE push_dashboard_snapshots TO qa_runtime;
    GRANT UPDATE (status, revoked_at, revocation_reason)
        ON TABLE push_semantic_execution_approvals TO qa_runtime;
    GRANT UPDATE (status, updated_at)
        ON TABLE push_semantic_batches TO qa_runtime;
    GRANT UPDATE (
        status,
        last_command_id,
        lease_owner,
        lease_token,
        lease_expires_at,
        available_at,
        attempt_count,
        version,
        failure_code,
        updated_at,
        started_at,
        failed_at,
        completed_at
    ) ON TABLE push_row_evaluation_jobs TO qa_runtime;
    GRANT UPDATE (
        status,
        attempt_count,
        next_attempt_at,
        lease_owner,
        lease_token,
        lease_expires_at,
        failure_code,
        scorecard_id,
        published_at,
        updated_at
    ) ON TABLE push_agentops_publication_outbox TO qa_runtime;
END
$push_quality_runtime_acl$;
