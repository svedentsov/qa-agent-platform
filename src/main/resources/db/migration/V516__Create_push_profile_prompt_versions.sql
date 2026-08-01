-- Versioned raw prompts for the Push profile builder. Plaintext is kept in a
-- dedicated encrypted artifact store; PostgreSQL owns only trusted metadata,
-- immutable versions and the mutable binding of a draft to its current five
-- task prompt versions.

CREATE TABLE push_semantic_task_profile_families
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    evaluation_profile_family_id UUID NOT NULL,
    task_type VARCHAR(64) NOT NULL,
    stable_key VARCHAR(240) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_push_task_profile_family_project_profile
        FOREIGN KEY (evaluation_profile_family_id, project_id)
        REFERENCES push_evaluation_profile_families(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_push_task_profile_families_id_project
        UNIQUE (id, project_id),
    CONSTRAINT uq_push_task_profile_families_id_project_task
        UNIQUE (id, project_id, task_type),
    CONSTRAINT uq_push_task_profile_family_task
        UNIQUE (project_id, evaluation_profile_family_id, task_type),
    CONSTRAINT uq_push_task_profile_family_key
        UNIQUE (project_id, stable_key),
    CONSTRAINT chk_push_task_profile_family_task
        CHECK (task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN'
        )),
    CONSTRAINT chk_push_task_profile_family_key
        CHECK (btrim(stable_key) <> '')
);

CREATE TABLE push_semantic_prompt_artifacts
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    task_profile_family_id UUID NOT NULL,
    task_type VARCHAR(64) NOT NULL,
    lifecycle_state VARCHAR(24) NOT NULL,
    artifact_locator TEXT,
    plaintext_sha256 VARCHAR(64) NOT NULL,
    plaintext_bytes INTEGER NOT NULL,
    key_version INTEGER NOT NULL,
    aad_version VARCHAR(80) NOT NULL,
    envelope_version INTEGER NOT NULL,
    reservation_token UUID NOT NULL,
    reserved_at TIMESTAMPTZ NOT NULL,
    published_at TIMESTAMPTZ,
    failed_at TIMESTAMPTZ,

    CONSTRAINT fk_push_prompt_artifact_family
        FOREIGN KEY (task_profile_family_id, project_id, task_type)
        REFERENCES push_semantic_task_profile_families(
            id, project_id, task_type
        )
        ON DELETE RESTRICT,
    CONSTRAINT uq_push_prompt_artifacts_id_project
        UNIQUE (id, project_id),
    CONSTRAINT uq_push_prompt_artifacts_id_project_task
        UNIQUE (id, project_id, task_type),
    CONSTRAINT uq_push_prompt_artifacts_reservation
        UNIQUE (reservation_token),
    CONSTRAINT chk_push_prompt_artifact_task
        CHECK (task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN'
        )),
    CONSTRAINT chk_push_prompt_artifact_state
        CHECK (lifecycle_state IN ('RESERVED', 'PUBLISHED', 'FAILED')),
    CONSTRAINT chk_push_prompt_artifact_digest
        CHECK (plaintext_sha256 ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_push_prompt_artifact_size
        CHECK (plaintext_bytes BETWEEN 1 AND 16384),
    CONSTRAINT chk_push_prompt_artifact_crypto
        CHECK (
            key_version > 0
            AND envelope_version > 0
            AND btrim(aad_version) <> ''
        ),
    CONSTRAINT chk_push_prompt_artifact_locator
        CHECK (
            artifact_locator IS NULL
            OR (
                btrim(artifact_locator) <> ''
                AND artifact_locator !~* '^(data|file|http|https):'
            )
        ),
    CONSTRAINT chk_push_prompt_artifact_lifecycle
        CHECK (
            (lifecycle_state = 'RESERVED'
                AND artifact_locator IS NULL
                AND published_at IS NULL
                AND failed_at IS NULL)
            OR
            (lifecycle_state = 'PUBLISHED'
                AND artifact_locator IS NOT NULL
                AND published_at IS NOT NULL
                AND failed_at IS NULL)
            OR
            (lifecycle_state = 'FAILED'
                AND artifact_locator IS NULL
                AND published_at IS NULL
                AND failed_at IS NOT NULL)
        )
);

