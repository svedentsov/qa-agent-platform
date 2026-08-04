-- Durable profile-v3 Tone of Voice development/full calibration jobs.
-- Private corpus rows, oracle labels, message text, prompt plaintext and raw
-- provider responses are deliberately absent. Only immutable identities,
-- bounded aggregate diagnostics and privacy-safe report summaries persist.

CREATE TABLE push_tov_calibration_jobs (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    draft_id UUID NOT NULL,
    draft_revision BIGINT NOT NULL,
    profile_family_id UUID NOT NULL,
    task_type VARCHAR(64) NOT NULL DEFAULT 'TONE_OF_VOICE_EVALUATE',
    job_kind VARCHAR(24) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'QUEUED',

    prompt_source VARCHAR(32) NOT NULL,
    prompt_version_id UUID,
    prompt_version INTEGER,
    built_in_version VARCHAR(80),
    prompt_digest CHAR(64) NOT NULL,
    profile_fingerprint CHAR(64) NOT NULL,

    corpus_version VARCHAR(120) NOT NULL,
    corpus_manifest_digest CHAR(64) NOT NULL,
    policy_digest CHAR(64) NOT NULL,
    rubric_digest CHAR(64) NOT NULL,
    schema_digest CHAR(64) NOT NULL,
    model_digest CHAR(64) NOT NULL,
    reference_digest CHAR(64) NOT NULL,

    completed_count INTEGER NOT NULL DEFAULT 0,
    total_count INTEGER NOT NULL,
    calibration_status VARCHAR(32) NOT NULL DEFAULT 'UNCALIBRATED',
    development_summary_json JSONB,
    report_summary_json JSONB,
    failure_code VARCHAR(96),

    idempotency_key_hash CHAR(64) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    requested_by VARCHAR(255) NOT NULL,
    requested_at TIMESTAMPTZ NOT NULL,
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,

    execution_number INTEGER NOT NULL DEFAULT 0,
    lease_owner VARCHAR(255),
    lease_token UUID,
    lease_expires_at TIMESTAMPTZ,

    CONSTRAINT fk_push_tov_calibration_job_draft
        FOREIGN KEY (draft_id, project_id)
        REFERENCES push_evaluation_profile_drafts(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_tov_calibration_job_family
        FOREIGN KEY (profile_family_id, project_id)
        REFERENCES push_evaluation_profile_families(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_tov_calibration_job_prompt
        FOREIGN KEY (prompt_version_id, project_id, task_type)
        REFERENCES push_semantic_task_profile_versions(
            id, project_id, task_type
        )
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_tov_calibration_job_corpus
        FOREIGN KEY (corpus_manifest_digest)
        REFERENCES push_tov_calibration_corpora(manifest_digest)
        ON DELETE RESTRICT,
    CONSTRAINT uq_push_tov_calibration_job_id_project
        UNIQUE (id, project_id),
    CONSTRAINT uq_push_tov_calibration_job_idempotency
        UNIQUE (project_id, idempotency_key_hash),
    CONSTRAINT chk_push_tov_calibration_job_task
        CHECK (task_type = 'TONE_OF_VOICE_EVALUATE'),
    CONSTRAINT chk_push_tov_calibration_job_kind
        CHECK (job_kind IN ('DEVELOPMENT', 'FULL')),
    CONSTRAINT chk_push_tov_calibration_job_status
        CHECK (status IN ('QUEUED', 'RUNNING', 'COMPLETED', 'FAILED')),
    CONSTRAINT chk_push_tov_calibration_job_prompt_source
        CHECK (prompt_source IN ('BUILT_IN', 'DRAFT_VERSION')),
    CONSTRAINT chk_push_tov_calibration_job_prompt_binding
        CHECK (
            (prompt_source = 'BUILT_IN'
                AND prompt_version_id IS NULL
                AND prompt_version IS NULL
                AND built_in_version IS NOT NULL)
            OR
            (prompt_source = 'DRAFT_VERSION'
                AND prompt_version_id IS NOT NULL
                AND prompt_version > 0
                AND built_in_version IS NULL)
        ),
    CONSTRAINT chk_push_tov_calibration_job_hashes
        CHECK (
            prompt_digest ~ '^[0-9a-f]{64}$'
            AND profile_fingerprint ~ '^[0-9a-f]{64}$'
            AND corpus_manifest_digest ~ '^[0-9a-f]{64}$'
            AND policy_digest ~ '^[0-9a-f]{64}$'
            AND rubric_digest ~ '^[0-9a-f]{64}$'
            AND schema_digest ~ '^[0-9a-f]{64}$'
            AND model_digest ~ '^[0-9a-f]{64}$'
            AND reference_digest ~ '^[0-9a-f]{64}$'
            AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
            AND request_fingerprint ~ '^[0-9a-f]{64}$'
        ),
    CONSTRAINT chk_push_tov_calibration_job_frozen_work
        CHECK (
            (job_kind = 'DEVELOPMENT' AND total_count = 20)
            OR (job_kind = 'FULL' AND total_count = 360)
        ),
    CONSTRAINT chk_push_tov_calibration_job_progress
        CHECK (
            draft_revision > 0
            AND completed_count BETWEEN 0 AND total_count
            AND execution_number >= 0
        ),
    CONSTRAINT chk_push_tov_calibration_job_result
        CHECK (
            calibration_status IN (
                'UNCALIBRATED',
                'CALIBRATED_ADVISORY',
                'DEGRADED_ADVISORY'
            )
            AND (
                development_summary_json IS NULL
                OR jsonb_typeof(development_summary_json) = 'object'
            )
            AND (
                report_summary_json IS NULL
                OR jsonb_typeof(report_summary_json) = 'object'
            )
            AND (job_kind <> 'DEVELOPMENT'
                OR calibration_status = 'UNCALIBRATED')
            AND (report_summary_json IS NULL
                OR job_kind = 'FULL')
            AND (development_summary_json IS NULL
                OR job_kind = 'DEVELOPMENT')
        ),
    CONSTRAINT chk_push_tov_calibration_job_terminal
        CHECK (
            (status IN ('QUEUED', 'RUNNING')
                AND completed_at IS NULL
                AND development_summary_json IS NULL
                AND report_summary_json IS NULL)
            OR
            (status = 'FAILED'
                AND completed_at IS NOT NULL
                AND development_summary_json IS NULL
                AND report_summary_json IS NULL)
            OR
            (status = 'COMPLETED'
                AND completed_at IS NOT NULL
                AND completed_count = total_count
                AND (
                    job_kind = 'DEVELOPMENT'
                        AND development_summary_json IS NOT NULL
                        AND report_summary_json IS NULL
                    OR job_kind = 'FULL'
                        AND development_summary_json IS NULL
                        AND report_summary_json IS NOT NULL
                ))
        ),
    CONSTRAINT chk_push_tov_calibration_job_lease
        CHECK (
            (lease_owner IS NULL
                AND lease_token IS NULL
                AND lease_expires_at IS NULL)
            OR
            (status = 'RUNNING'
                AND lease_owner IS NOT NULL
                AND lease_token IS NOT NULL
                AND lease_expires_at IS NOT NULL)
        )
);

CREATE INDEX idx_push_tov_calibration_jobs_claim
    ON push_tov_calibration_jobs (
        status, lease_expires_at, requested_at, id
    );

CREATE INDEX idx_push_tov_calibration_jobs_draft
    ON push_tov_calibration_jobs (
        project_id, draft_id, requested_at DESC
    );

-- One expensive provider run of each kind may be active for a draft. This is
-- database-enforced so concurrent tabs with different idempotency keys cannot
-- double the private-corpus/provider budget.
CREATE UNIQUE INDEX uq_push_tov_calibration_jobs_active
    ON push_tov_calibration_jobs (project_id, draft_id, job_kind)
    WHERE status IN ('QUEUED', 'RUNNING');

CREATE OR REPLACE FUNCTION enforce_push_tov_calibration_job_binding_immutable()
RETURNS TRIGGER AS $body$
BEGIN
    IF NEW.id IS DISTINCT FROM OLD.id
        OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.draft_id IS DISTINCT FROM OLD.draft_id
        OR NEW.draft_revision IS DISTINCT FROM OLD.draft_revision
        OR NEW.profile_family_id IS DISTINCT FROM OLD.profile_family_id
        OR NEW.task_type IS DISTINCT FROM OLD.task_type
        OR NEW.job_kind IS DISTINCT FROM OLD.job_kind
        OR NEW.prompt_source IS DISTINCT FROM OLD.prompt_source
        OR NEW.prompt_version_id IS DISTINCT FROM OLD.prompt_version_id
        OR NEW.prompt_version IS DISTINCT FROM OLD.prompt_version
        OR NEW.built_in_version IS DISTINCT FROM OLD.built_in_version
        OR NEW.prompt_digest IS DISTINCT FROM OLD.prompt_digest
        OR NEW.profile_fingerprint IS DISTINCT FROM OLD.profile_fingerprint
        OR NEW.corpus_version IS DISTINCT FROM OLD.corpus_version
        OR NEW.corpus_manifest_digest IS DISTINCT FROM OLD.corpus_manifest_digest
        OR NEW.policy_digest IS DISTINCT FROM OLD.policy_digest
        OR NEW.rubric_digest IS DISTINCT FROM OLD.rubric_digest
        OR NEW.schema_digest IS DISTINCT FROM OLD.schema_digest
        OR NEW.model_digest IS DISTINCT FROM OLD.model_digest
        OR NEW.reference_digest IS DISTINCT FROM OLD.reference_digest
        OR NEW.total_count IS DISTINCT FROM OLD.total_count
        OR NEW.idempotency_key_hash IS DISTINCT FROM OLD.idempotency_key_hash
        OR NEW.request_fingerprint IS DISTINCT FROM OLD.request_fingerprint
        OR NEW.requested_by IS DISTINCT FROM OLD.requested_by
        OR NEW.requested_at IS DISTINCT FROM OLD.requested_at THEN
        RAISE EXCEPTION 'profile-v3 ToV calibration binding is immutable';
    END IF;
    RETURN NEW;
END
$body$ LANGUAGE plpgsql;

CREATE TRIGGER trg_push_tov_calibration_job_binding_immutable
    BEFORE UPDATE ON push_tov_calibration_jobs
    FOR EACH ROW
    EXECUTE FUNCTION enforce_push_tov_calibration_job_binding_immutable();

REVOKE ALL ON TABLE push_tov_calibration_jobs FROM PUBLIC;

DO $push_tov_calibration_job_acl$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        GRANT SELECT, INSERT, UPDATE
            ON TABLE push_tov_calibration_jobs
            TO qa_runtime;
    END IF;
END
$push_tov_calibration_job_acl$;

COMMENT ON TABLE push_tov_calibration_jobs IS
    'Private durable ToV calibration queue; contains no corpus text, oracle labels, prompt plaintext or raw provider responses.';
COMMENT ON COLUMN push_tov_calibration_jobs.development_summary_json IS
    'Bounded observation/failure counts only; no case identities or private content.';
COMMENT ON COLUMN push_tov_calibration_jobs.report_summary_json IS
    'Per-family aggregate metrics and digests only; no held-out examples or raw model response.';
