-- Durable, project-scoped foundation for the Push evaluation profile builder.
-- Existing push_evaluation_profiles rows remain immutable and are linked to a
-- stable family through a separate binding table.

CREATE TABLE push_evaluation_profile_families
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    stable_key VARCHAR(200) NOT NULL,
    display_name VARCHAR(160) NOT NULL,
    description VARCHAR(1000) NOT NULL DEFAULT '',
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_push_profile_families_project_key
        UNIQUE (project_id, stable_key),
    CONSTRAINT uq_push_profile_families_id_project
        UNIQUE (id, project_id),
    CONSTRAINT chk_push_profile_families_key
        CHECK (btrim(stable_key) <> ''),
    CONSTRAINT chk_push_profile_families_name
        CHECK (btrim(display_name) <> ''),
    CONSTRAINT chk_push_profile_families_timestamps
        CHECK (updated_at >= created_at)
);

ALTER TABLE push_evaluation_profiles
    ADD CONSTRAINT uq_push_evaluation_profiles_id_project
        UNIQUE (id, project_id);

CREATE TABLE push_evaluation_profile_version_bindings
(
    profile_id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    profile_family_id UUID NOT NULL,
    availability_status VARCHAR(24) NOT NULL,
    profile_schema_version VARCHAR(80) NOT NULL,
    published_at TIMESTAMPTZ NOT NULL,
    retired_by VARCHAR(255),
    retired_at TIMESTAMPTZ,
    retirement_reason_code VARCHAR(100),

    CONSTRAINT fk_push_profile_binding_profile
        FOREIGN KEY (profile_id, project_id)
        REFERENCES push_evaluation_profiles(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_profile_binding_family
        FOREIGN KEY (profile_family_id, project_id)
        REFERENCES push_evaluation_profile_families(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_push_profile_bindings_profile_project
        UNIQUE (profile_id, project_id),
    CONSTRAINT uq_push_profile_bindings_family_version
        UNIQUE (profile_family_id, profile_id),
    CONSTRAINT chk_push_profile_bindings_status
        CHECK (availability_status IN ('PUBLISHED', 'RETIRED')),
    CONSTRAINT chk_push_profile_bindings_retirement
        CHECK (
            (availability_status = 'PUBLISHED'
                AND retired_by IS NULL
                AND retired_at IS NULL
                AND retirement_reason_code IS NULL)
            OR
            (availability_status = 'RETIRED'
                AND retired_by IS NOT NULL
                AND retired_at IS NOT NULL
                AND retirement_reason_code IS NOT NULL)
        )
);

CREATE TABLE push_evaluation_profile_drafts
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    profile_family_id UUID NOT NULL,
    base_profile_id UUID,
    status VARCHAR(24) NOT NULL DEFAULT 'DRAFT',
    preset_code VARCHAR(40) NOT NULL,
    form_schema_version VARCHAR(80) NOT NULL,
    form_json JSONB NOT NULL,
    revision BIGINT NOT NULL DEFAULT 1,
    validation_state VARCHAR(24) NOT NULL DEFAULT 'DIRTY',
    validation_issues_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    config_fingerprint VARCHAR(64),
    idempotency_key_hash VARCHAR(64) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_push_profile_drafts_family
        FOREIGN KEY (profile_family_id, project_id)
        REFERENCES push_evaluation_profile_families(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_profile_drafts_base
        FOREIGN KEY (base_profile_id, project_id)
        REFERENCES push_evaluation_profiles(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_push_profile_drafts_id_project
        UNIQUE (id, project_id),
    CONSTRAINT uq_push_profile_drafts_idempotency
        UNIQUE (project_id, idempotency_key_hash),
    CONSTRAINT chk_push_profile_drafts_status
        CHECK (status IN ('DRAFT', 'PUBLISHED', 'ABANDONED')),
    CONSTRAINT chk_push_profile_drafts_preset
        CHECK (preset_code IN ('RECOMMENDED', 'PROMO', 'SERVICE', 'WINBACK')),
    CONSTRAINT chk_push_profile_drafts_form
        CHECK (jsonb_typeof(form_json) = 'object'),
    CONSTRAINT chk_push_profile_drafts_revision
        CHECK (revision > 0),
    CONSTRAINT chk_push_profile_drafts_validation
        CHECK (validation_state IN ('DIRTY', 'VALID', 'INVALID')),
    CONSTRAINT chk_push_profile_drafts_validation_issues
        CHECK (jsonb_typeof(validation_issues_json) = 'array'),
    CONSTRAINT chk_push_profile_drafts_fingerprint
        CHECK (
            config_fingerprint IS NULL
            OR config_fingerprint ~ '^[0-9a-f]{64}$'
        ),
    CONSTRAINT chk_push_profile_drafts_idempotency_hash
        CHECK (idempotency_key_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_push_profile_drafts_timestamps
        CHECK (updated_at >= created_at)
);

CREATE TABLE push_evaluation_profile_defaults
(
    project_id UUID PRIMARY KEY REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    profile_family_id UUID NOT NULL,
    profile_id UUID NOT NULL,
    set_by VARCHAR(255) NOT NULL,
    set_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_push_profile_defaults_family
        FOREIGN KEY (profile_family_id, project_id)
        REFERENCES push_evaluation_profile_families(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_profile_defaults_profile
        FOREIGN KEY (profile_id, project_id)
        REFERENCES push_evaluation_profile_version_bindings(profile_id, project_id)
        ON DELETE RESTRICT
);

CREATE TABLE push_evaluation_profile_events
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES test_case_projects(id) ON DELETE RESTRICT,
    profile_family_id UUID,
    draft_id UUID,
    profile_id UUID,
    event_type VARCHAR(48) NOT NULL,
    reason_code VARCHAR(100) NOT NULL,
    actor_id VARCHAR(255) NOT NULL,
    old_config_fingerprint VARCHAR(64),
    new_config_fingerprint VARCHAR(64),
    old_prompt_digest VARCHAR(64),
    new_prompt_digest VARCHAR(64),
    request_fingerprint VARCHAR(64),
    metadata_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    occurred_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_push_profile_events_family
        FOREIGN KEY (profile_family_id, project_id)
        REFERENCES push_evaluation_profile_families(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_profile_events_draft
        FOREIGN KEY (draft_id, project_id)
        REFERENCES push_evaluation_profile_drafts(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_profile_events_profile
        FOREIGN KEY (profile_id, project_id)
        REFERENCES push_evaluation_profiles(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT chk_push_profile_events_type
        CHECK (event_type IN (
            'DRAFT_CREATED', 'DRAFT_UPDATED', 'DRAFT_VALIDATED',
            'PROMPT_UPDATED', 'DEVELOPMENT_CHECK_STARTED',
            'CALIBRATION_STARTED', 'PROFILE_PUBLISHED',
            'DEFAULT_CHANGED', 'PROFILE_RETIRED', 'DRAFT_ABANDONED'
        )),
    CONSTRAINT chk_push_profile_events_reason
        CHECK (reason_code ~ '^[A-Z][A-Z0-9_]{0,99}$'),
    CONSTRAINT chk_push_profile_events_hashes
        CHECK (
            (old_config_fingerprint IS NULL
                OR old_config_fingerprint ~ '^[0-9a-f]{64}$')
            AND (new_config_fingerprint IS NULL
                OR new_config_fingerprint ~ '^[0-9a-f]{64}$')
            AND (old_prompt_digest IS NULL
                OR old_prompt_digest ~ '^[0-9a-f]{64}$')
            AND (new_prompt_digest IS NULL
                OR new_prompt_digest ~ '^[0-9a-f]{64}$')
            AND (request_fingerprint IS NULL
                OR request_fingerprint ~ '^[0-9a-f]{64}$')
        ),
    CONSTRAINT chk_push_profile_events_metadata
        CHECK (jsonb_typeof(metadata_json) = 'object')
);

CREATE INDEX idx_push_profile_families_catalog
    ON push_evaluation_profile_families(project_id, updated_at DESC, id);
CREATE INDEX idx_push_profile_bindings_family
    ON push_evaluation_profile_version_bindings(
        project_id, profile_family_id, availability_status, published_at DESC
    );
CREATE INDEX idx_push_profile_drafts_family
    ON push_evaluation_profile_drafts(
        project_id, profile_family_id, status, updated_at DESC
    );
CREATE INDEX idx_push_profile_events_family
    ON push_evaluation_profile_events(
        project_id, profile_family_id, occurred_at DESC, id
    );

-- Backfill every pre-builder v1 profile without updating the protected profile row.
INSERT INTO push_evaluation_profile_families (
    id, project_id, stable_key, display_name, description,
    created_by, created_at, updated_by, updated_at
)
SELECT gen_random_uuid(),
       profile.project_id,
       'legacy:' || profile.name,
       profile.name,
       '',
       min(profile.created_by),
       min(profile.created_at),
       min(profile.created_by),
       max(profile.updated_at)
  FROM push_evaluation_profiles profile
 GROUP BY profile.project_id, profile.name
ON CONFLICT (project_id, stable_key) DO NOTHING;

INSERT INTO push_evaluation_profile_version_bindings (
    profile_id, project_id, profile_family_id, availability_status,
    profile_schema_version, published_at, retired_by, retired_at,
    retirement_reason_code
)
SELECT profile.id,
       profile.project_id,
       family.id,
       CASE WHEN profile.status = 'RETIRED' THEN 'RETIRED' ELSE 'PUBLISHED' END,
       profile.profile_schema_version,
       profile.created_at,
       CASE WHEN profile.status = 'RETIRED' THEN profile.created_by ELSE NULL END,
       CASE WHEN profile.status = 'RETIRED' THEN profile.updated_at ELSE NULL END,
       CASE WHEN profile.status = 'RETIRED' THEN 'LEGACY_RETIRED' ELSE NULL END
  FROM push_evaluation_profiles profile
  JOIN push_evaluation_profile_families family
    ON family.project_id = profile.project_id
   AND family.stable_key = 'legacy:' || profile.name
 WHERE profile.status IN ('PUBLISHED', 'RETIRED')
ON CONFLICT (profile_id) DO NOTHING;

CREATE OR REPLACE FUNCTION guard_push_profile_draft_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE' OR OLD.status <> 'DRAFT' THEN
        RAISE EXCEPTION 'terminal push evaluation profile draft is immutable'
            USING ERRCODE = '23514';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id
        OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.profile_family_id IS DISTINCT FROM OLD.profile_family_id
        OR NEW.base_profile_id IS DISTINCT FROM OLD.base_profile_id
        OR NEW.form_schema_version IS DISTINCT FROM OLD.form_schema_version
        OR NEW.idempotency_key_hash IS DISTINCT FROM OLD.idempotency_key_hash
        OR NEW.created_by IS DISTINCT FROM OLD.created_by
        OR NEW.created_at IS DISTINCT FROM OLD.created_at
        OR NEW.revision <> OLD.revision + 1
    THEN
        RAISE EXCEPTION 'push evaluation profile draft mutation is invalid'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_profile_drafts_guarded
    BEFORE UPDATE OR DELETE ON push_evaluation_profile_drafts
    FOR EACH ROW EXECUTE FUNCTION guard_push_profile_draft_mutation();

CREATE OR REPLACE FUNCTION guard_push_profile_binding_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'DELETE'
        OR OLD.availability_status <> 'PUBLISHED'
        OR NEW.availability_status <> 'RETIRED'
        OR NEW.profile_id IS DISTINCT FROM OLD.profile_id
        OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.profile_family_id IS DISTINCT FROM OLD.profile_family_id
        OR NEW.profile_schema_version IS DISTINCT FROM OLD.profile_schema_version
        OR NEW.published_at IS DISTINCT FROM OLD.published_at
        OR NEW.retired_by IS NULL
        OR NEW.retired_at IS NULL
        OR NEW.retirement_reason_code IS NULL
    THEN
        RAISE EXCEPTION 'push evaluation profile binding is immutable'
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_push_profile_bindings_guarded
    BEFORE UPDATE OR DELETE ON push_evaluation_profile_version_bindings
    FOR EACH ROW EXECUTE FUNCTION guard_push_profile_binding_mutation();

CREATE TRIGGER trg_push_profile_events_append_only
    BEFORE UPDATE OR DELETE ON push_evaluation_profile_events
    FOR EACH ROW EXECUTE FUNCTION reject_pushquality_append_only_mutation();

REVOKE ALL ON TABLE
    push_evaluation_profile_families,
    push_evaluation_profile_version_bindings,
    push_evaluation_profile_drafts,
    push_evaluation_profile_defaults,
    push_evaluation_profile_events
FROM PUBLIC;

DO $push_profile_builder_runtime_acl$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        RETURN;
    END IF;

    GRANT SELECT, INSERT, UPDATE ON TABLE
        push_evaluation_profile_families,
        push_evaluation_profile_drafts,
        push_evaluation_profile_defaults
    TO qa_runtime;
    GRANT DELETE ON TABLE push_evaluation_profile_defaults TO qa_runtime;
    GRANT SELECT, INSERT ON TABLE
        push_evaluation_profile_version_bindings,
        push_evaluation_profile_events
    TO qa_runtime;
    GRANT UPDATE (
        availability_status, retired_by, retired_at, retirement_reason_code
    ) ON TABLE push_evaluation_profile_version_bindings TO qa_runtime;
END
$push_profile_builder_runtime_acl$;