CREATE TABLE push_semantic_task_profile_versions
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    task_profile_family_id UUID NOT NULL,
    task_type VARCHAR(64) NOT NULL,
    version_number INTEGER NOT NULL,
    base_version_id UUID,
    prompt_artifact_id UUID NOT NULL,
    prompt_digest VARCHAR(64) NOT NULL,
    safety_envelope_version VARCHAR(80) NOT NULL,
    rubric_version VARCHAR(80) NOT NULL,
    rubric_digest VARCHAR(64) NOT NULL,
    output_schema_version VARCHAR(80) NOT NULL,
    output_schema_digest VARCHAR(64) NOT NULL,
    model_binding_version VARCHAR(80) NOT NULL,
    quality_state VARCHAR(32) NOT NULL,
    protection_json JSONB NOT NULL,
    lint_issues_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_push_task_profile_version_family
        FOREIGN KEY (task_profile_family_id, project_id, task_type)
        REFERENCES push_semantic_task_profile_families(
            id, project_id, task_type
        )
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_task_profile_version_base
        FOREIGN KEY (base_version_id, project_id, task_type)
        REFERENCES push_semantic_task_profile_versions(
            id, project_id, task_type
        )
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_task_profile_version_artifact
        FOREIGN KEY (prompt_artifact_id, project_id, task_type)
        REFERENCES push_semantic_prompt_artifacts(
            id, project_id, task_type
        )
        ON DELETE RESTRICT,
    CONSTRAINT uq_push_task_profile_versions_id_project
        UNIQUE (id, project_id),
    CONSTRAINT uq_push_task_profile_versions_id_project_task
        UNIQUE (id, project_id, task_type),
    CONSTRAINT uq_push_task_profile_versions_number
        UNIQUE (project_id, task_profile_family_id, version_number),
    CONSTRAINT uq_push_task_profile_versions_artifact
        UNIQUE (prompt_artifact_id),
    CONSTRAINT chk_push_task_profile_version_task
        CHECK (task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN'
        )),
    CONSTRAINT chk_push_task_profile_version_number
        CHECK (version_number > 0),
    CONSTRAINT chk_push_task_profile_version_hashes
        CHECK (
            prompt_digest ~ '^[0-9a-f]{64}$'
            AND rubric_digest ~ '^[0-9a-f]{64}$'
            AND output_schema_digest ~ '^[0-9a-f]{64}$'
        ),
    CONSTRAINT chk_push_task_profile_version_quality
        CHECK (quality_state IN (
            'NEEDS_CHECK', 'DEVELOPMENT_PASSED', 'CALIBRATED'
        )),
    CONSTRAINT chk_push_task_profile_version_protection
        CHECK (jsonb_typeof(protection_json) = 'object'),
    CONSTRAINT chk_push_task_profile_version_lint
        CHECK (jsonb_typeof(lint_issues_json) = 'array')
);

CREATE TABLE push_evaluation_profile_draft_task_bindings
(
    project_id UUID NOT NULL,
    draft_id UUID NOT NULL,
    task_type VARCHAR(64) NOT NULL,
    task_profile_version_id UUID NOT NULL,
    binding_revision BIGINT NOT NULL DEFAULT 1,
    updated_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,

    PRIMARY KEY (project_id, draft_id, task_type),
    CONSTRAINT fk_push_draft_task_binding_draft
        FOREIGN KEY (draft_id, project_id)
        REFERENCES push_evaluation_profile_drafts(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_draft_task_binding_version
        FOREIGN KEY (task_profile_version_id, project_id, task_type)
        REFERENCES push_semantic_task_profile_versions(
            id, project_id, task_type
        )
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_draft_task_binding_task
        CHECK (task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN'
        )),
    CONSTRAINT chk_push_draft_task_binding_revision
        CHECK (binding_revision > 0)
);

