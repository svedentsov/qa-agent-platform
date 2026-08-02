-- Durable, fenced quality checks for exact profile prompt versions. Acceptance
-- corpora are claimed once per semantic task and become permanently EXPOSED
-- before the first provider request. Raw prompts and corpus rows never enter
-- these tables.

CREATE TABLE push_semantic_acceptance_corpora
(
    id UUID PRIMARY KEY,
    task_type VARCHAR(64) NOT NULL,
    corpus_version VARCHAR(120) NOT NULL,
    manifest_digest VARCHAR(64) NOT NULL,
    oracle_version VARCHAR(120) NOT NULL,
    locale VARCHAR(40) NOT NULL,
    pool_status VARCHAR(24) NOT NULL DEFAULT 'AVAILABLE',
    reserved_by_job_id UUID,
    reserved_task_fingerprint VARCHAR(64),
    reserved_at TIMESTAMPTZ,
    exposed_at TIMESTAMPTZ,

    CONSTRAINT uq_push_acceptance_corpus_task_version
        UNIQUE (task_type, corpus_version),
    CONSTRAINT chk_push_acceptance_corpus_task
        CHECK (task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN'
        )),
    CONSTRAINT chk_push_acceptance_corpus_hashes
        CHECK (
            manifest_digest ~ '^[0-9a-f]{64}$'
            AND (
                reserved_task_fingerprint IS NULL
                OR reserved_task_fingerprint ~ '^[0-9a-f]{64}$'
            )
        ),
    CONSTRAINT chk_push_acceptance_corpus_status
        CHECK (pool_status IN ('AVAILABLE', 'RESERVED', 'EXPOSED')),
    CONSTRAINT chk_push_acceptance_corpus_lifecycle
        CHECK (
            (pool_status = 'AVAILABLE'
                AND reserved_by_job_id IS NULL
                AND reserved_task_fingerprint IS NULL
                AND reserved_at IS NULL
                AND exposed_at IS NULL)
            OR
            (pool_status = 'RESERVED'
                AND reserved_by_job_id IS NOT NULL
                AND reserved_task_fingerprint IS NOT NULL
                AND reserved_at IS NOT NULL
                AND exposed_at IS NULL)
            OR
            (pool_status = 'EXPOSED'
                AND reserved_by_job_id IS NOT NULL
                AND reserved_task_fingerprint IS NOT NULL
                AND reserved_at IS NOT NULL
                AND exposed_at IS NOT NULL)
        )
);

