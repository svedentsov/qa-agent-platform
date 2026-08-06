-- Evaluator-owned prompt versions for semantic/hybrid Push evaluators.
--
-- Managed built-in version 1 remains a deterministic projection of the
-- packaged evaluator registry. Persisted rows start at version 2 and never
-- rewrite the legacy profile-owned prompt history or publication snapshots.

CREATE TABLE push_evaluator_prompt_definitions
(
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    family_code VARCHAR(80) NOT NULL,
    task_type VARCHAR(64) NOT NULL,
    definition_revision BIGINT NOT NULL DEFAULT 1,
    current_version_id UUID,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,

    PRIMARY KEY (project_id, evaluator_code),
    CONSTRAINT fk_push_evaluator_prompt_definition_project
        FOREIGN KEY (project_id)
        REFERENCES test_case_projects(id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_evaluator_prompt_definition_code
        CHECK (evaluator_code ~ '^TOV_[A-Z0-9_]{1,116}$'),
    CONSTRAINT chk_push_evaluator_prompt_definition_family
        CHECK (family_code = 'TONE_OF_VOICE'),
    CONSTRAINT chk_push_evaluator_prompt_definition_task
        CHECK (task_type = 'TONE_OF_VOICE_EVALUATE'),
    CONSTRAINT chk_push_evaluator_prompt_definition_revision
        CHECK (definition_revision > 0),
    CONSTRAINT chk_push_evaluator_prompt_definition_actors
        CHECK (
            btrim(created_by) <> ''
            AND btrim(updated_by) <> ''
            AND updated_at >= created_at
        )
);

CREATE TABLE push_evaluator_prompt_artifacts
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    lifecycle_state VARCHAR(24) NOT NULL,
    artifact_locator TEXT,
    plaintext_sha256 CHAR(64) NOT NULL,
    plaintext_bytes INTEGER NOT NULL,
    key_version INTEGER NOT NULL,
    aad_version VARCHAR(80) NOT NULL,
    envelope_version INTEGER NOT NULL,
    reservation_token UUID NOT NULL,
    reserved_at TIMESTAMPTZ NOT NULL,
    published_at TIMESTAMPTZ,
    failed_at TIMESTAMPTZ,

    CONSTRAINT fk_push_evaluator_prompt_artifact_definition
        FOREIGN KEY (project_id, evaluator_code)
        REFERENCES push_evaluator_prompt_definitions(
            project_id, evaluator_code
        )
        ON DELETE RESTRICT,
    CONSTRAINT uq_push_evaluator_prompt_artifact_project
        UNIQUE (id, project_id),
    CONSTRAINT uq_push_evaluator_prompt_artifact_scope
        UNIQUE (id, project_id, evaluator_code),
    CONSTRAINT uq_push_evaluator_prompt_artifact_reservation
        UNIQUE (reservation_token),
    CONSTRAINT chk_push_evaluator_prompt_artifact_state
        CHECK (lifecycle_state IN ('RESERVED', 'PUBLISHED', 'FAILED')),
    CONSTRAINT chk_push_evaluator_prompt_artifact_digest
        CHECK (plaintext_sha256 ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_push_evaluator_prompt_artifact_size
        CHECK (plaintext_bytes BETWEEN 1 AND 16384),
    CONSTRAINT chk_push_evaluator_prompt_artifact_crypto
        CHECK (
            key_version > 0
            AND envelope_version > 0
            AND btrim(aad_version) <> ''
        ),
    CONSTRAINT chk_push_evaluator_prompt_artifact_locator
        CHECK (
            artifact_locator IS NULL
            OR (
                btrim(artifact_locator) <> ''
                AND artifact_locator !~* '^(data|file|http|https):'
            )
        ),
    CONSTRAINT chk_push_evaluator_prompt_artifact_lifecycle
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

CREATE TABLE push_evaluator_prompt_versions
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    evaluator_code VARCHAR(120) NOT NULL,
    version_number INTEGER NOT NULL,
    base_version_id UUID NOT NULL,
    prompt_artifact_id UUID NOT NULL,
    prompt_digest CHAR(64) NOT NULL,
    safety_envelope_version VARCHAR(80) NOT NULL,
    rubric_version VARCHAR(80) NOT NULL,
    rubric_digest CHAR(64) NOT NULL,
    output_schema_version VARCHAR(80) NOT NULL,
    output_schema_digest CHAR(64) NOT NULL,
    model_binding_mode VARCHAR(32) NOT NULL,
    model_ref VARCHAR(200),
    model_binding_version VARCHAR(80) NOT NULL,
    quality_state VARCHAR(32) NOT NULL,
    protection_json JSONB NOT NULL,
    lint_issues_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    idempotency_key_hash CHAR(64) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_push_evaluator_prompt_version_definition
        FOREIGN KEY (project_id, evaluator_code)
        REFERENCES push_evaluator_prompt_definitions(
            project_id, evaluator_code
        )
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_evaluator_prompt_version_artifact
        FOREIGN KEY (prompt_artifact_id, project_id, evaluator_code)
        REFERENCES push_evaluator_prompt_artifacts(
            id, project_id, evaluator_code
        )
        ON DELETE RESTRICT,
    CONSTRAINT uq_push_evaluator_prompt_version_scope
        UNIQUE (id, project_id, evaluator_code),
    CONSTRAINT uq_push_evaluator_prompt_version_number
        UNIQUE (project_id, evaluator_code, version_number),
    CONSTRAINT uq_push_evaluator_prompt_version_artifact
        UNIQUE (prompt_artifact_id),
    CONSTRAINT uq_push_evaluator_prompt_version_idempotency
        UNIQUE (project_id, evaluator_code, idempotency_key_hash),
    CONSTRAINT chk_push_evaluator_prompt_version_number
        CHECK (version_number >= 2),
    CONSTRAINT chk_push_evaluator_prompt_version_hashes
        CHECK (
            prompt_digest ~ '^[0-9a-f]{64}$'
            AND rubric_digest ~ '^[0-9a-f]{64}$'
            AND output_schema_digest ~ '^[0-9a-f]{64}$'
            AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
            AND request_fingerprint ~ '^[0-9a-f]{64}$'
        ),
    CONSTRAINT chk_push_evaluator_prompt_version_model
        CHECK (
            (model_binding_mode = 'PROJECT_DEFAULT' AND model_ref IS NULL)
            OR
            (model_binding_mode = 'PINNED'
                AND model_ref IS NOT NULL
                AND btrim(model_ref) <> '')
        ),
    CONSTRAINT chk_push_evaluator_prompt_version_quality
        CHECK (quality_state IN (
            'NEEDS_CHECK', 'DEVELOPMENT_PASSED', 'CALIBRATED'
        )),
    CONSTRAINT chk_push_evaluator_prompt_version_json
        CHECK (
            jsonb_typeof(protection_json) = 'object'
            AND jsonb_typeof(lint_issues_json) = 'array'
        ),
    CONSTRAINT chk_push_evaluator_prompt_version_metadata
        CHECK (
            btrim(safety_envelope_version) <> ''
            AND btrim(rubric_version) <> ''
            AND btrim(output_schema_version) <> ''
            AND btrim(model_binding_version) <> ''
            AND btrim(created_by) <> ''
        )
);

ALTER TABLE push_evaluator_prompt_definitions
    ADD CONSTRAINT fk_push_evaluator_prompt_definition_current
        FOREIGN KEY (current_version_id, project_id, evaluator_code)
        REFERENCES push_evaluator_prompt_versions(
            id, project_id, evaluator_code
        )
        ON DELETE RESTRICT;

CREATE INDEX idx_push_evaluator_prompt_versions_history
    ON push_evaluator_prompt_versions(
        project_id, evaluator_code, version_number DESC
    );

CREATE INDEX idx_push_evaluator_prompt_artifacts_lifecycle
    ON push_evaluator_prompt_artifacts(
        lifecycle_state, reserved_at, project_id, id
    );

CREATE OR REPLACE FUNCTION guard_push_evaluator_prompt_definition_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE'
        OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
        OR NEW.family_code IS DISTINCT FROM OLD.family_code
        OR NEW.task_type IS DISTINCT FROM OLD.task_type
        OR NEW.created_by IS DISTINCT FROM OLD.created_by
        OR NEW.created_at IS DISTINCT FROM OLD.created_at
        OR NEW.current_version_id IS NULL
        OR NEW.current_version_id IS NOT DISTINCT FROM OLD.current_version_id
        OR NEW.definition_revision <> OLD.definition_revision + 1
        OR NEW.updated_at < OLD.updated_at
    THEN
        RAISE EXCEPTION 'push evaluator prompt definition mutation is invalid'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_evaluator_prompt_definitions_guarded
    BEFORE UPDATE OR DELETE ON push_evaluator_prompt_definitions
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_evaluator_prompt_definition_mutation();

CREATE OR REPLACE FUNCTION guard_push_evaluator_prompt_artifact_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE'
        OR OLD.lifecycle_state <> 'RESERVED'
        OR NEW.lifecycle_state NOT IN ('PUBLISHED', 'FAILED')
        OR NEW.id IS DISTINCT FROM OLD.id
        OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
        OR NEW.plaintext_sha256 IS DISTINCT FROM OLD.plaintext_sha256
        OR NEW.plaintext_bytes IS DISTINCT FROM OLD.plaintext_bytes
        OR NEW.key_version IS DISTINCT FROM OLD.key_version
        OR NEW.aad_version IS DISTINCT FROM OLD.aad_version
        OR NEW.envelope_version IS DISTINCT FROM OLD.envelope_version
        OR NEW.reservation_token IS DISTINCT FROM OLD.reservation_token
        OR NEW.reserved_at IS DISTINCT FROM OLD.reserved_at
    THEN
        RAISE EXCEPTION 'push evaluator prompt artifact mutation is invalid'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_evaluator_prompt_artifacts_guarded
    BEFORE UPDATE OR DELETE ON push_evaluator_prompt_artifacts
    FOR EACH ROW
    EXECUTE FUNCTION guard_push_evaluator_prompt_artifact_mutation();

CREATE TRIGGER trg_push_evaluator_prompt_versions_append_only
    BEFORE UPDATE OR DELETE ON push_evaluator_prompt_versions
    FOR EACH ROW
    EXECUTE FUNCTION reject_pushquality_append_only_mutation();

REVOKE ALL ON TABLE
    push_evaluator_prompt_definitions,
    push_evaluator_prompt_artifacts,
    push_evaluator_prompt_versions
FROM PUBLIC;

DO $push_evaluator_prompt_runtime_acl$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        RETURN;
    END IF;

    REVOKE ALL PRIVILEGES ON TABLE
        push_evaluator_prompt_definitions,
        push_evaluator_prompt_artifacts,
        push_evaluator_prompt_versions
    FROM qa_runtime;

    GRANT SELECT, INSERT, UPDATE ON TABLE
        push_evaluator_prompt_definitions,
        push_evaluator_prompt_artifacts
    TO qa_runtime;

    GRANT SELECT, INSERT ON TABLE
        push_evaluator_prompt_versions
    TO qa_runtime;
END
$push_evaluator_prompt_runtime_acl$;

COMMENT ON TABLE push_evaluator_prompt_definitions IS
    'Mutable current pointer for project-scoped evaluator prompt versions.';
COMMENT ON TABLE push_evaluator_prompt_versions IS
    'Immutable custom evaluator prompt versions; managed built-in v1 is packaged.';
COMMENT ON TABLE push_evaluator_prompt_artifacts IS
    'Metadata for encrypted evaluator prompt bundles stored outside PostgreSQL.';
