-- Extend the lease-fenced ToV calibration queue to exact evaluator versions.
-- Profile-owned jobs keep their draft/family binding; evaluator-owned jobs
-- carry only the immutable evaluator version identity. No prompt plaintext or
-- corpus rows are stored in either path.
-- The version id is deliberately not a foreign key: packaged built-in
-- evaluator versions have deterministic ids but no database row. The worker
-- re-resolves every exact version and digest before invoking the provider.

ALTER TABLE push_tov_calibration_jobs
    ALTER COLUMN draft_id DROP NOT NULL,
    ALTER COLUMN profile_family_id DROP NOT NULL,
    ADD COLUMN evaluator_code VARCHAR(120),
    ADD COLUMN evaluator_version_id UUID,
    ADD COLUMN evaluator_version INTEGER;

ALTER TABLE push_tov_calibration_jobs
    DROP CONSTRAINT chk_push_tov_calibration_job_prompt_source,
    DROP CONSTRAINT chk_push_tov_calibration_job_prompt_binding;

ALTER TABLE push_tov_calibration_jobs
    ADD CONSTRAINT chk_push_tov_calibration_job_prompt_source
        CHECK (prompt_source IN (
            'BUILT_IN', 'DRAFT_VERSION', 'EVALUATOR_VERSION'
        )),
    ADD CONSTRAINT chk_push_tov_calibration_job_prompt_binding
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
            OR
            (prompt_source = 'EVALUATOR_VERSION'
                AND prompt_version_id IS NULL
                AND prompt_version > 0
                AND built_in_version IS NULL
                AND evaluator_version_id IS NOT NULL)
        ),
    ADD CONSTRAINT chk_push_tov_calibration_job_owner_binding
        CHECK (
            (draft_id IS NOT NULL
                AND profile_family_id IS NOT NULL
                AND evaluator_code IS NULL
                AND evaluator_version_id IS NULL
                AND evaluator_version IS NULL)
            OR
            (draft_id IS NULL
                AND profile_family_id IS NULL
                AND evaluator_code IS NOT NULL
                AND evaluator_code ~ '^TOV_[A-Z0-9_]{1,116}$'
                AND evaluator_version_id IS NOT NULL
                AND evaluator_version > 0)
        ),
    ADD CONSTRAINT chk_push_tov_calibration_job_evaluator_kind
        CHECK (evaluator_code IS NULL OR job_kind = 'FULL');

ALTER TABLE push_tov_calibration_jobs
    DROP CONSTRAINT chk_push_tov_calibration_job_frozen_work;

ALTER TABLE push_tov_calibration_jobs
    ADD CONSTRAINT chk_push_tov_calibration_job_frozen_work
        CHECK (
            (evaluator_code IS NULL AND job_kind = 'DEVELOPMENT'
                AND total_count = 24)
            OR (evaluator_code IS NULL AND job_kind = 'DEVELOPMENT'
                AND total_count = 20
                AND completed_count = 20
                AND status = 'COMPLETED'
                AND completed_at IS NOT NULL)
            OR (evaluator_code IS NULL AND job_kind = 'FULL'
                AND total_count = 360)
            OR (evaluator_code IS NOT NULL AND job_kind = 'FULL'
                AND total_count >= 3
                AND mod(total_count, 3) = 0)
        );

CREATE UNIQUE INDEX uq_push_tov_calibration_jobs_active_evaluator
    ON push_tov_calibration_jobs (
        project_id, evaluator_code, evaluator_version_id, job_kind
    )
    WHERE evaluator_code IS NOT NULL
        AND status IN ('QUEUED', 'RUNNING');

CREATE OR REPLACE FUNCTION enforce_push_tov_calibration_job_binding_immutable()
RETURNS TRIGGER AS $body$
BEGIN
    IF NEW.id IS DISTINCT FROM OLD.id
        OR NEW.project_id IS DISTINCT FROM OLD.project_id
        OR NEW.draft_id IS DISTINCT FROM OLD.draft_id
        OR NEW.draft_revision IS DISTINCT FROM OLD.draft_revision
        OR NEW.profile_family_id IS DISTINCT FROM OLD.profile_family_id
        OR NEW.evaluator_code IS DISTINCT FROM OLD.evaluator_code
        OR NEW.evaluator_version_id IS DISTINCT FROM OLD.evaluator_version_id
        OR NEW.evaluator_version IS DISTINCT FROM OLD.evaluator_version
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

CREATE INDEX idx_push_tov_calibration_jobs_evaluator
    ON push_tov_calibration_jobs(
        project_id, evaluator_code, evaluator_version_id,
        job_kind, requested_at DESC, id DESC
    );
