-- Immutable prompt lineage and idempotent lifecycle commands for builder
-- profile publication. Raw prompt text remains in the encrypted artifact store.

CREATE TABLE push_evaluation_profile_version_task_bindings
(
    project_id UUID NOT NULL,
    profile_id UUID NOT NULL,
    task_type VARCHAR(64) NOT NULL,
    source_type VARCHAR(24) NOT NULL,
    task_profile_version_id UUID,
    prompt_version_number INTEGER,
    built_in_prompt_version VARCHAR(80),
    prompt_digest VARCHAR(64) NOT NULL,
    safety_envelope_version VARCHAR(80) NOT NULL,
    rubric_version VARCHAR(80) NOT NULL,
    rubric_digest VARCHAR(64) NOT NULL,
    output_schema_version VARCHAR(80) NOT NULL,
    output_schema_digest VARCHAR(64) NOT NULL,
    model_binding_version VARCHAR(80) NOT NULL,
    protection_json JSONB NOT NULL,
    quality_state_at_publication VARCHAR(32) NOT NULL,

    PRIMARY KEY (project_id, profile_id, task_type),
    CONSTRAINT fk_push_profile_version_task_profile
        FOREIGN KEY (profile_id, project_id)
        REFERENCES push_evaluation_profile_version_bindings(
            profile_id, project_id
        )
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_profile_version_task_prompt
        FOREIGN KEY (task_profile_version_id, project_id, task_type)
        REFERENCES push_semantic_task_profile_versions(
            id, project_id, task_type
        )
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_profile_version_task_type
        CHECK (task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN'
        )),
    CONSTRAINT chk_push_profile_version_task_source
        CHECK (source_type IN ('BUILT_IN', 'DRAFT_VERSION')),
    CONSTRAINT chk_push_profile_version_task_source_identity
        CHECK (
            (source_type = 'BUILT_IN'
                AND task_profile_version_id IS NULL
                AND prompt_version_number IS NULL
                AND built_in_prompt_version IS NOT NULL)
            OR
            (source_type = 'DRAFT_VERSION'
                AND task_profile_version_id IS NOT NULL
                AND prompt_version_number > 0
                AND built_in_prompt_version IS NULL)
        ),
    CONSTRAINT chk_push_profile_version_task_hashes
        CHECK (
            prompt_digest ~ '^[0-9a-f]{64}$'
            AND rubric_digest ~ '^[0-9a-f]{64}$'
            AND output_schema_digest ~ '^[0-9a-f]{64}$'
        ),
    CONSTRAINT chk_push_profile_version_task_quality
        CHECK (quality_state_at_publication IN (
            'NEEDS_CHECK', 'DEVELOPMENT_PASSED', 'CALIBRATED'
        )),
    CONSTRAINT chk_push_profile_version_task_protection
        CHECK (jsonb_typeof(protection_json) = 'object')
);

CREATE TABLE push_evaluation_profile_commands
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id)
        ON DELETE RESTRICT,
    operation VARCHAR(48) NOT NULL,
    idempotency_key_hash VARCHAR(64) NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL,
    profile_family_id UUID,
    draft_id UUID,
    profile_id UUID,
    profile_version INTEGER,
    actor_id VARCHAR(255) NOT NULL,
    completed_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_push_profile_commands_family
        FOREIGN KEY (profile_family_id, project_id)
        REFERENCES push_evaluation_profile_families(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_profile_commands_draft
        FOREIGN KEY (draft_id, project_id)
        REFERENCES push_evaluation_profile_drafts(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_profile_commands_profile
        FOREIGN KEY (profile_id, project_id)
        REFERENCES push_evaluation_profiles(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_push_profile_commands_idempotency
        UNIQUE (project_id, operation, idempotency_key_hash),
    CONSTRAINT chk_push_profile_commands_operation
        CHECK (operation IN (
            'PUBLISH', 'MAKE_DEFAULT', 'RETIRE', 'ABANDON_DRAFT'
        )),
    CONSTRAINT chk_push_profile_commands_hashes
        CHECK (
            idempotency_key_hash ~ '^[0-9a-f]{64}$'
            AND request_fingerprint ~ '^[0-9a-f]{64}$'
        ),
    CONSTRAINT chk_push_profile_commands_version
        CHECK (profile_version IS NULL OR profile_version > 0),
    CONSTRAINT chk_push_profile_commands_result
        CHECK (
            (operation = 'ABANDON_DRAFT'
                AND draft_id IS NOT NULL
                AND profile_id IS NULL
                AND profile_version IS NULL)
            OR
            (operation <> 'ABANDON_DRAFT'
                AND profile_family_id IS NOT NULL
                AND profile_id IS NOT NULL
                AND profile_version IS NOT NULL)
        )
);

CREATE UNIQUE INDEX uq_push_profile_drafts_active_family
    ON push_evaluation_profile_drafts(project_id, profile_family_id)
    WHERE status = 'DRAFT';

CREATE INDEX idx_push_profile_version_task_prompt
    ON push_evaluation_profile_version_task_bindings(
        project_id, task_profile_version_id
    );

CREATE INDEX idx_push_profile_commands_resource
    ON push_evaluation_profile_commands(
        project_id, profile_family_id, completed_at DESC
    );

CREATE TRIGGER trg_push_profile_version_tasks_append_only
    BEFORE UPDATE OR DELETE
    ON push_evaluation_profile_version_task_bindings
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE TRIGGER trg_push_profile_commands_append_only
    BEFORE UPDATE OR DELETE ON push_evaluation_profile_commands
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

REVOKE ALL ON TABLE
    push_evaluation_profile_version_task_bindings,
    push_evaluation_profile_commands
FROM PUBLIC;

DO $push_profile_publication_runtime_acl$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        RETURN;
    END IF;

    GRANT SELECT, INSERT ON TABLE
        push_evaluation_profile_version_task_bindings,
        push_evaluation_profile_commands
    TO qa_runtime;
END
$push_profile_publication_runtime_acl$;