CREATE INDEX idx_push_task_profile_families_profile
    ON push_semantic_task_profile_families(
        project_id, evaluation_profile_family_id, task_type
    );
CREATE INDEX idx_push_prompt_artifacts_lifecycle
    ON push_semantic_prompt_artifacts(
        lifecycle_state, reserved_at, project_id, id
    );
CREATE INDEX idx_push_task_profile_versions_family
    ON push_semantic_task_profile_versions(
        project_id, task_profile_family_id, version_number DESC
    );
CREATE INDEX idx_push_draft_task_bindings_version
    ON push_evaluation_profile_draft_task_bindings(
        project_id, task_profile_version_id
    );

CREATE OR REPLACE FUNCTION guard_push_prompt_artifact_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE'
        OR OLD.lifecycle_state <> 'RESERVED'
        OR NEW.lifecycle_state NOT IN ('PUBLISHED', 'FAILED')
        OR NEW.id IS DISTINCT FROM OLD.id
        OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.task_profile_family_id IS DISTINCT FROM OLD.task_profile_family_id
        OR NEW.task_type IS DISTINCT FROM OLD.task_type
        OR NEW.plaintext_sha256 IS DISTINCT FROM OLD.plaintext_sha256
        OR NEW.plaintext_bytes IS DISTINCT FROM OLD.plaintext_bytes
        OR NEW.key_version IS DISTINCT FROM OLD.key_version
        OR NEW.aad_version IS DISTINCT FROM OLD.aad_version
        OR NEW.envelope_version IS DISTINCT FROM OLD.envelope_version
        OR NEW.reservation_token IS DISTINCT FROM OLD.reservation_token
        OR NEW.reserved_at IS DISTINCT FROM OLD.reserved_at
    THEN
        RAISE EXCEPTION 'push prompt artifact mutation is invalid'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_prompt_artifacts_guarded
    BEFORE UPDATE OR DELETE ON push_semantic_prompt_artifacts
    FOR EACH ROW EXECUTE FUNCTION guard_push_prompt_artifact_mutation();

CREATE TRIGGER trg_push_task_profile_versions_append_only
    BEFORE UPDATE OR DELETE ON push_semantic_task_profile_versions
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

CREATE OR REPLACE FUNCTION guard_push_draft_task_binding_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE'
        OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.draft_id IS DISTINCT FROM OLD.draft_id
        OR NEW.task_type IS DISTINCT FROM OLD.task_type
        OR NEW.task_profile_version_id IS NOT DISTINCT FROM OLD.task_profile_version_id
        OR NEW.binding_revision <> OLD.binding_revision + 1
        OR NEW.updated_at < OLD.updated_at
    THEN
        RAISE EXCEPTION 'push draft task binding mutation is invalid'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_draft_task_bindings_guarded
    BEFORE UPDATE OR DELETE ON push_evaluation_profile_draft_task_bindings
    FOR EACH ROW EXECUTE FUNCTION guard_push_draft_task_binding_mutation();

REVOKE ALL ON TABLE
    push_semantic_task_profile_families,
    push_semantic_prompt_artifacts,
    push_semantic_task_profile_versions,
    push_evaluation_profile_draft_task_bindings
FROM PUBLIC;

DO $push_profile_prompt_runtime_acl$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        RETURN;
    END IF;

    GRANT SELECT, INSERT ON TABLE
        push_semantic_task_profile_families,
        push_semantic_task_profile_versions
    TO qa_runtime;
    GRANT SELECT, INSERT, UPDATE ON TABLE
        push_semantic_prompt_artifacts,
        push_evaluation_profile_draft_task_bindings
    TO qa_runtime;
END
$push_profile_prompt_runtime_acl$;
