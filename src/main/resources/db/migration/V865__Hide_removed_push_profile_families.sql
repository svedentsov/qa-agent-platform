-- Remove a profile family from the working catalog without deleting its
-- immutable drafts, versions or lifecycle evidence.

ALTER TABLE push_evaluation_profile_families
    ADD COLUMN removed_by VARCHAR(255),
    ADD COLUMN removed_at TIMESTAMPTZ,
    ADD CONSTRAINT chk_push_profile_families_removal
        CHECK (
            (removed_by IS NULL AND removed_at IS NULL)
            OR
            (removed_by IS NOT NULL AND removed_at IS NOT NULL)
        );

ALTER TABLE push_evaluation_profile_events
    DROP CONSTRAINT chk_push_profile_events_type,
    ADD CONSTRAINT chk_push_profile_events_type
        CHECK (event_type IN (
            'DRAFT_CREATED', 'DRAFT_UPDATED', 'DRAFT_VALIDATED',
            'PROMPT_UPDATED', 'DEVELOPMENT_CHECK_STARTED',
            'DEVELOPMENT_CHECK_COMPLETED', 'PROFILE_PUBLISHED',
            'DEFAULT_CHANGED', 'PROFILE_RETIRED', 'DRAFT_ABANDONED',
            'PROFILE_FAMILY_REMOVED'
        ));

ALTER TABLE push_evaluation_profile_commands
    DROP CONSTRAINT chk_push_profile_commands_operation,
    ADD CONSTRAINT chk_push_profile_commands_operation
        CHECK (operation IN (
            'PUBLISH', 'MAKE_DEFAULT', 'RETIRE', 'ABANDON_DRAFT',
            'REMOVE_FAMILY'
        )),
    DROP CONSTRAINT chk_push_profile_commands_result,
    ADD CONSTRAINT chk_push_profile_commands_result
        CHECK (
            (operation = 'ABANDON_DRAFT'
                AND draft_id IS NOT NULL
                AND profile_id IS NULL
                AND profile_version IS NULL)
            OR
            (operation = 'REMOVE_FAMILY'
                AND profile_family_id IS NOT NULL
                AND draft_id IS NULL
                AND profile_id IS NULL
                AND profile_version IS NULL)
            OR
            (operation NOT IN ('ABANDON_DRAFT', 'REMOVE_FAMILY')
                AND profile_family_id IS NOT NULL
                AND profile_id IS NOT NULL
                AND profile_version IS NOT NULL)
        );

CREATE INDEX idx_push_profile_families_active_catalog
    ON push_evaluation_profile_families(project_id, updated_at DESC, id)
    WHERE removed_at IS NULL;

DO $push_profile_family_removal_acl$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        RETURN;
    END IF;

    GRANT UPDATE (removed_by, removed_at)
        ON TABLE push_evaluation_profile_families TO qa_runtime;
END
$push_profile_family_removal_acl$;
