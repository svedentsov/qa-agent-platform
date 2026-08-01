-- V413 configured broad default table privileges for installations migrated
-- from V1. Supported modular installations baseline at V466 and therefore do
-- not inherit those defaults. Reconcile the profile-builder tables to the
-- least-privilege contract declared by V514-V519 so both supported paths end
-- with the same qa_runtime ACL.

DO $push_profile_builder_runtime_table_acl$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        RETURN;
    END IF;

    REVOKE DELETE ON TABLE
        push_evaluation_profile_families,
        push_evaluation_profile_version_bindings,
        push_evaluation_profile_drafts,
        push_evaluation_profile_events,
        push_semantic_task_profile_families,
        push_semantic_prompt_artifacts,
        push_semantic_task_profile_versions,
        push_evaluation_profile_draft_task_bindings,
        push_evaluation_profile_version_task_bindings,
        push_evaluation_profile_commands,
        push_semantic_acceptance_corpora,
        push_semantic_calibration_jobs,
        push_profile_preview_requests
    FROM qa_runtime;

    REVOKE UPDATE ON TABLE
        push_evaluation_profile_version_bindings,
        push_evaluation_profile_events,
        push_semantic_task_profile_families,
        push_semantic_task_profile_versions,
        push_evaluation_profile_version_task_bindings,
        push_evaluation_profile_commands
    FROM qa_runtime;

    -- Retirement is the only supported mutation of an immutable published
    -- profile binding. Re-grant it explicitly after removing a legacy
    -- table-wide UPDATE inherited from V413 defaults.
    GRANT UPDATE (
        availability_status,
        retired_by,
        retired_at,
        retirement_reason_code
    ) ON TABLE push_evaluation_profile_version_bindings TO qa_runtime;
END
$push_profile_builder_runtime_table_acl$;