CREATE TABLE push_semantic_calibration_jobs
(
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    draft_id UUID NOT NULL,
    draft_revision BIGINT NOT NULL,
    profile_family_id UUID NOT NULL,
    task_type VARCHAR(64) NOT NULL,
    check_kind VARCHAR(24) NOT NULL,
    status VARCHAR(24) NOT NULL,

    prompt_source VARCHAR(32) NOT NULL,
    prompt_version_id UUID,
    prompt_version INTEGER,
    built_in_version VARCHAR(80),
    prompt_digest VARCHAR(64) NOT NULL,
    protection_json JSONB NOT NULL,

    model_runtime_fingerprint VARCHAR(64) NOT NULL,
    task_fingerprint VARCHAR(64) NOT NULL,
    calibration_fingerprint VARCHAR(64) NOT NULL,
    corpus_id UUID,
    corpus_version VARCHAR(120) NOT NULL,
    corpus_manifest_digest VARCHAR(64) NOT NULL,
    oracle_version VARCHAR(120) NOT NULL,
    locale VARCHAR(40) NOT NULL,
    exposure_state VARCHAR(24) NOT NULL,

    completed_count INTEGER NOT NULL DEFAULT 0,
    total_count INTEGER NOT NULL,
    aggregate_json JSONB,
    failure_code VARCHAR(96),
    report_expires_at TIMESTAMPTZ,

    idempotency_key_hash VARCHAR(64) NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL,
    requested_by VARCHAR(255) NOT NULL,
    requested_at TIMESTAMPTZ NOT NULL,
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,

    attempt_count INTEGER NOT NULL DEFAULT 0,
    lease_owner VARCHAR(255),
    lease_token UUID,
    lease_expires_at TIMESTAMPTZ,

    CONSTRAINT fk_push_calibration_job_draft
        FOREIGN KEY (draft_id, project_id)
        REFERENCES push_evaluation_profile_drafts(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_calibration_job_family
        FOREIGN KEY (profile_family_id, project_id)
        REFERENCES push_evaluation_profile_families(id, project_id)
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_calibration_job_prompt
        FOREIGN KEY (prompt_version_id, project_id, task_type)
        REFERENCES push_semantic_task_profile_versions(
            id, project_id, task_type
        )
        ON DELETE RESTRICT,
    CONSTRAINT fk_push_calibration_job_corpus
        FOREIGN KEY (corpus_id)
        REFERENCES push_semantic_acceptance_corpora(id)
        ON DELETE RESTRICT,
    CONSTRAINT uq_push_calibration_job_id_project
        UNIQUE (id, project_id),
    CONSTRAINT uq_push_calibration_job_id_project_draft
        UNIQUE (id, project_id, draft_id),
    CONSTRAINT uq_push_calibration_job_idempotency
        UNIQUE (project_id, idempotency_key_hash),
    CONSTRAINT chk_push_calibration_job_task
        CHECK (task_type IN (
            'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
            'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN'
        )),
    CONSTRAINT chk_push_calibration_job_kind
        CHECK (check_kind IN ('DEVELOPMENT', 'ACCEPTANCE')),
    CONSTRAINT chk_push_calibration_job_status
        CHECK (status IN ('QUEUED', 'RUNNING', 'PASSED', 'FAILED')),
    CONSTRAINT chk_push_calibration_job_prompt_source
        CHECK (prompt_source IN ('BUILT_IN', 'DRAFT_VERSION')),
    CONSTRAINT chk_push_calibration_job_prompt_binding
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
    CONSTRAINT chk_push_calibration_job_hashes
        CHECK (
            prompt_digest ~ '^[0-9a-f]{64}$'
            AND model_runtime_fingerprint ~ '^[0-9a-f]{64}$'
            AND task_fingerprint ~ '^[0-9a-f]{64}$'
            AND calibration_fingerprint ~ '^[0-9a-f]{64}$'
            AND corpus_manifest_digest ~ '^[0-9a-f]{64}$'
            AND idempotency_key_hash ~ '^[0-9a-f]{64}$'
            AND request_fingerprint ~ '^[0-9a-f]{64}$'
        ),
    CONSTRAINT chk_push_calibration_job_protection
        CHECK (jsonb_typeof(protection_json) = 'object'),
    CONSTRAINT chk_push_calibration_job_exposure
        CHECK (
            (check_kind = 'DEVELOPMENT'
                AND exposure_state = 'NOT_APPLICABLE'
                AND corpus_id IS NULL)
            OR
            (check_kind = 'ACCEPTANCE'
                AND exposure_state IN ('RESERVED', 'EXPOSED')
                AND corpus_id IS NOT NULL)
        ),
    CONSTRAINT chk_push_calibration_job_progress
        CHECK (
            draft_revision > 0
            AND completed_count BETWEEN 0 AND total_count
            AND total_count > 0
            AND attempt_count >= 0
        ),
    CONSTRAINT chk_push_calibration_job_terminal
        CHECK (
            (status IN ('QUEUED', 'RUNNING')
                AND completed_at IS NULL
                AND report_expires_at IS NULL)
            OR
            (status = 'FAILED'
                AND completed_at IS NOT NULL
                AND report_expires_at IS NULL)
            OR
            (status = 'PASSED'
                AND completed_at IS NOT NULL
                AND completed_count = total_count
                AND (
                    check_kind = 'DEVELOPMENT'
                        AND report_expires_at IS NULL
                    OR check_kind = 'ACCEPTANCE'
                        AND report_expires_at > completed_at
                ))
        ),
    CONSTRAINT chk_push_calibration_job_lease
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

ALTER TABLE push_semantic_acceptance_corpora
    ADD CONSTRAINT fk_push_acceptance_corpus_job
        FOREIGN KEY (reserved_by_job_id)
        REFERENCES push_semantic_calibration_jobs(id)
        ON DELETE RESTRICT;

CREATE INDEX idx_push_calibration_jobs_claim
    ON push_semantic_calibration_jobs(
        status, lease_expires_at, requested_at, id
    );
CREATE INDEX idx_push_calibration_jobs_draft
    ON push_semantic_calibration_jobs(
        project_id, draft_id, task_type, requested_at DESC
    );
CREATE INDEX idx_push_calibration_jobs_quality
    ON push_semantic_calibration_jobs(
        project_id, task_type, task_fingerprint, completed_at DESC
    )
    WHERE check_kind = 'ACCEPTANCE' AND status = 'PASSED';
CREATE INDEX idx_push_acceptance_corpus_pool
    ON push_semantic_acceptance_corpora(task_type, pool_status, id);

-- The v4 corpus is one-shot independently for each task-specific output
-- contract. A retry after exposure needs a future family-disjoint corpus row;
-- until then the API honestly reports pool exhaustion.
INSERT INTO push_semantic_acceptance_corpora (
    id, task_type, corpus_version, manifest_digest,
    oracle_version, locale, pool_status
) VALUES
    ('00000000-0000-0000-0000-00000000a001', 'CLAIM_EXTRACT',
     'push-semantic-ru-oracle-corpus-v4',
     '005f95557857b583b05a490894233dcef5ece6ecb0add4f2a46e589e122ec9b7',
     'push-semantic-calibration-oracle-v3', 'ru-RU', 'AVAILABLE'),
    ('00000000-0000-0000-0000-00000000a002', 'LANGUAGE_RELATION_EVALUATE',
     'push-semantic-ru-oracle-corpus-v4',
     '005f95557857b583b05a490894233dcef5ece6ecb0add4f2a46e589e122ec9b7',
     'push-semantic-calibration-oracle-v3', 'ru-RU', 'AVAILABLE'),
    ('00000000-0000-0000-0000-00000000a003', 'TONE_SAFETY_CLASSIFY',
     'push-semantic-ru-oracle-corpus-v4',
     '005f95557857b583b05a490894233dcef5ece6ecb0add4f2a46e589e122ec9b7',
     'push-semantic-calibration-oracle-v3', 'ru-RU', 'AVAILABLE'),
    ('00000000-0000-0000-0000-00000000a004', 'FINDING_VERIFY',
     'push-semantic-ru-oracle-corpus-v4',
     '005f95557857b583b05a490894233dcef5ece6ecb0add4f2a46e589e122ec9b7',
     'push-semantic-calibration-oracle-v3', 'ru-RU', 'AVAILABLE'),
    ('00000000-0000-0000-0000-00000000a005', 'REMEDIATION_PLAN',
     'push-semantic-ru-oracle-corpus-v4',
     '005f95557857b583b05a490894233dcef5ece6ecb0add4f2a46e589e122ec9b7',
     'push-semantic-calibration-oracle-v3', 'ru-RU', 'AVAILABLE');

ALTER TABLE push_evaluation_profile_events
    DROP CONSTRAINT chk_push_profile_events_type;
ALTER TABLE push_evaluation_profile_events
    ADD CONSTRAINT chk_push_profile_events_type
        CHECK (event_type IN (
            'DRAFT_CREATED', 'DRAFT_UPDATED', 'DRAFT_VALIDATED',
            'PROMPT_UPDATED', 'DEVELOPMENT_CHECK_STARTED',
            'DEVELOPMENT_CHECK_COMPLETED', 'CALIBRATION_STARTED',
            'CALIBRATION_CORPUS_EXPOSED', 'CALIBRATION_COMPLETED',
            'PROFILE_PUBLISHED', 'DEFAULT_CHANGED', 'PROFILE_RETIRED',
            'DRAFT_ABANDONED'
        ));

REVOKE ALL ON TABLE
    push_semantic_acceptance_corpora,
    push_semantic_calibration_jobs
FROM PUBLIC;

DO $push_profile_calibration_runtime_acl$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'qa_runtime') THEN
        RETURN;
    END IF;

    GRANT SELECT, INSERT, UPDATE ON TABLE
        push_semantic_acceptance_corpora,
        push_semantic_calibration_jobs
    TO qa_runtime;
END
$push_profile_calibration_runtime_acl$;
